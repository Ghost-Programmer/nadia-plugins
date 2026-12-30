package com.nadia.plugin.network.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Service responsible for parsing Docker Compose files ({@code docker-compose.yml} / {@code compose.yaml}),
 * executing {@code docker compose -f <file> up -d} / {@code down}, streaming startup output and errors,
 * and querying live per-container startup states.
 *
 * <p><b>Threading Model:</b> Stateless and thread-safe; all subprocess executions are blocking and
 * must be invoked off the JavaFX Application Thread.</p>
 */
public class DockerComposeDeployService {

    /** SLF4J logger for Docker Compose deployment diagnostics. */
    private static final Logger logger = LoggerFactory.getLogger(DockerComposeDeployService.class);

    /** Maximum wait time for {@code docker compose up -d} in seconds. */
    private static final long DEPLOY_TIMEOUT_SECONDS = 180L;

    /** Maximum wait time for {@code docker compose ps} status checks in seconds. */
    private static final long PS_TIMEOUT_SECONDS = 15L;

    /**
     * Startup lifecycle state of a single service/container defined in a Docker Compose file.
     */
    public enum ContainerDeployState {
        /** Waiting to start. */
        PENDING("#94a3b8", "Pending"),
        /** Pulling image, creating, or starting. */
        STARTING("#38bdf8", "Starting"),
        /** Running and/or healthy. */
        RUNNING("#10b981", "Running"),
        /** Failed to start, exited abnormally, or unhealthy. */
        ERROR("#ef4444", "Error");

        /** Accent hex color for UI badges. */
        private final String hexColor;
        /** Default human-readable label. */
        private final String label;

        ContainerDeployState(String hexColor, String label) {
            this.hexColor = hexColor;
            this.label = label;
        }

        /**
         * Returns the CSS hex accent color for this state.
         *
         * @return hex color
         */
        public String getHexColor() {
            return hexColor;
        }

        /**
         * Returns the default display label for this state.
         *
         * @return label
         */
        public String getLabel() {
            return label;
        }
    }

    /**
     * Snapshot of a compose service/container's current startup status.
     *
     * @param serviceName compose service name (or container name)
     * @param container   resolved container name (may match serviceName before start)
     * @param state       current {@link ContainerDeployState}
     * @param detail      concise human-readable status message (e.g., {@code "Started"}, {@code "Up 4s (healthy)"})
     */
    public record ComposeContainerStatus(
            String serviceName,
            String container,
            ContainerDeployState state,
            String detail
    ) {}

    /**
     * Summary result returned when a Docker Compose deployment finishes.
     *
     * @param exitCode   process exit code ({@code 0} on success)
     * @param containers final per-service container status list
     * @param errorText  captured stderr/error diagnostics (empty when successful with no errors)
     */
    public record DeploymentResult(
            int exitCode,
            List<ComposeContainerStatus> containers,
            String errorText
    ) {
        /**
         * Returns {@code true} when the deployment exited cleanly with zero errors.
         *
         * @return {@code true} on success
         */
        public boolean isSuccess() {
            return exitCode == 0 && (errorText == null || errorText.isBlank());
        }
    }

    /**
     * Streaming process executor abstraction allowing deterministic unit tests without invoking Docker.
     */
    @FunctionalInterface
    public interface ProcessExecutor {
        /**
         * Executes a CLI command in {@code workingDir}, streaming stdout/stderr lines to {@code lineConsumer}.
         *
         * @param command      command arguments
         * @param workingDir   optional working directory
         * @param timeoutSecs  maximum wait time in seconds
         * @param lineConsumer callback receiving {@code (line, isStderr)}
         * @return process exit code ({@code 0} on success, non-zero on failure)
         */
        int execute(List<String> command, Path workingDir, long timeoutSecs, BiConsumer<String, Boolean> lineConsumer);
    }

    /** JSON parser for {@code docker compose ps --format json} output. */
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** Subprocess executor used to run Docker Compose CLI commands. */
    private final ProcessExecutor processExecutor;

    /** Optional NOC event bus for publishing Docker Compose lifecycle events. */
    private volatile NocEventBus eventBus;

    /**
     * Attaches the {@link NocEventBus} used to publish compose start/complete/stop events.
     *
     * @param eventBus NOC event bus (nullable)
     */
    public void setEventBus(NocEventBus eventBus) {
        this.eventBus = eventBus;
    }

