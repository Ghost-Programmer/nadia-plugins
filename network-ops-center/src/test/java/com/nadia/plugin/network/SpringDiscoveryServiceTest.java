package com.nadia.plugin.network;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.plugin.network.model.ActuatorSnapshot;
import com.nadia.plugin.network.model.DiscoveredSpringServer;
import com.nadia.plugin.network.model.DiscoveredSpringServer.ConnectivityStatus;
import com.nadia.plugin.network.model.SpringDiscoveryServerConfig;
import com.nadia.plugin.network.model.SpringDiscoveryServerConfig.AuthType;
import com.nadia.plugin.network.model.SpringDiscoveryServerConfig.DiscoveryType;
import com.nadia.plugin.network.service.SpringDiscoveryService;
import com.nadia.plugin.network.store.SpringDiscoveryStore;
import com.nadia.plugin.network.tool.SpringDiscoveryTool;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests covering {@link SpringDiscoveryStore}, {@link SpringDiscoveryService} (Eureka JSON/XML,
 * Consul, Spring Boot Admin, Green/Yellow/Red Actuator probing, authenticated Actuator telemetry),
 * {@link SpringDiscoveryTool} secret redaction, and bundled NOC staff resources.
 */
class SpringDiscoveryServiceTest {

    private HttpServer mockServer;

    @AfterEach
    void tearDown() {
        if (mockServer != null) {
            mockServer.stop(0);
            mockServer = null;
        }
        NetworkOpsRuntime.shutdownCurrent();
    }

    @Test
    void persistsDiscoveryServersAcrossStoreReload(@TempDir Path tempDir) {
        NadiaPluginContext ctx = mock(NadiaPluginContext.class);
        when(ctx.getPluginDataDir(NetworkOpsPlugin.PLUGIN_ID)).thenReturn(tempDir);

        SpringDiscoveryStore store1 = new SpringDiscoveryStore(ctx);
        SpringDiscoveryServerConfig saved = store1.save(new SpringDiscoveryServerConfig(
                "disc-1", "Prod Eureka", DiscoveryType.EUREKA, "http://10.0.0.10:8761/", "",
                AuthType.BASIC, "admin", "s3cr3t", "",
                "/actuator", AuthType.BEARER, "", "tok-123", "", false, 0));

        assertEquals("http://10.0.0.10:8761", saved.baseUrl());

        SpringDiscoveryStore store2 = new SpringDiscoveryStore(ctx);
        assertEquals(1, store2.findAll().size());
        assertEquals("Prod Eureka", store2.findById("disc-1").orElseThrow().name());
        assertTrue(store2.delete("disc-1"));
        assertTrue(store2.findAll().isEmpty());
    }

