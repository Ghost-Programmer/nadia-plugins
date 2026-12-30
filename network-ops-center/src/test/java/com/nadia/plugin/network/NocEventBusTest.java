package com.nadia.plugin.network;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.plugin.network.model.DirectSpringServerConfig;
import com.nadia.plugin.network.model.DiscoveredSpringServer;
import com.nadia.plugin.network.model.SpringDiscoveryServerConfig.AuthType;
import com.nadia.plugin.network.service.DockerComposeDeployService;
import com.nadia.plugin.network.service.DockerMonitorService;
import com.nadia.plugin.network.service.DockerMonitorService.CommandResult;
import com.nadia.plugin.network.service.NocEventBus;
import com.nadia.plugin.network.service.NocEventBus.NocEvent;
import com.nadia.plugin.network.service.SpringDiscoveryService;
import com.nadia.plugin.network.store.DirectSpringServerStore;
import com.nadia.plugin.network.store.SpringDiscoveryStore;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests verifying {@link NocEventBus} event emission across system additions, Docker Compose
 * deployments, and unified {@code system_data_review} JSON snapshots for Actuator and Docker changes.
 */
class NocEventBusTest {

    private HttpServer mockServer;
    private final ObjectMapper mapper = new ObjectMapper();

    @AfterEach
    void tearDown() {
        if (mockServer != null) {
            mockServer.stop(0);
            mockServer = null;
        }
    }

    @Test
    void emitsSystemDataReviewJsonContainingAllMonitoredSystemsOnActuatorAndDockerChanges(@TempDir Path tempDir) throws Exception {
        AtomicReference<String> healthState = new AtomicReference<>("UP");
        mockServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int port = mockServer.getAddress().getPort();
        mockServer.createContext("/actuator/health", ex -> {
            byte[] bytes = ("{\"status\":\"" + healthState.get() + "\"}").getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().set("Content-Type", "application/json");
            ex.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(bytes);
            }
        });
        mockServer.start();

        AtomicReference<String> psJson = new AtomicReference<>(
                "{\"ID\":\"c1\",\"Names\":\"api-container\",\"Image\":\"api:1.0\",\"State\":\"running\",\"Status\":\"Up 1m\",\"Ports\":\"\",\"Networks\":\"bridge\",\"Size\":\"1MB\"}");

        NadiaPluginContext ctx = mock(NadiaPluginContext.class);
        when(ctx.getPluginDataDir(NetworkOpsPlugin.PLUGIN_ID)).thenReturn(tempDir);

        NocEventBus bus = new NocEventBus(ctx);
        List<NocEvent> received = new ArrayList<>();
        bus.addListener(received::add);

        SpringDiscoveryService springSvc = new SpringDiscoveryService(
                new SpringDiscoveryStore(ctx), new DirectSpringServerStore(ctx));
        DockerMonitorService dockerSvc = new DockerMonitorService(cmd -> new CommandResult(0, psJson.get(), ""));
        springSvc.setEventBus(bus);
        dockerSvc.setEventBus(bus);
        bus.bindMonitoredSystemsSources(springSvc, dockerSvc);

        // Seed both a Direct Spring server and a Docker container
        DirectSpringServerConfig cfg = springSvc.saveDirectServer(new DirectSpringServerConfig(
                "d-1", "Orders API", "127.0.0.1", port, false,
                "/actuator", AuthType.NONE, "", "", ""));
        dockerSvc.refreshContainers();

        DiscoveredSpringServer srv = springSvc.probeDirectServer(cfg);
        springSvc.fetchActuatorSnapshot(srv); // baseline UP
        healthState.set("DOWN");
        springSvc.fetchActuatorSnapshot(srv); // triggers system_data_review

        NocEvent actuatorReview = received.stream()
                .filter(e -> NocEventBus.EVENT_SYSTEM_DATA_REVIEW.equals(e.eventType()))
                .findFirst()
                .orElseThrow();

