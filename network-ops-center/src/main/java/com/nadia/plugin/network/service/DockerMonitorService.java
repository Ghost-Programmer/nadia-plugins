package com.nadia.plugin.network.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nadia.plugin.network.model.DiscoveredSpringServer.ConnectivityStatus;
import com.nadia.plugin.network.model.DockerContainerInfo;
import com.nadia.plugin.network.model.DockerContainerStats;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

/**
 * Service querying the local {@code docker} CLI for container inventory ({@code docker ps -a})
 * and live per-container telemetry ({@code docker stats --no-stream} + {@code docker inspect})
 * for display in the NOC <b>Monitored Systems</b> panel and <b>System Dashboard</b>.
 *
 * <p><b>Threading Model:</b> Thread-safe; caches the latest container list in an
 * {@link AtomicReference}. All CLI invocations are blocking with bounded timeouts and must be
 * executed off the JavaFX Application Thread.</p>
 */
public class DockerMonitorService {

    /** SLF4J logger for Docker CLI discovery and telemetry diagnostics. */
    private static final Logger logger = LoggerFactory.getLogger(DockerMonitorService.class);

    /** Per-command execution timeout in seconds. */
    private static final long CLI_TIMEOUT_SECONDS = 8L;

    /**
     * Result of executing a Docker CLI subprocess.
     *
     * @param exitCode process exit code ({@code 0} on success, {@code -1} on launch/timeout error)
     * @param stdout   captured standard output
     * @param stderr   captured standard error or exception message
     */
    public record CommandResult(int exitCode, String stdout, String stderr) {
        /**
         * Returns {@code true} when the command exited with status 0.
         *
         * @return {@code true} on success
         */
        public boolean isSuccess() {
            return exitCode == 0;
        }
    }

    /** JSON parser for Docker CLI {@code --format "{{json .}}"} output. */
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** Command runner executing Docker CLI arguments; injectable for deterministic unit tests. */
    private final Function<List<String>, CommandResult> commandRunner;

    /** Latest discovered container list cached in memory. */
    private final AtomicReference<List<DockerContainerInfo>> cachedContainers = new AtomicReference<>(List.of());

    /** Last error message from Docker CLI (e.g., daemon stopped or CLI not installed). */
    private final AtomicReference<String> lastError = new AtomicReference<>(null);

    /** Previous telemetry snapshot per container ID used to detect and emit Docker data-change events. */
    private final Map<String, DockerContainerStats> previousStatsById = new ConcurrentHashMap<>();

    /** Optional NOC event bus for publishing container-added and Docker data-change events. */
    private volatile NocEventBus eventBus;

    /**
     * Attaches the {@link NocEventBus} used to publish container-added and {@code system_data_review} events.
     *
     * @param eventBus NOC event bus (nullable)
     */
    public void setEventBus(NocEventBus eventBus) {
        this.eventBus = eventBus;
    }

    /**
     * Returns an immutable copy of the latest cached {@link DockerContainerStats} per container ID.
     *
     * @return map of containerId to latest {@link DockerContainerStats}
     */
    public Map<String, DockerContainerStats> getAllCachedContainerStats() {
        return Map.copyOf(previousStatsById);
    }

    /**
     * Constructs a {@code DockerMonitorService} backed by the system {@code docker} CLI.
     */
    public DockerMonitorService() {
        this(DockerMonitorService::runSystemCommand);
    }

    /**
     * Constructs a {@code DockerMonitorService} with a custom CLI runner (for unit testing).
     *
     * @param commandRunner function executing a CLI argument list
     */
    public DockerMonitorService(Function<List<String>, CommandResult> commandRunner) {
        this.commandRunner = commandRunner != null ? commandRunner : DockerMonitorService::runSystemCommand;
    }

    /**
     * Returns the most recently cached list of Docker containers without invoking the CLI.
     *
     * @return immutable list of {@link DockerContainerInfo}
     */
    public List<DockerContainerInfo> getCachedContainers() {
        return cachedContainers.get();
    }

    /**
     * Returns the last Docker CLI error message if the previous refresh failed.
     *
     * @return optional error message
     */
    public Optional<String> getLastError() {
        return Optional.ofNullable(lastError.get());
    }