    /**
     * Constructs a {@code DockerComposeDeployService} backed by the system {@code docker} CLI.
     */
    public DockerComposeDeployService() {
        this(DockerComposeDeployService::runSystemProcess);
    }

    /**
     * Constructs a {@code DockerComposeDeployService} with a custom {@link ProcessExecutor} (for tests).
     *
     * @param processExecutor custom process executor
     */
    public DockerComposeDeployService(ProcessExecutor processExecutor) {
        this.processExecutor = processExecutor != null ? processExecutor : DockerComposeDeployService::runSystemProcess;
    }

    /**
     * Parses top-level service names under {@code services:} in a Docker Compose YAML file.
     *
     * @param composeFile path to {@code docker-compose.yml} or {@code compose.yaml}
     * @return ordered list of declared service names
     * @throws IOException if the file cannot be read
     */
    public static List<String> parseComposeServices(Path composeFile) throws IOException {
        if (composeFile == null || !Files.isRegularFile(composeFile)) {
            return List.of();
        }
        return parseComposeServicesFromText(Files.readString(composeFile, StandardCharsets.UTF_8));
    }

    /**
     * Parses top-level service names under {@code services:} from raw YAML text.
     *
     * @param yamlText raw Docker Compose YAML content
     * @return ordered list of declared service names
     */
    public static List<String> parseComposeServicesFromText(String yamlText) {
        if (yamlText == null || yamlText.isBlank()) {
            return List.of();
        }
        List<String> services = new ArrayList<>();
        boolean inServices = false;
        int serviceIndent = -1;

        for (String rawLine : yamlText.split("\\R")) {
            // Strip inline comments only when preceded by whitespace or at start of line
            String trimmed = rawLine.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            int indent = countLeadingSpaces(rawLine);

            if (!inServices) {
                if (indent == 0 && (trimmed.equals("services:") || trimmed.startsWith("services:"))) {
                    inServices = true;
                    serviceIndent = -1;
                }
                continue;
            }

            // Left the top-level services: block
            if (indent == 0) {
                break;
            }

            if (serviceIndent < 0) {
                serviceIndent = indent;
            }

            // Only keys directly at the service indentation level represent service definitions
            if (indent == serviceIndent && trimmed.contains(":")) {
                String key = trimmed.substring(0, trimmed.indexOf(':')).trim();
                // Remove optional surrounding YAML quotes
                if ((key.startsWith("\"") && key.endsWith("\"")) || (key.startsWith("'") && key.endsWith("'"))) {
                    key = key.substring(1, key.length() - 1);
                }
                if (!key.isBlank() && !key.startsWith("-") && !services.contains(key)) {
                    services.add(key);
                }
            }
        }
        return List.copyOf(services);
    }

