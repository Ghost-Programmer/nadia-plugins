package com.nadia.plugin.docker;

import com.nadia.app.annotation.NadiaTool;
import com.nadia.app.annotation.ToolRiskLevel;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaToolExtension;
import org.pf4j.Extension;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * PF4J {@link NadiaToolExtension} enabling cognitive agents to manage local Docker containers
 * with flag-injection guards and session-sandboxed volume bind mount validation.
 */
@Extension
public class DockerTool implements NadiaToolExtension {

    private static final Logger logger = LoggerFactory.getLogger(DockerTool.class);

    private final NadiaPluginContext context;

    public DockerTool() {
        this(null);
    }

    public DockerTool(NadiaPluginContext context) {
        this.context = context;
    }

    private void publishEvent(String eventType, String target, String details) {
        if (context != null) {
            try {
                context.publishEvent("docker", eventType, target, details);
            } catch (Exception e) {
                logger.debug("[DockerTool] Could not publish event: {}", e.getMessage());
            }
        }
    }

    static record ProcessOutput(boolean finished, int exitCode, String output) {}

    static ProcessOutput runProcess(List<String> command, long timeoutSeconds) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.redirectErrorStream(true);
        Process p = pb.start();
        StringBuilder out = new StringBuilder();
        Thread reader = Thread.ofVirtual().start(() -> {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (!out.isEmpty()) out.append('\n');
                    out.append(line);
                }
            } catch (Exception ignored) {}
        });
        boolean finished = p.waitFor(timeoutSeconds, TimeUnit.SECONDS);
        if (!finished) {
            p.destroyForcibly();
        }
        try {
            reader.join(2000);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
        return new ProcessOutput(finished, finished ? p.exitValue() : -1, out.toString());
    }

    private String runDockerCmd(List<String> commandArgs) {
        try {
            List<String> fullCmd = new ArrayList<>();
            fullCmd.add("docker");
            fullCmd.addAll(commandArgs);
            ProcessOutput result = runProcess(fullCmd, 30);
            if (!result.finished()) {
                return "{\"error\": \"Docker command timed out after 30 seconds\", \"output\": \"" + sanitizeJson(result.output()) + "\"}";
            }
            if (result.exitCode() != 0) {
                return "{\"error\": \"Docker command failed with exit code " + result.exitCode() + "\", \"output\": \"" + sanitizeJson(result.output()) + "\"}";
            }
            return "{\"success\": true, \"output\": \"" + sanitizeJson(result.output()) + "\"}";
        } catch (Exception e) {
            return "{\"error\": \"Exception executing docker command: " + sanitizeJson(e.getMessage()) + "\"}";
        }
    }

    private String sanitizeJson(String str) {
        if (str == null) return "";
        return str.replace("\\", "\\\\")
                  .replace("\"", "\\\"")
                  .replace("\b", "\\b")
                  .replace("\f", "\\f")
                  .replace("\n", "\\n")
                  .replace("\r", "\\r")
                  .replace("\t", "\\t");
    }

    @NadiaTool(name = "dockerListContainers", description = "Lists Docker containers. Set 'all' to true to include stopped containers.")
    public String dockerListContainers(boolean all) {
        List<String> args = new ArrayList<>();
        args.add("ps");
        if (all) args.add("-a");
        return runDockerCmd(args);
    }

    @NadiaTool(name = "dockerContainerLogs", description = "Retrieves logs for a specific container by ID or name.")
    public String dockerContainerLogs(String containerIdOrName, int tailLines) {
        if (containerIdOrName == null || containerIdOrName.trim().isEmpty()) {
            return "{\"error\": \"Container ID or name is required.\"}";
        }
        int tail = tailLines <= 0 ? 100 : tailLines;
        return runDockerCmd(List.of("logs", "--tail", String.valueOf(tail), containerIdOrName));
    }

    @NadiaTool(name = "dockerStartContainer", description = "Starts a stopped container.")
    public String dockerStartContainer(String containerIdOrName) {
        if (containerIdOrName == null || containerIdOrName.trim().isEmpty()) {
            return "{\"error\": \"Container ID or name is required.\"}";
        }
        String res = runDockerCmd(List.of("start", containerIdOrName));
        if (res.contains("\"success\": true")) {
            publishEvent("container_started", containerIdOrName, "Container started successfully");
        }
        return res;
    }

    @NadiaTool(name = "dockerStopContainer", description = "Stops a running container.")
    public String dockerStopContainer(String containerIdOrName) {
        if (containerIdOrName == null || containerIdOrName.trim().isEmpty()) {
            return "{\"error\": \"Container ID or name is required.\"}";
        }
        String res = runDockerCmd(List.of("stop", containerIdOrName));
        if (res.contains("\"success\": true")) {
            publishEvent("container_stopped", containerIdOrName, "Container stopped by operator");
        }
        return res;
    }

    @NadiaTool(name = "dockerRestartContainer", description = "Restarts a container.")
    public String dockerRestartContainer(String containerIdOrName) {
        if (containerIdOrName == null || containerIdOrName.trim().isEmpty()) {
            return "{\"error\": \"Container ID or name is required.\"}";
        }
        String res = runDockerCmd(List.of("restart", containerIdOrName));
        if (res.contains("\"success\": true")) {
            publishEvent("container_restarted", containerIdOrName, "Container restarted successfully");
        }
        return res;
    }

    @NadiaTool(
            name = "dockerRemoveContainer",
            description = "Removes a container. Set 'force' to true to force remove running containers.",
            riskLevel = ToolRiskLevel.PRIVILEGED_EXEC
    )
    public String dockerRemoveContainer(String containerIdOrName, boolean force) {
        if (containerIdOrName == null || containerIdOrName.trim().isEmpty()) {
            return "{\"error\": \"Container ID or name is required.\"}";
        }
        if (containerIdOrName.trim().startsWith("-")) {
            return "{\"error\": \"Guardrail: container ID/name cannot start with '-'.\"}";
        }
        List<String> args = new ArrayList<>();
        args.add("rm");
        if (force) args.add("-f");
        args.add(containerIdOrName);
        String res = runDockerCmd(args);
        if (res.contains("\"success\": true")) {
            publishEvent("container_removed", containerIdOrName, "Force=" + force);
        }
        return res;
    }

    @NadiaTool(name = "dockerListImages", description = "Lists local Docker images.")
    public String dockerListImages() {
        return runDockerCmd(List.of("images"));
    }

    @NadiaTool(name = "dockerInspectContainer", description = "Retrieves low-level inspect information for a container.")
    public String dockerInspectContainer(String containerIdOrName) {
        if (containerIdOrName == null || containerIdOrName.trim().isEmpty()) {
            return "{\"error\": \"Container ID or name is required.\"}";
        }
        return runDockerCmd(List.of("inspect", containerIdOrName));
    }

    @NadiaTool(
            name = "dockerRunContainer",
            description = "Runs a new detached container. 'image' is required. 'name', 'ports' (e.g. 8080:80), 'env' (comma separated key=value), 'volumes' (named volume or session-sandboxed mapping) are optional.",
            riskLevel = ToolRiskLevel.PRIVILEGED_EXEC
    )
    public String dockerRunContainer(String image, String name, String ports, String env, String volumes) {
        if (image == null || image.trim().isEmpty()) {
            return "{\"error\": \"Image name is required.\"}";
        }
        if (image.trim().startsWith("-")) {
            return "{\"error\": \"Guardrail: image name cannot start with '-'.\"}";
        }
        List<String> args = new ArrayList<>();
        args.add("run");
        args.add("-d");
        if (name != null && !name.trim().isEmpty()) {
            if (name.trim().startsWith("-")) {
                return "{\"error\": \"Guardrail: container name cannot start with '-'.\"}";
            }
            args.add("--name");
            args.add(name.trim());
        }
        if (ports != null && !ports.trim().isEmpty()) {
            if (ports.trim().startsWith("-")) {
                return "{\"error\": \"Guardrail: port mapping cannot start with '-'.\"}";
            }
            args.add("-p");
            args.add(ports.trim());
        }
        if (env != null && !env.trim().isEmpty()) {
            for (String pair : env.split(",")) {
                args.add("-e");
                args.add(pair.trim());
            }
        }
        if (volumes != null && !volumes.trim().isEmpty()) {
            String volError = validateDockerVolumeMapping(volumes.trim());
            if (volError != null) {
                return "{\"error\": \"" + sanitizeJson(volError) + "\"}";
            }
            args.add("-v");
            args.add(volumes.trim());
        }
        args.add("--");
        args.add(image.trim());
        String res = runDockerCmd(args);
        if (res.contains("\"success\": true")) {
            publishEvent("container_created", name != null ? name : image, "Image: " + image);
        }
        return res;
    }

    @NadiaTool(name = "dockerCheckContainers", description = "Audits all containers, detects crashed or abnormally exited containers (exit code != 0), and emits staff events.")
    public String dockerCheckContainers() {
        try {
            ProcessOutput result = runProcess(List.of("docker", "ps", "-a", "--format", "{{.ID}}|{{.Names}}|{{.Status}}|{{.Image}}"), 20);
            if (!result.finished()) {
                return "{\"error\": \"Docker container check timed out after 20 seconds\"}";
            }
            List<String> lines = new ArrayList<>();
            for (String line : result.output().split("\\R")) {
                if (!line.trim().isEmpty()) lines.add(line.trim());
            }
            int crashedCount = 0;
            List<String> crashed = new ArrayList<>();
            for (String l : lines) {
                String[] parts = l.split("\\|");
                if (parts.length >= 3) {
                    String id = parts[0];
                    String name = parts[1];
                    String status = parts[2];
                    String lowerStatus = status.toLowerCase();
                    if (lowerStatus.contains("exited (") && !lowerStatus.contains("exited (0)")) {
                        crashedCount++;
                        crashed.add(name + " (" + status + ")");
                        publishEvent("container_crashed", name, "Status: " + status + ", ID: " + id);
                    }
                }
            }
            return "{\"totalContainers\": " + lines.size() + ", \"crashedCount\": " + crashedCount + ", \"crashedContainers\": \"" + String.join(", ", crashed) + "\"}";
        } catch (Exception e) {
            return "{\"error\": \"Exception auditing containers: " + sanitizeJson(e.getMessage()) + "\"}";
        }
    }

    String validateDockerVolumeMapping(String volumeSpec) {
        if (volumeSpec.startsWith("-")) {
            return "Guardrail: volume specification cannot start with '-'.";
        }
        if (volumeSpec.contains("..")) {
            return "Guardrail: path traversal ('..') is not allowed in Docker volume mappings.";
        }
        boolean isHostPath = volumeSpec.startsWith("/")
                || volumeSpec.startsWith("\\")
                || volumeSpec.startsWith("./")
                || volumeSpec.startsWith(".\\")
                || volumeSpec.startsWith("~/")
                || volumeSpec.matches("^[A-Za-z]:[/\\\\].*");
        if (!isHostPath) {
            return null;
        }
        int colonIdx = volumeSpec.matches("^[A-Za-z]:[/\\\\].*")
                ? volumeSpec.indexOf(':', 2)
                : volumeSpec.indexOf(':');
        if (colonIdx <= 0) {
            return "Guardrail: invalid Docker host volume mapping.";
        }
        String hostPath = volumeSpec.substring(0, colonIdx);
        try {
            Path canonicalHost = new File(hostPath).getCanonicalFile().toPath();
            Path nadiaHome = context != null && context.getNadiaHomeDir() != null
                    ? context.getNadiaHomeDir()
                    : Path.of(System.getProperty("user.home"), ".nadia");
            Path sessionRoot = nadiaHome.resolve("session").toFile().getCanonicalFile().toPath();
            if (!canonicalHost.startsWith(sessionRoot)) {
                return "Guardrail: Docker host bind mounts are restricted to the Nadia session sandbox (~/.nadia/session).";
            }
            return null;
        } catch (Exception e) {
            return "Guardrail: unable to validate Docker host bind mount path.";
        }
    }
}
