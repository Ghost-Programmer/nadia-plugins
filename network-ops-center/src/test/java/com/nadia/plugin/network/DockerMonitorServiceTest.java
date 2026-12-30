package com.nadia.plugin.network;

import com.nadia.plugin.network.model.DiscoveredSpringServer;
import com.nadia.plugin.network.model.DiscoveredSpringServer.ConnectivityStatus;
import com.nadia.plugin.network.model.DockerContainerInfo;
import com.nadia.plugin.network.model.DockerContainerStats;
import com.nadia.plugin.network.service.DockerMonitorService;
import com.nadia.plugin.network.service.DockerMonitorService.CommandResult;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for {@link DockerMonitorService} NDJSON container discovery, Green/Yellow/Red
 * health classification, {@code docker stats} + {@code docker inspect} telemetry parsing,
 * and {@code DockerSkill} bundling in {@code Network Operations Engineer/STAFF.md}.
 */
class DockerMonitorServiceTest {

    @Test
    void parsesDockerPsJsonAndClassifiesGreenYellowRed() {
        String psOutput = """
                {"ID":"abc111","Names":"nadia-postgres","Image":"postgres:16-alpine","State":"running","Status":"Up 3 hours (healthy)","Ports":"0.0.0.0:5432->5432/tcp","Networks":"nadia_net","Size":"12MB"}
                {"ID":"def222","Names":"cache-redis","Image":"redis:7-alpine","State":"running","Status":"Up 5 minutes (unhealthy)","Ports":"6379/tcp","Networks":"nadia_net","Size":"4MB"}
                {"ID":"ghi333","Names":"batch-job","Image":"alpine:3.20","State":"exited","Status":"Exited (137) 10 minutes ago","Ports":"","Networks":"bridge","Size":"1MB"}
                """;

        DockerMonitorService svc = new DockerMonitorService(cmd -> new CommandResult(0, psOutput, ""));
        List<DockerContainerInfo> containers = svc.refreshContainers();

        assertEquals(3, containers.size());
        assertEquals(ConnectivityStatus.GREEN, containers.get(0).connectivityStatus());
        assertEquals(ConnectivityStatus.YELLOW, containers.get(1).connectivityStatus());
        assertEquals(ConnectivityStatus.RED, containers.get(2).connectivityStatus());

        DiscoveredSpringServer adapted = containers.get(0).toMonitoredSystem();
        assertTrue(DockerContainerInfo.isDockerSystem(adapted));
        assertEquals("abc111", DockerContainerInfo.extractContainerId(adapted));
        assertEquals("nadia-postgres", adapted.appName());
    }

    @Test
    void parsesDockerInspectAndStatsTelemetry() {
        String psOutput = """
                {"ID":"abc111","Names":"nadia-postgres","Image":"postgres:16-alpine","State":"running","Status":"Up 3 hours (healthy)","Ports":"0.0.0.0:5432->5432/tcp","Networks":"nadia_net","Size":"12MB"}
                """;
        String inspectOutput = """
                {
                  "Name": "/nadia-postgres",
                  "RestartCount": 2,
                  "Config": { "Image": "postgres:16-alpine" },
                  "State": { "Status": "running", "ExitCode": 0, "OOMKilled": false, "StartedAt": "2026-12-29T18:00:00Z", "Health": { "Status": "healthy" } },
                  "Mounts": [{ "Type": "volume" }, { "Type": "bind" }],
                  "NetworkSettings": { "IPAddress": "", "Networks": { "nadia_net": { "IPAddress": "172.18.0.4" } } }
                }
                """;
        String statsOutput = """
                {"CPUPerc":"14.50%","MemPerc":"8.25%","MemUsage":"256MiB / 3.1GiB","NetIO":"12.4MB / 3.2MB","BlockIO":"48MB / 19MB","PIDs":"37"}
                """;

        DockerMonitorService svc = new DockerMonitorService(cmd -> {
            if (cmd.size() > 1 && "ps".equals(cmd.get(1))) {
                return new CommandResult(0, psOutput, "");
            }
            if (cmd.size() > 1 && "inspect".equals(cmd.get(1))) {
                return new CommandResult(0, inspectOutput, "");
            }
            if (cmd.size() > 1 && "stats".equals(cmd.get(1))) {
                return new CommandResult(0, statsOutput, "");
            }
            return new CommandResult(1, "", "unexpected command");
        });

        svc.refreshContainers();
        DockerContainerStats stats = svc.fetchContainerStats("abc111");

        assertEquals("nadia-postgres", stats.name());
        assertEquals("healthy", stats.healthStatus());
        assertEquals(ConnectivityStatus.GREEN, stats.connectivityStatus());
        assertEquals(14.50, stats.cpuPercent(), 0.01);
        assertEquals(8.25, stats.memoryPercent(), 0.01);
        assertEquals("256MiB / 3.1GiB", stats.memoryUsageText());
        assertEquals(37, stats.pids());
        assertEquals(2, stats.restartCount());
        assertEquals("172.18.0.4", stats.ipAddress());
        assertEquals("nadia_net", stats.networks());
        assertEquals(2, stats.mountsCount());
        assertEquals("12.4MB / 3.2MB", stats.netIo());
        assertEquals("48MB / 19MB", stats.blockIo());
    }

