package com.nadia.plugin.network.tool;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.nadia.app.annotation.NadiaTool;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaToolExtension;
import com.nadia.plugin.network.NetworkOpsRuntime;
import com.nadia.plugin.network.model.ActuatorSnapshot;
import com.nadia.plugin.network.model.DiscoveredSpringServer;
import com.nadia.plugin.network.model.SpringDiscoveryServerConfig;
import com.nadia.plugin.network.service.SpringDiscoveryService;
import org.pf4j.Extension;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * PF4J {@link NadiaToolExtension} exposing Spring Discovery Server inspection and Spring Boot
 * Actuator telemetry tools to Nadia and NOC specialist staff ({@code Production Support Engineer}
 * and {@code Network Operations Engineer}).
 *
 * <p><b>Security Invariant:</b> Never returns raw passwords, bearer tokens, or API keys stored in
 * {@link SpringDiscoveryServerConfig}; only redacted metadata is serialized.</p>
 *
 * <p><b>Threading Model:</b> Thread-safe; delegates network I/O to {@link SpringDiscoveryService}.</p>
 */
@Extension
public class SpringDiscoveryTool implements NadiaToolExtension {

    /** SLF4J logger for Spring Discovery tool invocations. */
    private static final Logger logger = LoggerFactory.getLogger(SpringDiscoveryTool.class);

    /** Backing Spring discovery &amp; Actuator service. */
    private final SpringDiscoveryService discoveryService;

    /** ISO-8601 JSON serializer for tool responses. */
    private final ObjectMapper objectMapper = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    /**
     * Default no-arg constructor used by PF4J extension discovery.
     */
    public SpringDiscoveryTool() {
        this((NadiaPluginContext) null);
    }

    /**
     * Constructs a {@code SpringDiscoveryTool} bound to the shared {@link NetworkOpsRuntime}.
     *
     * @param context optional host plugin context
     */
    public SpringDiscoveryTool(NadiaPluginContext context) {
        this(NetworkOpsRuntime.getOrCreate(context).getSpringDiscoveryService());
    }

    /**
     * Constructs a {@code SpringDiscoveryTool} with an explicit {@link SpringDiscoveryService} (for testing).
     *
     * @param discoveryService backing discovery service
     */
    public SpringDiscoveryTool(SpringDiscoveryService discoveryService) {
        this.discoveryService = discoveryService;
    }

    /**
     * Lists all configured Spring Discovery Servers (with credentials redacted).
     *
     * @return JSON array of configured discovery servers
     */
    @NadiaTool(
            name = "listSpringDiscoveryServers",
            description = "List all configured Spring Discovery Servers (Eureka, Consul, Spring Boot Admin, Nacos, Kubernetes, Custom JSON) in the Network Operations Center with redacted credential metadata.")
    public String listSpringDiscoveryServers() {
        logger.info("[SpringDiscoveryTool] listSpringDiscoveryServers called");
        try {
            List<Map<String, Object>> sanitized = new ArrayList<>();
            for (SpringDiscoveryServerConfig cfg : discoveryService.listDiscoveryServers()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", cfg.id());
                m.put("name", cfg.name());
                m.put("discoveryType", cfg.discoveryType().name());
                m.put("baseUrl", cfg.baseUrl());
                m.put("namespace", cfg.namespace());
                m.put("discoveryAuthType", cfg.discoveryAuthType().name());
                m.put("actuatorBasePath", cfg.actuatorBasePath());
                m.put("actuatorAuthType", cfg.actuatorAuthType().name());
                m.put("actuatorUseHttps", cfg.actuatorUseHttps());
                m.put("actuatorPortOverride", cfg.actuatorPortOverride());
                sanitized.add(m);
            }
            return objectMapper.writeValueAsString(sanitized);
        } catch (Exception ex) {
            return "{\"error\": \"Failed to list Spring discovery servers: " + ex.getMessage() + "\"}";
        }
    }