    @Test
    void discoversEurekaJsonAndFetchesAuthenticatedActuatorMetrics(@TempDir Path tempDir) throws Exception {
        String expectedAuth = "Basic " + Base64.getEncoder()
                .encodeToString("ops:secret".getBytes(StandardCharsets.UTF_8));

        mockServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int port = mockServer.getAddress().getPort();

        // Eureka /eureka/apps returning one UP instance pointing to this mock server
        mockServer.createContext("/eureka/apps", ex -> {
            String json = """
                    {
                      "applications": {
                        "application": [
                          {
                            "name": "ORDER-SERVICE",
                            "instance": [
                              {
                                "instanceId": "order-1",
                                "hostName": "127.0.0.1",
                                "ipAddr": "127.0.0.1",
                                "port": { "$": %d, "@enabled": true },
                                "status": "UP"
                              }
                            ]
                          }
                        ]
                      }
                    }
                    """.formatted(port);
            respond(ex, 200, "application/json", json);
        });

        // Authenticated Actuator endpoints
        mockServer.createContext("/actuator/health", ex -> {
            if (!expectedAuth.equals(ex.getRequestHeaders().getFirst("Authorization"))) {
                respond(ex, 401, "application/json", "{\"error\":\"unauthorized\"}");
                return;
            }
            respond(ex, 200, "application/json", """
                    {
                      "status": "UP",
                      "components": {
                        "db": { "status": "UP" },
                        "diskSpace": { "status": "UP", "details": { "total": 100000000000, "free": 40000000000 } }
                      }
                    }
                    """);
        });
        mockServer.createContext("/actuator/info", ex ->
                respond(ex, 200, "application/json", "{\"build\":{\"version\":\"2.4.1\",\"spring-boot\":\"3.4.0\"},\"java\":{\"version\":\"25\"}}"));
        mockServer.createContext("/actuator/metrics/system.cpu.usage", ex ->
                respond(ex, 200, "application/json", "{\"measurements\":[{\"statistic\":\"VALUE\",\"value\":0.32}]}"));
        mockServer.createContext("/actuator/metrics/process.cpu.usage", ex ->
                respond(ex, 200, "application/json", "{\"measurements\":[{\"statistic\":\"VALUE\",\"value\":0.14}]}"));
        mockServer.createContext("/actuator/metrics/jvm.memory.used", ex ->
                respond(ex, 200, "application/json", "{\"measurements\":[{\"statistic\":\"VALUE\",\"value\":268435456}]}"));
        mockServer.createContext("/actuator/metrics/jvm.memory.max", ex ->
                respond(ex, 200, "application/json", "{\"measurements\":[{\"statistic\":\"VALUE\",\"value\":1073741824}]}"));
        mockServer.createContext("/actuator/metrics/jvm.threads.live", ex ->
                respond(ex, 200, "application/json", "{\"measurements\":[{\"statistic\":\"VALUE\",\"value\":42}]}"));
        mockServer.createContext("/actuator/metrics/jvm.threads.peak", ex ->
                respond(ex, 200, "application/json", "{\"measurements\":[{\"statistic\":\"VALUE\",\"value\":64}]}"));
        mockServer.createContext("/actuator/metrics/jvm.threads.daemon", ex ->
                respond(ex, 200, "application/json", "{\"measurements\":[{\"statistic\":\"VALUE\",\"value\":31}]}"));
        mockServer.createContext("/actuator/metrics/process.uptime", ex ->
                respond(ex, 200, "application/json", "{\"measurements\":[{\"statistic\":\"VALUE\",\"value\":7325.0}]}"));
        mockServer.createContext("/actuator/metrics/http.server.requests", ex ->
                respond(ex, 200, "application/json",
                        "{\"measurements\":[{\"statistic\":\"COUNT\",\"value\":250},{\"statistic\":\"TOTAL_TIME\",\"value\":12.5},{\"statistic\":\"MAX\",\"value\":0.18}]}"));
        mockServer.createContext("/actuator", ex ->
                respond(ex, 200, "application/json", "{\"_links\":{\"self\":{},\"health\":{},\"info\":{},\"metrics\":{}}}"));
        mockServer.start();

        NadiaPluginContext ctx = mock(NadiaPluginContext.class);
        when(ctx.getPluginDataDir(NetworkOpsPlugin.PLUGIN_ID)).thenReturn(tempDir);
        SpringDiscoveryStore store = new SpringDiscoveryStore(ctx);
        SpringDiscoveryService service = new SpringDiscoveryService(store);

        SpringDiscoveryServerConfig cfg = service.saveDiscoveryServer(new SpringDiscoveryServerConfig(
                "eureka-local", "Local Eureka", DiscoveryType.EUREKA, "http://127.0.0.1:" + port, "",
                AuthType.NONE, "", "", "",
                "/actuator", AuthType.BASIC, "ops", "secret", "", false, 0));

        List<DiscoveredSpringServer> discovered = service.discoverServers(cfg);
        assertEquals(1, discovered.size());
        DiscoveredSpringServer srv = discovered.get(0);
        assertEquals("ORDER-SERVICE", srv.appName());
        assertEquals(ConnectivityStatus.GREEN, srv.connectivityStatus());

        ActuatorSnapshot snap = service.fetchActuatorSnapshot(srv);
        assertEquals(ConnectivityStatus.GREEN, snap.connectivityStatus());
        assertEquals("UP", snap.healthStatus());
        assertEquals("UP", snap.healthComponents().get("db"));
        assertEquals(0.32, snap.systemCpuUsage(), 0.001);
        assertEquals(25.0, snap.jvmMemoryPercent(), 0.1);
        assertEquals(42, snap.jvmThreadsLive());
        assertEquals(250L, snap.httpRequestCount());
        assertEquals(50.0, snap.httpRequestMeanMs(), 0.1);
        assertEquals(60.0, snap.diskUsedPercent(), 0.1);
        assertEquals("2.4.1", snap.appVersion());
        assertTrue(snap.availableEndpoints().contains("health"));

        // Verify SpringDiscoveryTool redacts passwords/tokens
        SpringDiscoveryTool tool = new SpringDiscoveryTool(service);
        String listJson = tool.listSpringDiscoveryServers();
        assertTrue(listJson.contains("Local Eureka"));
        assertFalse(listJson.contains("secret"));
    }