    @Test
    void networkOperationsEngineerIncludesDockerSkillAndTools() throws Exception {
        try (InputStream is = getClass().getClassLoader()
                .getResourceAsStream("staff/Network Operations Engineer/STAFF.md");
             InputStream pseIs = getClass().getClassLoader()
                .getResourceAsStream("staff/Production Support Engineer/STAFF.md");
             InputStream cronIs = getClass().getClassLoader()
                .getResourceAsStream("staff/Network Operations Engineer/cron.json")) {
            assertNotNull(is);
            assertNotNull(pseIs);
            assertNotNull(cronIs);
            String md = new String(is.readAllBytes(), StandardCharsets.UTF_8);
            String pseMd = new String(pseIs.readAllBytes(), StandardCharsets.UTF_8);
            String cron = new String(cronIs.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(md.contains("DockerSkill"));
            assertTrue(md.contains("CyberThreatBriefingSkill"));
            assertTrue(md.contains("InternetOutageInvestigatorSkill"));
            assertTrue(md.contains("dockerListContainers"));
            assertTrue(md.contains("cisaSearchKev"));
            assertTrue(md.contains("cloudflareRadarGetOutages"));
            assertTrue(md.contains("docker_container_update_audit"));
            assertTrue(pseMd.contains("CyberThreatBriefingSkill"));
            assertTrue(pseMd.contains("cisaSearchKev"));
            assertTrue(cron.contains("Docker Container Update Audit"));
            assertTrue(cron.contains("docker_container_update_audit"));
            assertTrue(cron.contains("Cyber Threat & Internet Outage Briefing"));
            assertTrue(cron.contains("cyber_threat_outage_briefing"));
        }
    }

    @Test
    void executesDockerContainerLifecycleCommands() {
        List<List<String>> recorded = new java.util.ArrayList<>();
        DockerMonitorService svc = new DockerMonitorService(cmd -> {
            recorded.add(cmd);
            return new CommandResult(0, "ok", "");
        });

        assertTrue(svc.startContainer("abc111").isSuccess());
        assertTrue(svc.stopContainer("abc111").isSuccess());
        assertTrue(svc.pauseContainer("abc111").isSuccess());
        assertTrue(svc.unpauseContainer("abc111").isSuccess());
        assertTrue(svc.deleteContainer("abc111", true).isSuccess());

        assertEquals(List.of("docker", "start", "abc111"), recorded.get(0));
        assertEquals(List.of("docker", "stop", "abc111"), recorded.get(1));
        assertEquals(List.of("docker", "pause", "abc111"), recorded.get(2));
        assertEquals(List.of("docker", "unpause", "abc111"), recorded.get(3));
        assertEquals(List.of("docker", "rm", "-f", "abc111"), recorded.get(4));
    }
}