    /**
     * Queries {@code docker ps -a --format "{{json .}}"} to discover all Docker containers
     * (running and stopped) and classifies each as Green / Yellow / Red.
     *
     * @return list of discovered {@link DockerContainerInfo} instances
     */
    public List<DockerContainerInfo> refreshContainers() {
        CommandResult res = commandRunner.apply(List.of("docker", "ps", "-a", "--format", "{{json .}}"));
        if (!res.isSuccess()) {
            String err = (res.stderr() != null && !res.stderr().isBlank())
                    ? res.stderr().trim()
                    : "Docker CLI unavailable (exit " + res.exitCode() + ")";
            lastError.set(err);
            logger.debug("[DockerMonitorService] docker ps failed: {}", err);
            return cachedContainers.get();
        }

        List<DockerContainerInfo> list = new ArrayList<>();
        Instant now = Instant.now();
        String stdout = res.stdout() != null ? res.stdout() : "";
        for (String line : stdout.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || !trimmed.startsWith("{")) {
                continue;
            }
            try {
                JsonNode n = objectMapper.readTree(trimmed);
                String id = n.path("ID").asText("").trim();
                String names = n.path("Names").asText("").trim();
                String image = n.path("Image").asText("").trim();
                String state = n.path("State").asText("").trim();
                String status = n.path("Status").asText("").trim();
                String ports = n.path("Ports").asText("").trim();
                String networks = n.path("Networks").asText("").trim();
                String size = n.path("Size").asText("").trim();
                if (id.isEmpty()) {
                    continue;
                }
                ConnectivityStatus conn = classifyContainerStatus(state, status);
                list.add(new DockerContainerInfo(id, names, image, state, status, ports, networks, size, conn, now));
            } catch (Exception ex) {
                logger.debug("[DockerMonitorService] Skipping malformed docker ps line: {}", ex.getMessage());
            }
        }

        List<DockerContainerInfo> previous = cachedContainers.get();
        List<DockerContainerInfo> immutable = List.copyOf(list);
        cachedContainers.set(immutable);
        lastError.set(null);

        // Prune cached stats for containers that have been removed
        java.util.Set<String> currentIds = new java.util.HashSet<>();
        for (DockerContainerInfo cur : immutable) {
            currentIds.add(cur.containerId());
        }
        previousStatsById.keySet().retainAll(currentIds);