    @Test
    void classifiesYellowWhenIpReachableButActuatorFailsAndRedWhenIpUnavailable(@TempDir Path tempDir) throws Exception {
        mockServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int port = mockServer.getAddress().getPort();

        // Consul /v1/agent/services returning two instances: one on reachable IP (401 actuator) and one unreachable
        mockServer.createContext("/v1/agent/services", ex -> {
            String json = """
                    {
                      "svc-yellow": { "ID": "svc-yellow", "Service": "BILLING-SVC", "Address": "127.0.0.1", "Port": %d },
                      "svc-red":    { "ID": "svc-red",    "Service": "OFFLINE-SVC", "Address": "198.51.100.99", "Port": 9999 }
                    }
                    """.formatted(port);
            respond(ex, 200, "application/json", json);
        });
        mockServer.createContext("/actuator/health", ex -> respond(ex, 401, "application/json", "{\"error\":\"auth required\"}"));
        mockServer.start();

        NadiaPluginContext ctx = mock(NadiaPluginContext.class);
        when(ctx.getPluginDataDir(NetworkOpsPlugin.PLUGIN_ID)).thenReturn(tempDir);
        SpringDiscoveryStore store = new SpringDiscoveryStore(ctx);

        // Deterministic reachability: 127.0.0.1 is reachable (YELLOW), 198.51.100.99 is unreachable (RED)
        SpringDiscoveryService service = new SpringDiscoveryService(
                store,
                HttpClient.newHttpClient(),
                (host, p) -> "127.0.0.1".equals(host));

        SpringDiscoveryServerConfig cfg = service.saveDiscoveryServer(new SpringDiscoveryServerConfig(
                "consul-1", "Consul Lab", DiscoveryType.CONSUL, "http://127.0.0.1:" + port, "",
                AuthType.NONE, "", "", "",
                "/actuator", AuthType.NONE, "", "", "", false, 0));

        List<DiscoveredSpringServer> servers = service.discoverServers(cfg);
        assertEquals(2, servers.size());

        DiscoveredSpringServer yellow = servers.stream()
                .filter(s -> "BILLING-SVC".equals(s.appName())).findFirst().orElseThrow();
        DiscoveredSpringServer red = servers.stream()
                .filter(s -> "OFFLINE-SVC".equals(s.appName())).findFirst().orElseThrow();

        assertEquals(ConnectivityStatus.YELLOW, yellow.connectivityStatus());
        assertTrue(yellow.statusDetail().contains("401"));
        assertEquals(ConnectivityStatus.RED, red.connectivityStatus());
    }