    /**
     * Deploys a Docker Compose file via {@code docker compose -f <file> up -d}, streaming live
     * per-container startup state updates and capturing any error lines.
     *
     * @param composeFile       path to the compose file
     * @param onContainerUpdate callback notified whenever a container's startup status changes
     * @param onErrorLine       callback notified whenever an error line is emitted
     * @return final {@link DeploymentResult}
     */
    public DeploymentResult deployCompose(Path composeFile,
                                          Consumer<List<ComposeContainerStatus>> onContainerUpdate,
                                          Consumer<String> onErrorLine) {
        if (composeFile == null || !Files.isRegularFile(composeFile)) {
            String err = "Compose file not found: " + composeFile;
            if (onErrorLine != null) onErrorLine.accept(err);
            return new DeploymentResult(1, List.of(), err);
        }

        Map<String, ComposeContainerStatus> statusMap = new LinkedHashMap<>();
        try {
            for (String svc : parseComposeServices(composeFile)) {
                statusMap.put(svc, new ComposeContainerStatus(svc, svc, ContainerDeployState.STARTING, "Starting..."));
            }
        } catch (IOException ex) {
            logger.debug("[DockerComposeDeployService] Could not pre-parse services from {}: {}", composeFile, ex.getMessage());
        }
        emitStatuses(statusMap, onContainerUpdate);

        String composeName = composeFile.getFileName() != null ? composeFile.getFileName().toString() : composeFile.toString();
        if (eventBus != null) {
            eventBus.publish(
                    NocEventBus.EVENT_COMPOSE_STARTED,
                    composeName,
                    "Started Docker Compose deployment (" + statusMap.size() + " service(s): "
                            + String.join(", ", statusMap.keySet()) + ")");
        }

        StringBuilder errorBuf = new StringBuilder();
        Path workDir = composeFile.toAbsolutePath().getParent();
        List<String> cmd = List.of("docker", "compose", "-f", composeFile.toAbsolutePath().toString(), "up", "-d");

        int exitCode = processExecutor.execute(cmd, workDir, DEPLOY_TIMEOUT_SECONDS, (line, isErr) -> {
            if (line == null || line.isBlank()) {
                return;
            }
            updateStatusFromComposeOutputLine(statusMap, line);
            emitStatuses(statusMap, onContainerUpdate);

            // Docker Compose writes normal progress lines to stderr as well; classify genuine errors carefully
            if (isLikelyErrorLine(line)) {
                if (errorBuf.length() > 0) errorBuf.append('\n');
                errorBuf.append(line);
                if (onErrorLine != null) {
                    onErrorLine.accept(line);
                }
            }
        });

        // Query authoritative container statuses via `docker compose ps --format json`
        List<ComposeContainerStatus> psStatuses = queryComposePs(composeFile);
        for (ComposeContainerStatus ps : psStatuses) {
            statusMap.put(ps.serviceName(), ps);
        }

        // If the command failed and no specific error line was matched, record exit failure
        if (exitCode != 0) {
            if (errorBuf.isEmpty()) {
                String fallback = "docker compose up -d failed with exit code " + exitCode;
                errorBuf.append(fallback);
                if (onErrorLine != null) onErrorLine.accept(fallback);
            }
            // Mark any still-STARTING services as ERROR
            for (Map.Entry<String, ComposeContainerStatus> entry : new ArrayList<>(statusMap.entrySet())) {
                if (entry.getValue().state() == ContainerDeployState.STARTING
                        || entry.getValue().state() == ContainerDeployState.PENDING) {
                    statusMap.put(entry.getKey(), new ComposeContainerStatus(
                            entry.getValue().serviceName(),
                            entry.getValue().container(),
                            ContainerDeployState.ERROR,
                            "Failed (exit " + exitCode + ")"));
                }
            }
        } else {
            // Mark any services that succeeded without ps rows as Running
            for (Map.Entry<String, ComposeContainerStatus> entry : new ArrayList<>(statusMap.entrySet())) {
                if (entry.getValue().state() == ContainerDeployState.STARTING) {
                    statusMap.put(entry.getKey(), new ComposeContainerStatus(
                            entry.getValue().serviceName(),
                            entry.getValue().container(),
                            ContainerDeployState.RUNNING,
                            "Started"));
                }
            }
        }

        emitStatuses(statusMap, onContainerUpdate);
        DeploymentResult result = new DeploymentResult(exitCode, List.copyOf(statusMap.values()), errorBuf.toString());
        if (eventBus != null) {
            eventBus.publish(
                    NocEventBus.EVENT_COMPOSE_COMPLETED,
                    composeName,
                    result.isSuccess()
                            ? "Compose stack started successfully (" + result.containers().size() + " container(s))"
                            : "Compose deployment failed (exit " + exitCode + "): " + result.errorText());
        }
        return result;
    }

    /**
     * Stops and removes the stack defined by {@code composeFile} via {@code docker compose down}.
     *
     * @param composeFile path to compose file
     * @param onErrorLine optional error line callback
     * @return process exit code
     */
    public int downCompose(Path composeFile, Consumer<String> onErrorLine) {
        if (composeFile == null || !Files.isRegularFile(composeFile)) {
            return 1;
        }
        Path workDir = composeFile.toAbsolutePath().getParent();
        List<String> cmd = List.of("docker", "compose", "-f", composeFile.toAbsolutePath().toString(), "down");
        int exit = processExecutor.execute(cmd, workDir, DEPLOY_TIMEOUT_SECONDS, (line, isErr) -> {
            if (line != null && !line.isBlank() && isLikelyErrorLine(line) && onErrorLine != null) {
                onErrorLine.accept(line);
            }
        });
        if (eventBus != null) {
            String composeName = composeFile.getFileName() != null ? composeFile.getFileName().toString() : composeFile.toString();
            eventBus.publish(NocEventBus.EVENT_COMPOSE_STOPPED, composeName,
                    exit == 0 ? "Compose stack stopped" : "docker compose down failed (exit " + exit + ")");
        }
        return exit;
    }

