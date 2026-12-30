package com.nadia.plugin.network;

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
 * deployments, and Docker/Actuator telemetry data changes (plus host {@link NadiaPluginContext} forwarding).
 */
class NocEventBusTest {

    private HttpServer mockServer;

    @AfterEach
    void tearDown() {
        if (mockServer != null) {
            mockServer.stop(0);
            mockServer = null;
        }
    }

    @Test
    void emitsEventsForDirectServerAddedAndActuatorDataChange(@TempDir Path tempDir) throws Exception {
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

        NadiaPluginContext ctx = mock(NadiaPluginContext.class);
        when(ctx.getPluginDataDir(NetworkOpsPlugin.PLUGIN_ID)).thenReturn(tempDir);

        NocEventBus bus = new NocEventBus(ctx);
        List<NocEvent> received = new ArrayList<>();
        bus.addListener(received::add);

        SpringDiscoveryService svc = new SpringDiscoveryService(
                new SpringDiscoveryStore(ctx), new DirectSpringServerStore(ctx));
        svc.setEventBus(bus);

        DirectSpringServerConfig cfg = svc.saveDirectServer(new DirectSpringServerConfig(
                "d-1", "Orders API", "127.0.0.1", port, false,
                "/actuator", AuthType.NONE, "", "", ""));
        assertTrue(received.stream().anyMatch(e -> NocEventBus.EVENT_DIRECT_SERVER_ADDED.equals(e.eventType())));
        verify(ctx).publishEvent(eq("noc"), eq(NocEventBus.EVENT_DIRECT_SERVER_ADDED), eq("Orders API"), anyString());

        DiscoveredSpringServer srv = svc.probeDirectServer(cfg);
        svc.fetchActuatorSnapshot(srv); // baseline UP
        healthState.set("DOWN");
        svc.fetchActuatorSnapshot(srv); // changed UP -> DOWN

        assertTrue(received.stream().anyMatch(e ->
                NocEventBus.EVENT_ACTUATOR_DATA_CHANGED.equals(e.eventType())
                        && e.details().contains("UP->DOWN")));
    }

    @Test
    void emitsEventsForDockerContainerAddedAndDockerDataChange() {
        AtomicReference<String> psJson = new AtomicReference<>(
                "{\"ID\":\"c1\",\"Names\":\"api\",\"Image\":\"api:1.0\",\"State\":\"running\",\"Status\":\"Up 1m\",\"Ports\":\"\",\"Networks\":\"bridge\",\"Size\":\"1MB\"}");

        NocEventBus bus = new NocEventBus(null);
        List<NocEvent> received = new ArrayList<>();
        bus.addListener(received::add);

        DockerMonitorService svc = new DockerMonitorService(cmd -> new CommandResult(0, psJson.get(), ""));
        svc.setEventBus(bus);

        svc.refreshContainers(); // adds c1
        assertTrue(received.stream().anyMatch(e -> NocEventBus.EVENT_MONITORED_SYSTEM_ADDED.equals(e.eventType())));

        psJson.set("{\"ID\":\"c1\",\"Names\":\"api\",\"Image\":\"api:2.0\",\"State\":\"exited\",\"Status\":\"Exited (1)\",\"Ports\":\"\",\"Networks\":\"bridge\",\"Size\":\"1MB\"}");
        svc.refreshContainers(); // image & state changed
        assertTrue(received.stream().anyMatch(e ->
                NocEventBus.EVENT_DOCKER_DATA_CHANGED.equals(e.eventType())
                        && e.details().contains("running->exited")));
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
                        && events.stream().anyMatch(e -> NocEventBus.EVENT_ACTUATOR_DATA_CHANGED.equals(e.eventType()))
                        && events.stream().anyMatch(e -> NocEventBus.EVENT_DOCKER_DATA_CHANGED.equals(e.eventType()))
                        && events.stream().anyMatch(e -> NocEventBus.EVENT_COMPOSE_STARTED.equals(e.eventType()))));

        verify(ctx).registerStaffEventTriggers(argThat(triggers ->
                triggers != null
                        && triggers.size() == 5
                        && triggers.stream().anyMatch(t -> "Production Support Engineer".equals(t.staffName()))
                        && triggers.stream().anyMatch(t -> "Network Operations Engineer".equals(t.staffName()))));
    }
}