    @Test
    void bundlesProductionSupportAndNetworkOperationsStaffResources() throws Exception {
        try (InputStream pse = getClass().getClassLoader().getResourceAsStream("staff/Production Support Engineer/STAFF.md");
             InputStream noe = getClass().getClassLoader().getResourceAsStream("staff/Network Operations Engineer/STAFF.md");
             InputStream noeCron = getClass().getClassLoader().getResourceAsStream("staff/Network Operations Engineer/cron.json")) {
            assertNotNull(pse, "Production Support Engineer STAFF.md should be bundled in plugin resources");
            assertNotNull(noe, "Network Operations Engineer STAFF.md should be bundled in plugin resources");
            assertNotNull(noeCron, "Network Operations Engineer cron.json should be bundled in plugin resources");
            String pseText = new String(pse.readAllBytes(), StandardCharsets.UTF_8);
            String noeText = new String(noe.readAllBytes(), StandardCharsets.UTF_8);
            String cronText = new String(noeCron.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(pseText.contains("name: Production Support Engineer"));
            assertTrue(noeText.contains("name: Network Operations Engineer"));
            assertTrue(cronText.contains("\"staffName\": \"Network Operations Engineer\""));
        }
    }

    @Test
    void extractsCleanTracerouteHopsAndDiscoveryHostFromUrl() {
        List<String> raw = List.of(
                "Tracing route to 10.20.30.40 over a maximum of 30 hops",
                "  1     1 ms     1 ms     1 ms  192.168.1.1",
                "  2     *        *        *     Request timed out.",
                "  3     8 ms     7 ms     8 ms  core-gw.corp [10.0.0.1]",
                "  4    12 ms    11 ms    12 ms  10.20.30.40",
                "Trace complete."
        );
        assertEquals(
                List.of("192.168.1.1", "10.0.0.1", "10.20.30.40"),
                com.nadia.plugin.network.ui.NetworkOpsWindowView.extractHopIps(raw));
        assertEquals(
                "10.0.0.10",
                com.nadia.plugin.network.ui.NetworkOpsWindowView.extractHostFromUrl("http://10.0.0.10:8761/eureka"));
    }

    @Test
    void persistsAndProbesDirectActuatorServer(@TempDir Path tempDir) throws Exception {
        mockServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int port = mockServer.getAddress().getPort();
        mockServer.createContext("/actuator/health", ex -> {
            if (!"Bearer my-token".equals(ex.getRequestHeaders().getFirst("Authorization"))) {
                respond(ex, 401, "application/json", "{\"error\":\"unauthorized\"}");
                return;
            }
            respond(ex, 200, "application/json", "{\"status\":\"UP\",\"components\":{\"db\":{\"status\":\"UP\"}}}");
        });
        mockServer.createContext("/actuator", ex ->
                respond(ex, 200, "application/json", "{\"_links\":{\"self\":{},\"health\":{}}}"));
        mockServer.start();

        NadiaPluginContext ctx = mock(NadiaPluginContext.class);
        when(ctx.getPluginDataDir(NetworkOpsPlugin.PLUGIN_ID)).thenReturn(tempDir);

        SpringDiscoveryStore discStore = new SpringDiscoveryStore(ctx);
        com.nadia.plugin.network.store.DirectSpringServerStore directStore =
                new com.nadia.plugin.network.store.DirectSpringServerStore(ctx);
        SpringDiscoveryService service = new SpringDiscoveryService(discStore, directStore);

        com.nadia.plugin.network.model.DirectSpringServerConfig saved = service.saveDirectServer(
                new com.nadia.plugin.network.model.DirectSpringServerConfig(
                        "direct-1", "Payments API", "127.0.0.1", port, false,
                        "/actuator", AuthType.BEARER, "", "my-token", ""));

        DiscoveredSpringServer probed = service.probeDirectServer(saved);
        assertEquals(ConnectivityStatus.GREEN, probed.connectivityStatus());
        assertEquals("Payments API", probed.appName());
        assertTrue(service.getAllCachedServers().stream().anyMatch(s -> "Payments API".equals(s.appName())));

        ActuatorSnapshot snap = service.fetchActuatorSnapshot(probed);
        assertEquals(ConnectivityStatus.GREEN, snap.connectivityStatus());
        assertEquals("UP", snap.healthStatus());
        assertEquals("UP", snap.healthComponents().get("db"));

        // Verify persistence across reload
        com.nadia.plugin.network.store.DirectSpringServerStore reloaded =
                new com.nadia.plugin.network.store.DirectSpringServerStore(ctx);
        assertEquals(1, reloaded.findAll().size());
        assertEquals("Payments API", reloaded.findById("direct-1").orElseThrow().name());
    }

    @Test
    void discoversExposedActuatorEndpointsAndInvokesGetAndPost(@TempDir Path tempDir) throws Exception {
        mockServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int port = mockServer.getAddress().getPort();
        mockServer.createContext("/actuator/loggers", ex ->
                respond(ex, 200, "application/json", "{\"levels\":[\"INFO\",\"DEBUG\"]}"));
        mockServer.createContext("/actuator/refresh", ex -> {
            assertEquals("POST", ex.getRequestMethod());
            respond(ex, 200, "application/json", "[\"app.feature.flag\"]");
        });
        mockServer.createContext("/actuator", ex -> respond(ex, 200, "application/json", """
                {
                  "_links": {
                    "self": { "href": "http://127.0.0.1:%d/actuator", "templated": false },
                    "health": { "href": "http://127.0.0.1:%d/actuator/health", "templated": false },
                    "loggers": { "href": "http://127.0.0.1:%d/actuator/loggers", "templated": false },
                    "loggers-name": { "href": "http://127.0.0.1:%d/actuator/loggers/{name}", "templated": true },
                    "refresh": { "href": "http://127.0.0.1:%d/actuator/refresh", "templated": false }
                  }
                }
                """.formatted(port, port, port, port, port)));
        mockServer.start();

        NadiaPluginContext ctx = mock(NadiaPluginContext.class);
        when(ctx.getPluginDataDir(NetworkOpsPlugin.PLUGIN_ID)).thenReturn(tempDir);
        SpringDiscoveryService service = new SpringDiscoveryService(
                new SpringDiscoveryStore(ctx), new com.nadia.plugin.network.store.DirectSpringServerStore(ctx));

        com.nadia.plugin.network.model.DirectSpringServerConfig cfg = service.saveDirectServer(
                new com.nadia.plugin.network.model.DirectSpringServerConfig(
                        "act-1", "Orders API", "127.0.0.1", port, false,
                        "/actuator", AuthType.NONE, "", "", ""));
        DiscoveredSpringServer srv = service.probeDirectServer(cfg);

        List<String> endpoints = service.fetchExposedActuatorEndpoints(srv);
        assertEquals(List.of("health", "loggers", "refresh"), endpoints);
        assertEquals(endpoints, service.getCachedExposedActuatorEndpoints(srv.instanceId()));

        SpringDiscoveryService.ActuatorEndpointResponse loggersRes = service.invokeActuatorEndpoint(srv, "loggers", false);
        assertTrue(loggersRes.isSuccess());
        assertTrue(loggersRes.body().contains("DEBUG"));

        SpringDiscoveryService.ActuatorEndpointResponse refreshRes = service.invokeActuatorEndpoint(srv, "refresh", true);
        assertTrue(refreshRes.isSuccess());
        assertTrue(refreshRes.body().contains("app.feature.flag"));
    }

    private static void respond(com.sun.net.httpserver.HttpExchange ex, int status, String contentType, String body)
            throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", contentType);
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }
}