        // Emit monitored_system_added for newly appearing containers and system_data_review on state/image/removal changes
        if (eventBus != null) {
            Map<String, DockerContainerInfo> prevById = new LinkedHashMap<>();
            for (DockerContainerInfo p : previous) {
                prevById.put(p.containerId(), p);
            }
            for (DockerContainerInfo cur : immutable) {
                DockerContainerInfo old = prevById.get(cur.containerId());
                if (old == null) {
                    eventBus.publish(
                            NocEventBus.EVENT_MONITORED_SYSTEM_ADDED,
                            cur.name(),
                            "Docker container added (" + cur.image() + ", state=" + cur.state() + ")");
                } else if (!old.state().equalsIgnoreCase(cur.state())
                        || old.connectivityStatus() != cur.connectivityStatus()
                        || !old.image().equals(cur.image())) {
                    eventBus.publishSystemDataReview(
                            cur.name(),
                            "Docker state/image changed: " + old.state() + "->" + cur.state()
                                    + " [" + old.connectivityStatus() + "->" + cur.connectivityStatus() + "]"
                                    + (!old.image().equals(cur.image()) ? " image " + old.image() + "->" + cur.image() : ""));
                }
            }
            for (DockerContainerInfo old : previous) {
                if (!currentIds.contains(old.containerId())) {
                    eventBus.publishSystemDataReview(
                            old.name(),
                            "Docker container removed (" + old.image() + ")");
                }
            }
        }
        return immutable;
    }

    /**
     * Fetches live telemetry for a single Docker container using {@code docker inspect} and
     * (when running) {@code docker stats --no-stream}.
     *
     * @param containerId container ID or name
     * @return populated {@link DockerContainerStats}
     */
    public DockerContainerStats fetchContainerStats(String containerId) {
        if (containerId == null || containerId.isBlank()) {
            throw new IllegalArgumentException("containerId must not be null or blank");
        }
        DockerContainerInfo cached = cachedContainers.get().stream()
                .filter(c -> containerId.equals(c.containerId()) || containerId.equals(c.name()))
                .findFirst()
                .orElse(null);

        String name = cached != null ? cached.name() : containerId;
        String image = cached != null ? cached.image() : "";
        String state = cached != null ? cached.state() : "unknown";
        String status = cached != null ? cached.status() : state;
        String ports = cached != null ? cached.ports() : "";
        String networks = cached != null ? cached.networks() : "";
        String healthStatus = "none";
        int restartCount = 0;
        int exitCode = 0;
        boolean oomKilled = false;
        String startedAt = "";
        String ipAddress = "";
        int mountsCount = 0;

        // 1. Inspect container metadata & healthcheck state
        CommandResult inspectRes = commandRunner.apply(List.of("docker", "inspect", "--format", "{{json .}}", containerId));
        if (inspectRes.isSuccess() && inspectRes.stdout() != null && !inspectRes.stdout().isBlank()) {
            try {
                JsonNode root = objectMapper.readTree(inspectRes.stdout().trim());
                if (root.isArray() && !root.isEmpty()) {
                    root = root.get(0);
                }
                String rawName = root.path("Name").asText("").replaceFirst("^/", "");
                if (!rawName.isBlank()) name = rawName;
                String cfgImg = root.path("Config").path("Image").asText("");
                if (!cfgImg.isBlank()) image = cfgImg;

                JsonNode st = root.path("State");
                if (st.isObject()) {
                    String stStatus = st.path("Status").asText("");
                    if (!stStatus.isBlank()) state = stStatus;
                    exitCode = st.path("ExitCode").asInt(0);
                    oomKilled = st.path("OOMKilled").asBoolean(false);
                    startedAt = st.path("StartedAt").asText("");
                    String hs = st.path("Health").path("Status").asText("");
                    if (!hs.isBlank()) healthStatus = hs;
                }
                restartCount = root.path("RestartCount").asInt(0);
                JsonNode mounts = root.path("Mounts");
                if (mounts.isArray()) {
                    mountsCount = mounts.size();
                }
                JsonNode netSettings = root.path("NetworkSettings");
                ipAddress = netSettings.path("IPAddress").asText("");
                JsonNode netMap = netSettings.path("Networks");
                if (netMap.isObject()) {
                    List<String> netNames = new ArrayList<>();
                    final String[] firstIp = {ipAddress};
                    netMap.fields().forEachRemaining(entry -> {
                        netNames.add(entry.getKey());
                        if (firstIp[0] == null || firstIp[0].isBlank()) {
                            String nip = entry.getValue().path("IPAddress").asText("");
                            if (!nip.isBlank()) {
                                firstIp[0] = nip;
                            }
                        }
                    });
                    ipAddress = firstIp[0] != null ? firstIp[0] : "";
                    if (!netNames.isEmpty()) {
                        networks = String.join(", ", netNames);
                    }
                }
            } catch (Exception ex) {
                logger.debug("[DockerMonitorService] Failed to parse docker inspect for {}: {}", containerId, ex.getMessage());
            }
        }

        // 2. Fetch live CPU, memory, network I/O, block I/O, and PIDs for running containers
        double cpuPct = -1.0;
        double memPct = -1.0;
        String memUsage = "--";
        int pids = -1;
        String netIo = "--";
        String blockIo = "--";

        if ("running".equalsIgnoreCase(state) || "paused".equalsIgnoreCase(state)) {
            CommandResult statsRes = commandRunner.apply(
                    List.of("docker", "stats", "--no-stream", "--format", "{{json .}}", containerId));
            if (statsRes.isSuccess() && statsRes.stdout() != null && !statsRes.stdout().isBlank()) {
                for (String line : statsRes.stdout().split("\\R")) {
                    String t = line.trim();
                    if (!t.startsWith("{")) continue;
                    try {
                        JsonNode s = objectMapper.readTree(t);
                        cpuPct = parsePercent(s.path("CPUPerc").asText(""));
                        memPct = parsePercent(s.path("MemPerc").asText(""));
                        memUsage = s.path("MemUsage").asText("--");
                        pids = parseIntOrDefault(s.path("PIDs").asText(""), -1);
                        netIo = s.path("NetIO").asText("--");
                        blockIo = s.path("BlockIO").asText("--");
                        break;
                    } catch (Exception ex) {
                        logger.debug("[DockerMonitorService] Failed to parse docker stats for {}: {}", containerId, ex.getMessage());
                    }
                }
            }
        }

        ConnectivityStatus connStatus = classifyContainerStatus(state,
                "unhealthy".equalsIgnoreCase(healthStatus) ? status + " (unhealthy)" : status);

        DockerContainerStats snapshot = new DockerContainerStats(
                containerId,
                name,
                image,
                state,
                status,
                healthStatus,
                connStatus,
                cpuPct,
                memPct,
                memUsage,
                pids,
                restartCount,
                exitCode,
                oomKilled,
                startedAt,
                netIo,
                blockIo,
                ipAddress,
                networks,
                ports,
                mountsCount,
                Instant.now()
        );
        detectAndEmitDockerChanges(snapshot);
        return snapshot;
    }

    /**
     * Compares a newly fetched {@link DockerContainerStats} against the previous snapshot for the same
     * container and publishes {@link NocEventBus#EVENT_DOCKER_DATA_CHANGED} whenever state, health,
     * image, restart count, OOM flag, or significant CPU/memory metrics change.
     *
     * @param current newly captured Docker stats snapshot
     */
    private void detectAndEmitDockerChanges(DockerContainerStats current) {
        DockerContainerStats prev = previousStatsById.put(current.containerId(), current);
        if (prev == null || eventBus == null) {
            return;
        }
        List<String> diffs = new ArrayList<>();
        if (!prev.state().equalsIgnoreCase(current.state())) {
            diffs.add("state " + prev.state() + "->" + current.state());
        }
        if (!prev.healthStatus().equalsIgnoreCase(current.healthStatus())) {
            diffs.add("health " + prev.healthStatus() + "->" + current.healthStatus());
        }
        if (!prev.image().equals(current.image())) {
            diffs.add("image " + prev.image() + "->" + current.image());
        }
        if (prev.restartCount() != current.restartCount()) {
            diffs.add("restarts " + prev.restartCount() + "->" + current.restartCount());
        }
        if (prev.oomKilled() != current.oomKilled()) {
            diffs.add("OOMKilled=" + current.oomKilled());
        }
        if (prev.cpuPercent() >= 0 && current.cpuPercent() >= 0
                && Math.abs(current.cpuPercent() - prev.cpuPercent()) >= 10.0) {
            diffs.add(String.format(Locale.ROOT, "CPU %.1f%%->%.1f%%", prev.cpuPercent(), current.cpuPercent()));
        }
        if (prev.memoryPercent() >= 0 && current.memoryPercent() >= 0
                && Math.abs(current.memoryPercent() - prev.memoryPercent()) >= 10.0) {
            diffs.add(String.format(Locale.ROOT, "Mem %.1f%%->%.1f%%", prev.memoryPercent(), current.memoryPercent()));
        }
        if (!diffs.isEmpty()) {
            eventBus.publishSystemDataReview(current.name(), "Docker stats changed: " + String.join("; ", diffs));
        }
    }

    /**
     * Starts a stopped Docker container via {@code docker start <id>}.
     *
     * @param containerId container ID or name
     * @return {@link CommandResult}
     */
    public CommandResult startContainer(String containerId) {
        return commandRunner.apply(List.of("docker", "start", containerId));
    }

    /**
     * Gracefully stops a running Docker container via {@code docker stop <id>}.
     *
     * @param containerId container ID or name
     * @return {@link CommandResult}
     */
    public CommandResult stopContainer(String containerId) {
        return commandRunner.apply(List.of("docker", "stop", containerId));
    }

    /**
     * Pauses all processes inside a running Docker container via {@code docker pause <id>}.
     *
     * @param containerId container ID or name
     * @return {@link CommandResult}
     */
    public CommandResult pauseContainer(String containerId) {
        return commandRunner.apply(List.of("docker", "pause", containerId));
    }

    /**
     * Resumes a paused Docker container via {@code docker unpause <id>}.
     *
     * @param containerId container ID or name
     * @return {@link CommandResult}
     */
    public CommandResult unpauseContainer(String containerId) {
        return commandRunner.apply(List.of("docker", "unpause", containerId));
    }

    /**
     * Removes a Docker container via {@code docker rm [-f] <id>}.
     *
     * @param containerId container ID or name
     * @param force       when {@code true}, passes {@code -f} to force-remove a running container
     * @return {@link CommandResult}
     */
    public CommandResult deleteContainer(String containerId, boolean force) {
        return force
                ? commandRunner.apply(List.of("docker", "rm", "-f", containerId))
                : commandRunner.apply(List.of("docker", "rm", containerId));
    }

    /**
     * Classifies a Docker container into Green (running &amp; healthy), Yellow (unhealthy, starting,
     * paused, or restarting), or Red (exited, dead, or stopped).
     *
     * @param state  Docker {@code State} field
     * @param status Docker {@code Status} field
     * @return {@link ConnectivityStatus}
     */
    public static ConnectivityStatus classifyContainerStatus(String state, String status) {
        String st = state != null ? state.trim().toLowerCase(Locale.ROOT) : "";
        String stat = status != null ? status.trim().toLowerCase(Locale.ROOT) : "";
        if ("running".equals(st)) {
            if (stat.contains("unhealthy") || stat.contains("health: starting")) {
                return ConnectivityStatus.YELLOW;
            }
            return ConnectivityStatus.GREEN;
        }
        if ("paused".equals(st) || "restarting".equals(st)) {
            return ConnectivityStatus.YELLOW;
        }
        return ConnectivityStatus.RED;
    }

    /**
     * Parses a Docker percentage string (e.g., {@code "12.34%"}) into a double, or {@code -1.0}.
     *
     * @param raw percentage string
     * @return numeric percentage or {@code -1.0}
     */
    static double parsePercent(String raw) {
        if (raw == null || raw.isBlank()) {
            return -1.0;
        }
        String cleaned = raw.trim().replace("%", "").trim();
        try {
            return Double.parseDouble(cleaned);
        } catch (NumberFormatException ignored) {
            return -1.0;
        }
    }

    /**
     * Parses an integer string or returns {@code fallback}.
     *
     * @param raw      numeric string
     * @param fallback default value
     * @return parsed int or fallback
     */
    private static int parseIntOrDefault(String raw, int fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    /**
     * Executes a Docker CLI command via {@link ProcessBuilder} with a bounded timeout.
     *
     * @param command full command &amp; argument list
     * @return {@link CommandResult}
     */
    private static CommandResult runSystemCommand(List<String> command) {
        try {
            ProcessBuilder pb = new ProcessBuilder(command);
            Process process = pb.start();
            StringBuilder out = new StringBuilder();
            StringBuilder err = new StringBuilder();

            Thread outReader = Thread.ofVirtual().start(() -> {
                try (BufferedReader br = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        out.append(line).append('\n');
                    }
                } catch (Exception ignored) {
                    // Stream closed
                }
            });
            Thread errReader = Thread.ofVirtual().start(() -> {
                try (BufferedReader br = new BufferedReader(new InputStreamReader(process.getErrorStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        err.append(line).append('\n');
                    }
                } catch (Exception ignored) {
                    // Stream closed
                }
            });

            boolean finished = process.waitFor(CLI_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                return new CommandResult(-1, out.toString(), "Docker CLI timed out after " + CLI_TIMEOUT_SECONDS + "s");
            }
            outReader.join(1000);
            errReader.join(1000);
            return new CommandResult(process.exitValue(), out.toString(), err.toString());
        } catch (Exception ex) {
            return new CommandResult(-1, "", ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName());
        }
    }
}