        JsonNode json = mapper.readTree(actuatorReview.details());
        assertTrue(json.path("changeSummary").asText().contains("UP->DOWN"));
        assertEquals(1, json.path("springServers").size());
        assertEquals(1, json.path("dockerContainers").size());
        assertTrue(json.path("actuatorSnapshots").has(srv.instanceId()));

        // Now trigger a Docker container change and verify it ALSO emits system_data_review with full JSON
        int beforeCount = (int) received.stream().filter(e -> NocEventBus.EVENT_SYSTEM_DATA_REVIEW.equals(e.eventType())).count();
        psJson.set("{\"ID\":\"c1\",\"Names\":\"api-container\",\"Image\":\"api:2.0\",\"State\":\"exited\",\"Status\":\"Exited (1)\",\"Ports\":\"\",\"Networks\":\"bridge\",\"Size\":\"1MB\"}");
        dockerSvc.refreshContainers();

        List<NocEvent> reviews = received.stream()
                .filter(e -> NocEventBus.EVENT_SYSTEM_DATA_REVIEW.equals(e.eventType()))
                .toList();
        assertEquals(beforeCount + 1, reviews.size());
        JsonNode dockerJson = mapper.readTree(reviews.get(reviews.size() - 1).details());
        assertTrue(dockerJson.path("changeSummary").asText().contains("running->exited"));
        assertEquals(1, dockerJson.path("springServers").size());
        assertEquals(1, dockerJson.path("dockerContainers").size());
    }

    @Test
    void emitsEventsForDockerComposeStartedCompletedAndStopped(@TempDir Path tempDir) throws Exception {
        Path compose = tempDir.resolve("docker-compose.yml");
        Files.writeString(compose, "services:\n  web:\n    image: nginx:alpine\n");

        NocEventBus bus = new NocEventBus(null);
        List<NocEvent> received = new ArrayList<>();
        bus.addListener(received::add);

        DockerComposeDeployService deploySvc = new DockerComposeDeployService((cmd, dir, timeout, consumer) -> 0);
        deploySvc.setEventBus(bus);

        deploySvc.deployCompose(compose, s -> {}, e -> {});
        deploySvc.downCompose(compose, e -> {});

        assertTrue(received.stream().anyMatch(e -> NocEventBus.EVENT_COMPOSE_STARTED.equals(e.eventType())));
        assertTrue(received.stream().anyMatch(e -> NocEventBus.EVENT_COMPOSE_COMPLETED.equals(e.eventType())));
        assertTrue(received.stream().anyMatch(e -> NocEventBus.EVENT_COMPOSE_STOPPED.equals(e.eventType())));
    }

    @Test
    void registersAllNocStaffEventsAndDefaultTriggersOnPluginStart() {
        NadiaPluginContext ctx = mock(NadiaPluginContext.class);
        NetworkOpsPlugin.registerNocStaffEventsAndTriggers(ctx);

        verify(ctx).registerStaffEvents(argThat(events ->
                events != null
                        && events.size() == 9
                        && events.stream().anyMatch(e -> NocEventBus.EVENT_SYSTEM_DATA_REVIEW.equals(e.eventType()))
                        && events.stream().anyMatch(e -> NocEventBus.EVENT_WAN_OUTAGE_DETECTED.equals(e.eventType()))
                        && events.stream().anyMatch(e -> NocEventBus.EVENT_COMPOSE_STARTED.equals(e.eventType()))));

        verify(ctx).registerStaffEventTriggers(argThat(triggers ->
                triggers != null
                        && triggers.size() == 5
                        && triggers.stream().allMatch(t -> "Production Support Engineer".equals(t.staffName()))
                        && triggers.stream().anyMatch(t -> NocEventBus.EVENT_SYSTEM_DATA_REVIEW.equals(t.pattern2()))
                        && triggers.stream().anyMatch(t -> NocEventBus.EVENT_WAN_OUTAGE_DETECTED.equals(t.pattern2()))));
    }
}