    /**
     * Queries {@code docker compose -f <file> ps -a --format json} to obtain authoritative container
     * states for every service in the compose project.
     *
     * @param composeFile path to compose file
     * @return list of {@link ComposeContainerStatus}
     */
    public List<ComposeContainerStatus> queryComposePs(Path composeFile) {
        if (composeFile == null || !Files.isRegularFile(composeFile)) {
            return List.of();
        }
        Path workDir = composeFile.toAbsolutePath().getParent();
        StringBuilder out = new StringBuilder();
        List<String> cmd = List.of("docker", "compose", "-f", composeFile.toAbsolutePath().toString(),
                "ps", "-a", "--format", "json");
        int exit = processExecutor.execute(cmd, workDir, PS_TIMEOUT_SECONDS, (line, isErr) -> {
            if (!isErr && line != null) {
                out.append(line).append('\n');
            }
        });
        if (exit != 0 || out.isEmpty()) {
            return List.of();
        }
        return parseComposePsJson(out.toString());
    }

    /**
     * Parses {@code docker compose ps --format json} output (supports both NDJSON lines and JSON arrays).
     *
     * @param rawJson raw JSON output
     * @return parsed list of {@link ComposeContainerStatus}
     */
    public List<ComposeContainerStatus> parseComposePsJson(String rawJson) {
        List<ComposeContainerStatus> results = new ArrayList<>();
        if (rawJson == null || rawJson.isBlank()) {
            return results;
        }
        String trimmed = rawJson.trim();
        try {
            if (trimmed.startsWith("[")) {
                JsonNode arr = objectMapper.readTree(trimmed);
                for (JsonNode n : arr) {
                    addPsNode(results, n);
                }
                return results;
            }
            for (String line : trimmed.split("\\R")) {
                String l = line.trim();
                if (l.startsWith("{")) {
                    addPsNode(results, objectMapper.readTree(l));
                }
            }
        } catch (Exception ex) {
            logger.debug("[DockerComposeDeployService] Failed to parse compose ps JSON: {}", ex.getMessage());
        }
        return results;
    }

    /**
     * Extracts a {@link ComposeContainerStatus} from one {@code docker compose ps} JSON object.
     *
     * @param target destination list
     * @param n      JSON node
     */
    private static void addPsNode(List<ComposeContainerStatus> target, JsonNode n) {
        if (n == null || !n.isObject()) {
            return;
        }
        String service = n.path("Service").asText("");
        String name = n.path("Name").asText(service);
        if (service.isBlank()) {
            service = name;
        }
        if (service.isBlank()) {
            return;
        }
        String rawState = n.path("State").asText("").toLowerCase(Locale.ROOT);
        String status = n.path("Status").asText(rawState);
        String health = n.path("Health").asText("").toLowerCase(Locale.ROOT);

        ContainerDeployState state;
        if ("running".equals(rawState)) {
            state = "unhealthy".equals(health) ? ContainerDeployState.ERROR : ContainerDeployState.RUNNING;
        } else if ("restarting".equals(rawState) || "created".equals(rawState) || "starting".equals(rawState)) {
            state = ContainerDeployState.STARTING;
        } else {
            state = ContainerDeployState.ERROR;
        }
        target.add(new ComposeContainerStatus(service, name, state, status));
    }