    /**
     * Queries one or all configured Spring Discovery Servers and returns every discovered Spring
     * server with its live Green/Yellow/Red Actuator connectivity status.
     *
     * @param discoveryServerName optional discovery server name or ID filter (blank queries all)
     * @return JSON object containing discovered Spring servers and status counts
     */
    @NadiaTool(
            name = "discoverSpringServices",
            description = "Query configured Spring Discovery Server(s) and return every discovered Spring application instance with its live GREEN (Actuator connected), YELLOW (IP reachable, Actuator failed), or RED (IP unreachable) status. Optionally filter by discoveryServerName.")
    public String discoverSpringServices(String discoveryServerName) {
        logger.info("[SpringDiscoveryTool] discoverSpringServices called (filter='{}')", discoveryServerName);
        try {
            List<SpringDiscoveryServerConfig> targets = discoveryService.listDiscoveryServers();
            if (discoveryServerName != null && !discoveryServerName.isBlank()) {
                String q = discoveryServerName.trim().toLowerCase(Locale.ROOT);
                targets = targets.stream()
                        .filter(c -> c.name().toLowerCase(Locale.ROOT).contains(q) || c.id().equalsIgnoreCase(q))
                        .toList();
            }
            List<DiscoveredSpringServer> discovered = new ArrayList<>();
            for (SpringDiscoveryServerConfig cfg : targets) {
                discovered.addAll(discoveryService.discoverServers(cfg));
            }
            long green = discovered.stream().filter(s -> s.connectivityStatus() == DiscoveredSpringServer.ConnectivityStatus.GREEN).count();
            long yellow = discovered.stream().filter(s -> s.connectivityStatus() == DiscoveredSpringServer.ConnectivityStatus.YELLOW).count();
            long red = discovered.stream().filter(s -> s.connectivityStatus() == DiscoveredSpringServer.ConnectivityStatus.RED).count();

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("total", discovered.size());
            result.put("green", green);
            result.put("yellow", yellow);
            result.put("red", red);
            result.put("servers", discovered);
            return objectMapper.writeValueAsString(result);
        } catch (Exception ex) {
            return "{\"error\": \"Failed to discover Spring services: " + ex.getMessage() + "\"}";
        }
    }

    /**
     * Fetches live Spring Boot Actuator telemetry (health, CPU, JVM memory, threads, uptime, HTTP
     * request stats, disk space, and info) for a discovered Spring server matched by app name,
     * host/IP, or instance ID.
     *
     * @param serverQuery app name, IP/host, or instance ID of the discovered server
     * @return JSON representation of {@link ActuatorSnapshot}
     */
    @NadiaTool(
            name = "getSpringActuatorTelemetry",
            description = "Fetch live Spring Boot Actuator health, CPU, JVM memory, thread counts, uptime, HTTP request stats, disk usage, and app info for a discovered Spring server matched by app name, IP/host, or instanceId.")
    public String getSpringActuatorTelemetry(String serverQuery) {
        logger.info("[SpringDiscoveryTool] getSpringActuatorTelemetry called for '{}'", serverQuery);
        if (serverQuery == null || serverQuery.isBlank()) {
            return "{\"error\": \"Parameter 'serverQuery' (app name, IP/host, or instanceId) is required.\"}";
        }
        try {
            List<DiscoveredSpringServer> all = discoveryService.getAllCachedServers();
            if (all.isEmpty()) {
                discoveryService.discoverAll();
                all = discoveryService.getAllCachedServers();
            }
            String q = serverQuery.trim().toLowerCase(Locale.ROOT);
            DiscoveredSpringServer match = all.stream()
                    .filter(s -> s.instanceId().equalsIgnoreCase(q)
                            || s.appName().toLowerCase(Locale.ROOT).contains(q)
                            || s.host().toLowerCase(Locale.ROOT).contains(q)
                            || s.ipAddress().toLowerCase(Locale.ROOT).contains(q))
                    .findFirst()
                    .orElse(null);
            if (match == null) {
                return "{\"error\": \"No discovered Spring server matched '" + serverQuery + "'. Run discoverSpringServices first.\"}";
            }
            ActuatorSnapshot snapshot = discoveryService.fetchActuatorSnapshot(match);
            return objectMapper.writeValueAsString(snapshot);
        } catch (Exception ex) {
            return "{\"error\": \"Failed to fetch Spring Actuator telemetry: " + ex.getMessage() + "\"}";
        }
    }
}