    /**
     * Updates the in-progress status map from a live Docker Compose CLI progress line.
     *
     * @param statusMap mutable status map keyed by service name
     * @param line      output line from {@code docker compose up -d}
     */
    private static void updateStatusFromComposeOutputLine(Map<String, ComposeContainerStatus> statusMap, String line) {
        String lower = line.toLowerCase(Locale.ROOT);
        for (String svc : new ArrayList<>(statusMap.keySet())) {
            if (!lower.contains(svc.toLowerCase(Locale.ROOT))) {
                continue;
            }
            ComposeContainerStatus cur = statusMap.get(svc);
            if (lower.contains("error") || lower.contains("failed") || lower.contains("unhealthy") || lower.contains("exited")) {
                statusMap.put(svc, new ComposeContainerStatus(svc, cur.container(), ContainerDeployState.ERROR, line.trim()));
            } else if (lower.contains("started") || lower.contains("running") || lower.contains("healthy")) {
                statusMap.put(svc, new ComposeContainerStatus(svc, cur.container(), ContainerDeployState.RUNNING, line.trim()));
            } else if (lower.contains("creating") || lower.contains("created") || lower.contains("starting")
                    || lower.contains("pulling") || lower.contains("waiting") || lower.contains("recreating")) {
                statusMap.put(svc, new ComposeContainerStatus(svc, cur.container(), ContainerDeployState.STARTING, line.trim()));
            }
        }
    }

    /**
     * Heuristic distinguishing genuine Docker Compose error lines from normal progress lines
     * (since Docker Compose v2 writes normal container lifecycle messages to stderr).
     *
     * @param line output line
     * @return {@code true} if the line represents an error or failure
     */
    static boolean isLikelyErrorLine(String line) {
        String lower = line.trim().toLowerCase(Locale.ROOT);
        return lower.contains("error")
                || lower.contains("failed")
                || lower.contains("cannot ")
                || lower.contains("invalid ")
                || lower.contains("denied")
                || lower.contains("not found")
                || lower.contains("no such ")
                || lower.contains("bind:")
                || lower.contains("port is already allocated")
                || lower.contains("unhealthy")
                || lower.contains("yaml:")
                || lower.contains("pull access denied")
                || lower.contains("manifest unknown");
    }

    /**
     * Emits an immutable snapshot of {@code statusMap} to the listener if present.
     *
     * @param statusMap current status map
     * @param listener  optional listener
     */
    private static void emitStatuses(Map<String, ComposeContainerStatus> statusMap,
                                     Consumer<List<ComposeContainerStatus>> listener) {
        if (listener != null) {
            listener.accept(List.copyOf(statusMap.values()));
        }
    }

    /**
     * Counts leading space characters (treating tabs as 2 spaces) for YAML indentation parsing.
     *
     * @param line raw line
     * @return leading indentation width
     */
    private static int countLeadingSpaces(String line) {
        int count = 0;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == ' ') {
                count++;
            } else if (ch == '\t') {
                count += 2;
            } else {
                break;
            }
        }
        return count;
    }

    /**
     * Default subprocess runner executing Docker Compose commands with concurrent stdout/stderr readers.
     *
     * @param command      command arguments
     * @param workingDir   optional working directory
     * @param timeoutSecs  timeout in seconds
     * @param lineConsumer streaming line consumer
     * @return process exit code
     */
    private static int runSystemProcess(List<String> command,
                                        Path workingDir,
                                        long timeoutSecs,
                                        BiConsumer<String, Boolean> lineConsumer) {
        try {
            ProcessBuilder pb = new ProcessBuilder(command);
            if (workingDir != null && Files.isDirectory(workingDir)) {
                pb.directory(workingDir.toFile());
            }
            Process process = pb.start();

            Thread outReader = Thread.ofVirtual().start(() -> readStream(process.getInputStream(), false, lineConsumer));
            Thread errReader = Thread.ofVirtual().start(() -> readStream(process.getErrorStream(), true, lineConsumer));

            boolean finished = process.waitFor(timeoutSecs, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                if (lineConsumer != null) {
                    lineConsumer.accept("Error: Command timed out after " + timeoutSecs + "s", true);
                }
                return -1;
            }
            outReader.join(1500);
            errReader.join(1500);
            return process.exitValue();
        } catch (Exception ex) {
            if (lineConsumer != null) {
                lineConsumer.accept("Error: " + (ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName()), true);
            }
            return -1;
        }
    }

    /**
     * Reads lines from a process stream and delivers each to {@code lineConsumer}.
     *
     * @param is           stream to read
     * @param isStderr     {@code true} for stderr
     * @param lineConsumer target consumer
     */
    private static void readStream(java.io.InputStream is, boolean isStderr, BiConsumer<String, Boolean> lineConsumer) {
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (lineConsumer != null) {
                    lineConsumer.accept(line, isStderr);
                }
            }
        } catch (Exception ignored) {
            // Stream closed
        }
    }
}
