package com.nadia.plugin.network.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nadia.plugin.network.model.ActuatorSnapshot;
import com.nadia.plugin.network.model.DirectSpringServerConfig;
import com.nadia.plugin.network.model.DiscoveredSpringServer;
import com.nadia.plugin.network.model.DiscoveredSpringServer.ConnectivityStatus;
import com.nadia.plugin.network.model.SpringDiscoveryServerConfig;
import com.nadia.plugin.network.model.SpringDiscoveryServerConfig.AuthType;
import com.nadia.plugin.network.store.DirectSpringServerStore;
import com.nadia.plugin.network.store.SpringDiscoveryStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiPredicate;

/**
 * Service responsible for discovering Spring application instances from configured Spring Discovery
 * Servers (Eureka, Consul, Spring Boot Admin, Nacos, Kubernetes, or Custom JSON registries),
 * evaluating each instance's Green/Yellow/Red Actuator connectivity status, and fetching live
 * Spring Boot Actuator telemetry snapshots.
 *
 * <p><b>Connectivity Classification:</b>
 * <ul>
 *   <li>{@link ConnectivityStatus#GREEN}: Authenticated HTTP 2xx response from Spring Actuator
 *       ({@code /actuator/health} or root {@code /actuator}).</li>
 *   <li>{@link ConnectivityStatus#YELLOW}: Host/IP is reachable via TCP or ICMP, but the Actuator
 *       HTTP probe failed (e.g., 401/403 authentication error, 404 disabled endpoint, or 5xx).</li>
 *   <li>{@link ConnectivityStatus#RED}: Host/IP is unreachable.</li>
 * </ul>
 * </p>
 *
 * <p><b>Threading Model:</b> Thread-safe. Uses a shared Java {@link HttpClient} with bounded
 * timeouts and concurrent maps for discovered server caches. All blocking I/O methods should be
 * invoked off the JavaFX Application Thread.</p>
 */
public class SpringDiscoveryService {

    /** SLF4J logger for discovery and Actuator probing diagnostics. */
    private static final Logger logger = LoggerFactory.getLogger(SpringDiscoveryService.class);

    /** Default HTTP connection timeout for discovery and Actuator probes. */
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(4);

    /** Default per-request HTTP timeout for discovery and Actuator probes. */
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(5);

    /** Socket/ICMP reachability timeout in milliseconds for Yellow vs. Red classification. */
    private static final int REACHABILITY_TIMEOUT_MS = 1500;

    /** Prefix for {@link DiscoveredSpringServer#discoveryServerId()} on directly configured servers. */
    public static final String DIRECT_SERVER_PREFIX = "direct:";

    /** Persistence store for configured Spring Discovery Servers. */
    private final SpringDiscoveryStore store;

    /** Persistence store for directly configured standalone Spring Actuator servers. */
    private final DirectSpringServerStore directStore;

    /** Shared HTTP client used for registry queries and Actuator calls. */
    private final HttpClient httpClient;

    /** JSON parser for registry and Actuator payloads. */
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** Reachability predicate {@code (host, port) -> boolean}; injectable for deterministic unit tests. */
    private final BiPredicate<String, Integer> hostReachabilityProbe;

    /** Latest discovered server list per discovery server ID. */
    private final Map<String, List<DiscoveredSpringServer>> discoveredByRegistry = new ConcurrentHashMap<>();

    /** Latest probed status per directly configured Spring server ID. */
    private final Map<String, DiscoveredSpringServer> probedDirectServers = new ConcurrentHashMap<>();

    /** Latest error message (if any) per discovery server ID from the most recent discovery sweep. */
    private final Map<String, String> lastErrorByRegistry = new ConcurrentHashMap<>();

    /** Cached exposed Actuator endpoint names per server instanceId (populated from root {@code /actuator}). */
    private final Map<String, List<String>> cachedEndpointsByInstance = new ConcurrentHashMap<>();

    /** Previous Actuator snapshot per instanceId used to detect and emit telemetry data-change events. */
    private final Map<String, ActuatorSnapshot> previousSnapshotsByInstance = new ConcurrentHashMap<>();

    /** Optional NOC event bus for publishing system-added and Actuator data-change events. */
    private volatile NocEventBus eventBus;

    /**
     * Attaches the {@link NocEventBus} used to publish system-added and {@code system_data_review} events.
     *
     * @param eventBus NOC event bus (nullable)
     */
    public void setEventBus(NocEventBus eventBus) {
        this.eventBus = eventBus;
    }

    /**
     * Returns an immutable copy of the latest cached {@link ActuatorSnapshot} per server instance ID.
     *
     * @return map of instanceId to latest {@link ActuatorSnapshot}
     */
    public Map<String, ActuatorSnapshot> getAllCachedActuatorSnapshots() {
        return Map.copyOf(previousSnapshotsByInstance);
    }

    /**
     * Result of invoking an individual Spring Boot Actuator endpoint via GET or POST.
     *
     * @param statusCode HTTP status code, or {@code -1} on connection error
     * @param body       response body (pretty-printed JSON when applicable)
     * @param error      error message if the request failed, otherwise {@code null}
     */
    public record ActuatorEndpointResponse(int statusCode, String body, String error) {
        /**
         * Returns {@code true} when the HTTP response status is 2xx.
         *
         * @return {@code true} on 2xx
         */
        public boolean isSuccess() {
            return statusCode >= 200 && statusCode < 300;
        }
    }

    /**
     * Constructs a {@code SpringDiscoveryService} with default HTTP client and reachability probes.
     *
     * @param store discovery server configuration store
     */
    public SpringDiscoveryService(SpringDiscoveryStore store) {
        this(store, new DirectSpringServerStore(null));
    }

    /**
     * Constructs a {@code SpringDiscoveryService} with both discovery and direct server stores.
     *
     * @param store       discovery server configuration store
     * @param directStore standalone direct Spring server store
     */
    public SpringDiscoveryService(SpringDiscoveryStore store, DirectSpringServerStore directStore) {
        this(store, directStore,
                HttpClient.newBuilder()
                        .connectTimeout(CONNECT_TIMEOUT)
                        .followRedirects(HttpClient.Redirect.NORMAL)
                        .build(),
                SpringDiscoveryService::defaultIsHostReachable);
    }

    /**
     * Constructs a {@code SpringDiscoveryService} with custom HTTP client and reachability probe
     * (primarily for unit tests).
     *
     * @param store                 discovery server configuration store
     * @param httpClient            HTTP client to use
     * @param hostReachabilityProbe predicate testing whether {@code (host, port)} is reachable
     */
    public SpringDiscoveryService(SpringDiscoveryStore store,
                                  HttpClient httpClient,
                                  BiPredicate<String, Integer> hostReachabilityProbe) {
        this(store, new DirectSpringServerStore(null), httpClient, hostReachabilityProbe);
    }

    /**
     * Constructs a {@code SpringDiscoveryService} with explicit stores, HTTP client, and reachability probe.
     *
     * @param store                 discovery server configuration store
     * @param directStore           standalone direct Spring server store
     * @param httpClient            HTTP client to use
     * @param hostReachabilityProbe predicate testing whether {@code (host, port)} is reachable
     */
    public SpringDiscoveryService(SpringDiscoveryStore store,
                                  DirectSpringServerStore directStore,
                                  HttpClient httpClient,
                                  BiPredicate<String, Integer> hostReachabilityProbe) {
        this.store = store;
        this.directStore = directStore != null ? directStore : new DirectSpringServerStore(null);
        this.httpClient = httpClient;
        this.hostReachabilityProbe = hostReachabilityProbe != null
                ? hostReachabilityProbe
                : SpringDiscoveryService::defaultIsHostReachable;
    }

    /**
     * Returns the backing {@link SpringDiscoveryStore}.
     *
     * @return discovery configuration store
     */
    public SpringDiscoveryStore getStore() {
        return store;
    }

    /**
     * Returns all configured discovery servers.
     *
     * @return immutable list of {@link SpringDiscoveryServerConfig}
     */
    public List<SpringDiscoveryServerConfig> listDiscoveryServers() {
        return store.findAll();
    }

    /**
     * Saves a discovery server configuration.
     *
     * @param config configuration to add or update
     * @return saved configuration
     */
    public SpringDiscoveryServerConfig saveDiscoveryServer(SpringDiscoveryServerConfig config) {
        boolean isNew = store.findById(config.id()).isEmpty();
        SpringDiscoveryServerConfig saved = store.save(config);
        if (isNew && eventBus != null) {
            eventBus.publish(
                    NocEventBus.EVENT_DISCOVERY_SERVER_ADDED,
                    saved.name(),
                    "Added " + saved.discoveryType().getDisplayName() + " discovery server (" + saved.baseUrl() + ")");
        }
        return saved;
    }

    /**
     * Deletes a discovery server configuration and clears its cached discovered instances.
     *
     * @param id discovery server ID
     * @return {@code true} if removed
     */
    public boolean deleteDiscoveryServer(String id) {
        discoveredByRegistry.remove(id);
        lastErrorByRegistry.remove(id);
        return store.delete(id);
    }

    /**
     * Returns the most recently cached discovered servers for a specific discovery server ID.
     *
     * @param discoveryServerId discovery server ID
     * @return immutable list of discovered servers (empty if none cached)
     */
    public List<DiscoveredSpringServer> getCachedServers(String discoveryServerId) {
        return discoveredByRegistry.getOrDefault(discoveryServerId, List.of());
    }

    /**
     * Returns the last error encountered when polling a specific discovery server, if any.
     *
     * @param discoveryServerId discovery server ID
     * @return optional error message
     */
    public Optional<String> getLastRegistryError(String discoveryServerId) {
        return Optional.ofNullable(lastErrorByRegistry.get(discoveryServerId));
    }

    /**
     * Returns all directly configured standalone Spring servers.
     *
     * @return immutable list of {@link DirectSpringServerConfig}
     */
    public List<DirectSpringServerConfig> listDirectServers() {
        return directStore.findAll();
    }

    /**
     * Saves a standalone direct Spring server configuration.
     *
     * @param config direct server configuration to add or update
     * @return saved configuration
     */
    public DirectSpringServerConfig saveDirectServer(DirectSpringServerConfig config) {
        boolean isNew = directStore.findById(config.id()).isEmpty();
        DirectSpringServerConfig saved = directStore.save(config);
        if (isNew && eventBus != null) {
            eventBus.publish(
                    NocEventBus.EVENT_DIRECT_SERVER_ADDED,
                    saved.name(),
                    "Added direct Spring Actuator server (" + saved.resolvedActuatorUrl() + ")");
        }
        return saved;
    }

    /**
     * Deletes a standalone direct Spring server configuration and removes its cached status.
     *
     * @param id direct server ID
     * @return {@code true} if removed
     */
    public boolean deleteDirectServer(String id) {
        probedDirectServers.remove(id);
        return directStore.delete(id);
    }

    /**
     * Probes a single directly configured Spring server for Green / Yellow / Red Actuator connectivity
     * and caches the result.
     *
     * @param config direct server configuration
     * @return probed {@link DiscoveredSpringServer}
     */
    public DiscoveredSpringServer probeDirectServer(DirectSpringServerConfig config) {
        if (config == null) {
            throw new IllegalArgumentException("DirectSpringServerConfig must not be null");
        }
        String actuatorUrl = config.resolvedActuatorUrl();
        Instant now = Instant.now();
        ActuatorAuth auth = new ActuatorAuth(
                config.actuatorAuthType(),
                config.actuatorUsername(),
                config.actuatorPasswordOrToken(),
                config.actuatorHeaderName());

        HttpProbeResult healthRes = sendActuatorGet(actuatorUrl + "/health", auth);
        if (!healthRes.isSuccess() && healthRes.statusCode == 404) {
            healthRes = sendActuatorGet(actuatorUrl, auth);
        }

        ConnectivityStatus connStatus;
        String detail;
        if (healthRes.isSuccess()) {
            connStatus = ConnectivityStatus.GREEN;
            String reported = "UP";
            if (healthRes.body != null && !healthRes.body.isBlank()) {
                try {
                    reported = textOrDefault(objectMapper.readTree(healthRes.body).path("status"), "UP");
                } catch (Exception ignored) {
                    // Non-JSON 200 OK still qualifies as Green
                }
            }
            detail = "Actuator " + reported + " (HTTP " + healthRes.statusCode + ")";
        } else if (hostReachabilityProbe.test(config.host(), config.port())) {
            connStatus = ConnectivityStatus.YELLOW;
            detail = "IP reachable, Actuator failed: " + formatActuatorFailure(healthRes);
        } else {
            connStatus = ConnectivityStatus.RED;
            detail = "Host unavailable (" + config.host() + ":" + config.port() + ")";
        }

        DiscoveredSpringServer result = new DiscoveredSpringServer(
                DIRECT_SERVER_PREFIX + config.id(),
                DIRECT_SERVER_PREFIX + config.id(),
                "Direct Servers",
                config.name(),
                config.host(),
                config.host(),
                config.port(),
                actuatorUrl,
                connStatus == ConnectivityStatus.GREEN ? "UP" : "UNKNOWN",
                connStatus,
                detail,
                now
        );
        probedDirectServers.put(config.id(), result);
        return result;
    }

    /**
     * Probes every directly configured Spring server and returns the updated list.
     *
     * @return list of probed direct servers
     */
    public List<DiscoveredSpringServer> probeAllDirectServers() {
        List<DiscoveredSpringServer> results = new ArrayList<>();
        for (DirectSpringServerConfig cfg : directStore.findAll()) {
            results.add(probeDirectServer(cfg));
        }
        return List.copyOf(results);
    }

    /**
     * Returns the latest cached probe result for a direct server, or a placeholder RED/unchecked
     * representation if it has not been probed yet.
     *
     * @param config direct server configuration
     * @return cached or initial {@link DiscoveredSpringServer}
     */
    public Optional<DiscoveredSpringServer> getCachedDirectServer(DirectSpringServerConfig config) {
        if (config == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(probedDirectServers.get(config.id()));
    }

    /**
     * Returns a flattened immutable list of all cached discovered servers across every configured
     * discovery server plus all directly configured Spring servers, preserving configuration order.
     *
     * @return flattened list of {@link DiscoveredSpringServer}
     */
    public List<DiscoveredSpringServer> getAllCachedServers() {
        List<DiscoveredSpringServer> all = new ArrayList<>();
        for (SpringDiscoveryServerConfig cfg : store.findAll()) {
            all.addAll(discoveredByRegistry.getOrDefault(cfg.id(), List.of()));
        }
        for (DirectSpringServerConfig direct : directStore.findAll()) {
            DiscoveredSpringServer cached = probedDirectServers.get(direct.id());
            if (cached != null) {
                all.add(cached);
            }
        }
        return List.copyOf(all);
    }

    /**
     * Queries every configured discovery server and probes all discovered instances as well as
     * all directly configured Spring servers.
     *
     * @return map of discovery server ID to its freshly discovered &amp; probed instances
     */
    public Map<String, List<DiscoveredSpringServer>> discoverAll() {
        Map<String, List<DiscoveredSpringServer>> results = new LinkedHashMap<>();
        for (SpringDiscoveryServerConfig cfg : store.findAll()) {
            results.put(cfg.id(), discoverServers(cfg));
        }
        probeAllDirectServers();
        return results;
    }

    /**
     * Queries a single Spring Discovery Server, parses all registered instances according to its
     * {@link SpringDiscoveryServerConfig.DiscoveryType}, and probes each instance for Green/Yellow/Red
     * Actuator connectivity.
     *
     * @param config discovery server configuration
     * @return list of discovered and probed {@link DiscoveredSpringServer} instances
     */
    public List<DiscoveredSpringServer> discoverServers(SpringDiscoveryServerConfig config) {
        if (config == null || config.baseUrl().isBlank()) {
            return List.of();
        }
        try {
            List<RawDiscoveredInstance> rawInstances = switch (config.discoveryType()) {
                case EUREKA -> queryEureka(config);
                case CONSUL -> queryConsul(config);
                case SPRING_BOOT_ADMIN -> querySpringBootAdmin(config);
                case NACOS -> queryNacos(config);
                case KUBERNETES -> queryKubernetes(config);
                case CUSTOM_JSON -> queryCustomJson(config);
            };

            List<DiscoveredSpringServer> previous = discoveredByRegistry.getOrDefault(config.id(), List.of());
            List<DiscoveredSpringServer> probed = new ArrayList<>(rawInstances.size());
            for (RawDiscoveredInstance raw : rawInstances) {
                probed.add(probeInstance(config, raw));
            }
            discoveredByRegistry.put(config.id(), List.copyOf(probed));
            lastErrorByRegistry.remove(config.id());

            // Emit monitored_system_added for newly discovered instances and actuator_data_changed on status shifts
            if (eventBus != null) {
                Map<String, DiscoveredSpringServer> prevById = new LinkedHashMap<>();
                for (DiscoveredSpringServer p : previous) {
                    prevById.put(p.instanceId(), p);
                }
                for (DiscoveredSpringServer cur : probed) {
                    DiscoveredSpringServer old = prevById.get(cur.instanceId());
                    if (old == null) {
                        eventBus.publish(
                                NocEventBus.EVENT_MONITORED_SYSTEM_ADDED,
                                cur.displayLabel(),
                                "Discovered via " + config.name() + " [" + cur.connectivityStatus().name() + "]");
                    } else if (old.connectivityStatus() != cur.connectivityStatus()) {
                        eventBus.publishSystemDataReview(
                                cur.displayLabel(),
                                "Connectivity changed: " + old.connectivityStatus() + " -> " + cur.connectivityStatus()
                                        + " (" + cur.statusDetail() + ")");
                    }
                }
            }
            return probed;
        } catch (Exception ex) {
            String msg = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
            logger.warn("[SpringDiscoveryService] Failed to query {} ({}): {}",
                    config.name(), config.discoveryType(), msg);
            lastErrorByRegistry.put(config.id(), msg);
            return discoveredByRegistry.getOrDefault(config.id(), List.of());
        }
    }

    /**
     * Fetches a full Spring Boot Actuator telemetry snapshot for a discovered server, updating its
     * cached Green/Yellow/Red connectivity status as well.
     *
     * @param server discovered server to inspect
     * @return populated {@link ActuatorSnapshot}
     */
    public ActuatorSnapshot fetchActuatorSnapshot(DiscoveredSpringServer server) {
        if (server == null) {
            throw new IllegalArgumentException("DiscoveredSpringServer must not be null");
        }
        ActuatorAuth auth = resolveActuatorAuth(server);
        String actuatorBase = server.actuatorUrl();
        Instant now = Instant.now();

        // 1. Probe /health first to determine Green / Yellow / Red and extract component statuses
        String healthStatus = "UNKNOWN";
        Map<String, String> components = new LinkedHashMap<>();
        long diskFree = -1L;
        long diskTotal = -1L;
        ConnectivityStatus status;
        String detail;

        HttpProbeResult healthProbe = sendActuatorGet(actuatorBase + "/health", auth);
        boolean actuatorConnected = healthProbe.isSuccess();
        if (!actuatorConnected && healthProbe.statusCode == 404) {
            // Some services disable /health but expose root /actuator
            HttpProbeResult rootProbe = sendActuatorGet(actuatorBase, auth);
            if (rootProbe.isSuccess()) {
                actuatorConnected = true;
                detail = "Actuator connected (root 200 OK; /health disabled)";
            } else {
                detail = formatActuatorFailure(healthProbe);
            }
        } else if (actuatorConnected) {
            detail = "Actuator connected (HTTP " + healthProbe.statusCode + ")";
        } else {
            detail = formatActuatorFailure(healthProbe);
        }

        if (actuatorConnected) {
            status = ConnectivityStatus.GREEN;
            if (healthProbe.isSuccess() && healthProbe.body != null && !healthProbe.body.isBlank()) {
                try {
                    JsonNode root = objectMapper.readTree(healthProbe.body);
                    healthStatus = textOrDefault(root.path("status"), "UP");
                    JsonNode comps = root.path("components");
                    if (comps.isObject()) {
                        comps.fields().forEachRemaining(entry -> {
                            String compName = entry.getKey();
                            JsonNode compNode = entry.getValue();
                            components.put(compName, textOrDefault(compNode.path("status"), "UNKNOWN"));
                        });
                        JsonNode diskDetails = comps.path("diskSpace").path("details");
                        if (diskDetails.isObject()) {
                            diskFree = diskDetails.path("free").asLong(-1L);
                            diskTotal = diskDetails.path("total").asLong(-1L);
                        }
                    }
                    detail = "Actuator " + healthStatus + " (HTTP " + healthProbe.statusCode + ")";
                } catch (Exception ex) {
                    logger.debug("[SpringDiscoveryService] Non-JSON /health payload from {}: {}", actuatorBase, ex.getMessage());
                }
            }
        } else {
            String targetHost = !server.ipAddress().isBlank() ? server.ipAddress() : server.host();
            boolean reachable = hostReachabilityProbe.test(targetHost, server.port());
            if (reachable) {
                status = ConnectivityStatus.YELLOW;
                detail = "IP reachable, Actuator failed: " + detail;
            } else {
                status = ConnectivityStatus.RED;
                detail = "Host unreachable (" + targetHost + ":" + server.port() + ")";
            }
            updateCachedServerStatus(server, status, detail, now);
            return new ActuatorSnapshot(
                    server.instanceId(), server.appName(), server.host(), server.port(), actuatorBase,
                    status, detail, "UNAVAILABLE", Map.of(),
                    -1.0, -1.0, -1L, -1L, -1, -1, -1, -1.0, -1L, -1L,
                    -1L, -1.0, -1.0, "", "", "", List.of(), now
            );
        }

        // 2. Fetch root /actuator links to know exposed endpoints
        List<String> endpoints = parseActuatorRootEndpoints(sendActuatorGet(actuatorBase, auth));
        if (!endpoints.isEmpty()) {
            cachedEndpointsByInstance.put(server.instanceId(), endpoints);
        }

        // 3. Fetch /info for app/java/spring version metadata
        String appVersion = "";
        String javaVersion = "";
        String springBootVersion = "";
        HttpProbeResult infoRes = sendActuatorGet(actuatorBase + "/info", auth);
        if (infoRes.isSuccess() && infoRes.body != null && !infoRes.body.isBlank()) {
            try {
                JsonNode info = objectMapper.readTree(infoRes.body);
                appVersion = firstNonBlank(
                        info.path("build").path("version").asText(""),
                        info.path("app").path("version").asText(""),
                        info.path("git").path("commit").path("id").path("abbrev").asText(""));
                javaVersion = firstNonBlank(
                        info.path("java").path("version").asText(""),
                        info.path("java").path("runtime").path("version").asText(""));
                springBootVersion = info.path("build").path("spring-boot").asText("");
            } catch (Exception ignored) {
                // Ignore malformed /info payload
            }
        }

        // 4. Fetch core Micrometer metrics from /actuator/metrics/<name>
        double systemCpu = fetchSingleMetricValue(actuatorBase, "system.cpu.usage", auth);
        double processCpu = fetchSingleMetricValue(actuatorBase, "process.cpu.usage", auth);
        long memUsed = (long) fetchSingleMetricValue(actuatorBase, "jvm.memory.used", auth);
        long memMax = (long) fetchSingleMetricValue(actuatorBase, "jvm.memory.max", auth);
        int threadsLive = (int) fetchSingleMetricValue(actuatorBase, "jvm.threads.live", auth);
        int threadsPeak = (int) fetchSingleMetricValue(actuatorBase, "jvm.threads.peak", auth);
        int threadsDaemon = (int) fetchSingleMetricValue(actuatorBase, "jvm.threads.daemon", auth);
        double uptimeSecs = fetchSingleMetricValue(actuatorBase, "process.uptime", auth);

        if (diskFree < 0) {
            diskFree = (long) fetchSingleMetricValue(actuatorBase, "disk.free", auth);
        }
        if (diskTotal < 0) {
            diskTotal = (long) fetchSingleMetricValue(actuatorBase, "disk.total", auth);
        }

        HttpMetricStats httpStats = fetchHttpMetrics(actuatorBase, auth);

        updateCachedServerStatus(server, status, detail, now);

        ActuatorSnapshot snapshot = new ActuatorSnapshot(
                server.instanceId(),
                server.appName(),
                server.host(),
                server.port(),
                actuatorBase,
                status,
                detail,
                healthStatus,
                components,
                systemCpu,
                processCpu,
                memUsed,
                memMax,
                threadsLive,
                threadsPeak,
                threadsDaemon,
                uptimeSecs,
                diskFree,
                diskTotal,
                httpStats.count,
                httpStats.meanMs,
                httpStats.maxMs,
                appVersion,
                javaVersion,
                springBootVersion,
                endpoints,
                now
        );
        detectAndEmitActuatorChanges(snapshot);
        return snapshot;
    }

    /**
     * Compares a newly fetched {@link ActuatorSnapshot} against the previous snapshot for the same
     * instance and publishes {@link NocEventBus#EVENT_ACTUATOR_DATA_CHANGED} whenever connectivity,
     * health, components, version, or significant resource metrics change.
     *
     * @param current newly captured snapshot
     */
    private void detectAndEmitActuatorChanges(ActuatorSnapshot current) {
        ActuatorSnapshot prev = previousSnapshotsByInstance.put(current.instanceId(), current);
        if (prev == null || eventBus == null) {
            return;
        }
        List<String> diffs = new ArrayList<>();
        if (prev.connectivityStatus() != current.connectivityStatus()) {
            diffs.add("connectivity " + prev.connectivityStatus() + "->" + current.connectivityStatus());
        }
        if (!prev.healthStatus().equalsIgnoreCase(current.healthStatus())) {
            diffs.add("health " + prev.healthStatus() + "->" + current.healthStatus());
        }
        if (!prev.healthComponents().equals(current.healthComponents())) {
            diffs.add("healthComponents updated (" + current.healthComponents() + ")");
        }
        if (!prev.appVersion().equals(current.appVersion()) && !current.appVersion().isBlank()) {
            diffs.add("version " + prev.appVersion() + "->" + current.appVersion());
        }
        if (prev.systemCpuUsage() >= 0 && current.systemCpuUsage() >= 0
                && Math.abs(current.systemCpuUsage() - prev.systemCpuUsage()) >= 0.10) {
            diffs.add(String.format(Locale.ROOT, "CPU %.1f%%->%.1f%%",
                    prev.systemCpuUsage() * 100.0, current.systemCpuUsage() * 100.0));
        }
        if (prev.jvmMemoryPercent() >= 0 && current.jvmMemoryPercent() >= 0
                && Math.abs(current.jvmMemoryPercent() - prev.jvmMemoryPercent()) >= 10.0) {
            diffs.add(String.format(Locale.ROOT, "JVM mem %.1f%%->%.1f%%",
                    prev.jvmMemoryPercent(), current.jvmMemoryPercent()));
        }
        if (!diffs.isEmpty()) {
            eventBus.publishSystemDataReview(
                    current.appName() + " (" + current.host() + ":" + current.port() + ")",
                    String.join("; ", diffs));
        }
    }

    // -------------------------------------------------------------------------
    // Discovery Protocol Clients
    // -------------------------------------------------------------------------

    /**
     * Queries a Spring Cloud Netflix Eureka server ({@code /eureka/apps}) supporting both JSON and XML.
     *
     * @param config discovery server configuration
     * @return list of raw discovered instances
     * @throws Exception if the HTTP call or response parsing fails
     */
    private List<RawDiscoveredInstance> queryEureka(SpringDiscoveryServerConfig config) throws Exception {
        String url = config.baseUrl().endsWith("/eureka/apps")
                ? config.baseUrl()
                : config.baseUrl() + "/eureka/apps";
        HttpRequest.Builder req = newDiscoveryRequestBuilder(url, config)
                .header("Accept", "application/json, application/xml;q=0.9");
        HttpResponse<String> resp = httpClient.send(req.GET().build(), HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw new IllegalStateException("Eureka returned HTTP " + resp.statusCode());
        }
        String body = resp.body() != null ? resp.body().trim() : "";
        if (body.startsWith("<")) {
            return parseEurekaXml(body);
        }
        return parseEurekaJson(body);
    }

    /**
     * Parses a Eureka {@code /eureka/apps} JSON response.
     *
     * @param json raw JSON string
     * @return list of raw instances
     * @throws Exception on JSON parse error
     */
    private List<RawDiscoveredInstance> parseEurekaJson(String json) throws Exception {
        List<RawDiscoveredInstance> list = new ArrayList<>();
        JsonNode root = objectMapper.readTree(json);
        JsonNode appsNode = root.path("applications").path("application");
        for (JsonNode appNode : asIterable(appsNode)) {
            String appName = textOrDefault(appNode.path("name"), "UNKNOWN-APP");
            JsonNode instances = appNode.path("instance");
            for (JsonNode inst : asIterable(instances)) {
                String instanceId = textOrDefault(inst.path("instanceId"), "");
                String hostName = textOrDefault(inst.path("hostName"), "");
                String ipAddr = textOrDefault(inst.path("ipAddr"), hostName);
                int port = extractEurekaPort(inst);
                boolean secure = inst.path("securePort").path("@enabled").asBoolean(false);
                String status = textOrDefault(inst.path("status"), "UP");
                String mgmtPortStr = inst.path("metadata").path("management.port").asText("");
                String mgmtContextPath = inst.path("metadata").path("management.context-path").asText("");
                int mgmtPort = parsePositiveInt(mgmtPortStr, port);
                list.add(new RawDiscoveredInstance(
                        instanceId, appName, hostName.isBlank() ? ipAddr : hostName,
                        ipAddr, mgmtPort, secure, status, null, mgmtContextPath));
            }
        }
        return list;
    }

    /**
     * Parses a Eureka {@code /eureka/apps} XML response when a server does not honor JSON Accept headers.
     *
     * @param xml raw XML string
     * @return list of raw instances
     * @throws Exception on XML parse error
     */
    private List<RawDiscoveredInstance> parseEurekaXml(String xml) throws Exception {
        List<RawDiscoveredInstance> list = new ArrayList<>();
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        Document doc = dbf.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
        NodeList apps = doc.getElementsByTagName("application");
        for (int i = 0; i < apps.getLength(); i++) {
            Element appEl = (Element) apps.item(i);
            String appName = childText(appEl, "name", "UNKNOWN-APP");
            NodeList instances = appEl.getElementsByTagName("instance");
            for (int j = 0; j < instances.getLength(); j++) {
                Element inst = (Element) instances.item(j);
                String instanceId = childText(inst, "instanceId", "");
                String hostName = childText(inst, "hostName", "");
                String ipAddr = childText(inst, "ipAddr", hostName);
                int port = parsePositiveInt(childText(inst, "port", "8080"), 8080);
                String status = childText(inst, "status", "UP");
                list.add(new RawDiscoveredInstance(
                        instanceId, appName, hostName.isBlank() ? ipAddr : hostName,
                        ipAddr, port, false, status, null, ""));
            }
        }
        return list;
    }

    /**
     * Queries a Spring Cloud Consul server via {@code /v1/agent/services} (falling back to
     * {@code /v1/catalog/services} + {@code /v1/health/service/{svc}}).
     *
     * @param config discovery server configuration
     * @return list of raw discovered instances
     * @throws Exception on HTTP/parse error
     */
    private List<RawDiscoveredInstance> queryConsul(SpringDiscoveryServerConfig config) throws Exception {
        List<RawDiscoveredInstance> list = new ArrayList<>();
        HttpResponse<String> resp = httpClient.send(
                newDiscoveryRequestBuilder(config.baseUrl() + "/v1/agent/services", config).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() >= 200 && resp.statusCode() < 300) {
            JsonNode root = objectMapper.readTree(resp.body());
            if (root.isObject() && root.size() > 0) {
                root.fields().forEachRemaining(entry -> {
                    JsonNode svc = entry.getValue();
                    String id = textOrDefault(svc.path("ID"), entry.getKey());
                    String app = textOrDefault(svc.path("Service"), id);
                    String addr = textOrDefault(svc.path("Address"), "127.0.0.1");
                    int port = svc.path("Port").asInt(8080);
                    String mgmtPath = svc.path("Meta").path("management.context-path").asText("");
                    int mgmtPort = parsePositiveInt(svc.path("Meta").path("management.port").asText(""), port);
                    list.add(new RawDiscoveredInstance(id, app, addr, addr, mgmtPort, false, "UP", null, mgmtPath));
                });
                return list;
            }
        }

        // Fallback to Consul catalog services
        HttpResponse<String> catalogResp = httpClient.send(
                newDiscoveryRequestBuilder(config.baseUrl() + "/v1/catalog/services", config).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        if (catalogResp.statusCode() < 200 || catalogResp.statusCode() >= 300) {
            throw new IllegalStateException("Consul returned HTTP " + catalogResp.statusCode());
        }
        JsonNode catalog = objectMapper.readTree(catalogResp.body());
        if (catalog.isObject()) {
            catalog.fieldNames().forEachRemaining(svcName -> {
                if ("consul".equalsIgnoreCase(svcName)) {
                    return;
                }
                try {
                    String encoded = URLEncoder.encode(svcName, StandardCharsets.UTF_8);
                    HttpResponse<String> svcResp = httpClient.send(
                            newDiscoveryRequestBuilder(config.baseUrl() + "/v1/health/service/" + encoded, config).GET().build(),
                            HttpResponse.BodyHandlers.ofString());
                    if (svcResp.statusCode() >= 200 && svcResp.statusCode() < 300) {
                        JsonNode arr = objectMapper.readTree(svcResp.body());
                        for (JsonNode entry : asIterable(arr)) {
                            JsonNode svc = entry.path("Service");
                            JsonNode node = entry.path("Node");
                            String addr = firstNonBlank(svc.path("Address").asText(""), node.path("Address").asText(""));
                            int port = svc.path("Port").asInt(8080);
                            String id = textOrDefault(svc.path("ID"), svcName + ":" + addr + ":" + port);
                            list.add(new RawDiscoveredInstance(id, svcName, addr, addr, port, false, "UP", null, ""));
                        }
                    }
                } catch (Exception ex) {
                    logger.debug("[SpringDiscoveryService] Consul service lookup failed for {}: {}", svcName, ex.getMessage());
                }
            });
        }
        return list;
    }

    /**
     * Queries a Spring Boot Admin Server ({@code /instances}).
     *
     * @param config discovery server configuration
     * @return list of raw discovered instances
     * @throws Exception on HTTP/parse error
     */
    private List<RawDiscoveredInstance> querySpringBootAdmin(SpringDiscoveryServerConfig config) throws Exception {
        String url = config.baseUrl().endsWith("/instances")
                ? config.baseUrl()
                : config.baseUrl() + "/instances";
        HttpResponse<String> resp = httpClient.send(
                newDiscoveryRequestBuilder(url, config).header("Accept", "application/json").GET().build(),
                HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw new IllegalStateException("Spring Boot Admin returned HTTP " + resp.statusCode());
        }
        List<RawDiscoveredInstance> list = new ArrayList<>();
        JsonNode root = objectMapper.readTree(resp.body());
        for (JsonNode inst : asIterable(root)) {
            String id = textOrDefault(inst.path("id"), "");
            JsonNode reg = inst.path("registration");
            String name = textOrDefault(reg.path("name"), "spring-app");
            String mgmtUrl = reg.path("managementUrl").asText("");
            String svcUrl = reg.path("serviceUrl").asText(mgmtUrl);
            String status = textOrDefault(inst.path("statusInfo").path("status"), "UNKNOWN");
            URI parsed = safeUri(firstNonBlank(mgmtUrl, svcUrl));
            String host = parsed != null && parsed.getHost() != null ? parsed.getHost() : "localhost";
            int port = parsed != null && parsed.getPort() > 0 ? parsed.getPort()
                    : (parsed != null && "https".equalsIgnoreCase(parsed.getScheme()) ? 443 : 80);
            boolean secure = parsed != null && "https".equalsIgnoreCase(parsed.getScheme());
            list.add(new RawDiscoveredInstance(id, name, host, host, port, secure, status,
                    mgmtUrl.isBlank() ? null : mgmtUrl, ""));
        }
        return list;
    }

    /**
     * Queries a Spring Cloud Alibaba Nacos server for registered services and their instances.
     *
     * @param config discovery server configuration
     * @return list of raw discovered instances
     * @throws Exception on HTTP/parse error
     */
    private List<RawDiscoveredInstance> queryNacos(SpringDiscoveryServerConfig config) throws Exception {
        String nsParam = config.namespace().isBlank() ? "" : "&namespaceId=" + URLEncoder.encode(config.namespace(), StandardCharsets.UTF_8);
        String listUrl = config.baseUrl() + "/nacos/v1/ns/service/list?pageNo=1&pageSize=100" + nsParam;
        HttpResponse<String> resp = httpClient.send(
                newDiscoveryRequestBuilder(listUrl, config).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw new IllegalStateException("Nacos returned HTTP " + resp.statusCode());
        }
        List<RawDiscoveredInstance> list = new ArrayList<>();
        JsonNode doms = objectMapper.readTree(resp.body()).path("doms");
        for (JsonNode svcNode : asIterable(doms)) {
            String svcName = svcNode.asText("");
            if (svcName.isBlank()) continue;
            String instUrl = config.baseUrl() + "/nacos/v1/ns/instance/list?serviceName="
                    + URLEncoder.encode(svcName, StandardCharsets.UTF_8) + nsParam;
            HttpResponse<String> instResp = httpClient.send(
                    newDiscoveryRequestBuilder(instUrl, config).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            if (instResp.statusCode() >= 200 && instResp.statusCode() < 300) {
                JsonNode hosts = objectMapper.readTree(instResp.body()).path("hosts");
                for (JsonNode h : asIterable(hosts)) {
                    String ip = h.path("ip").asText("");
                    int port = h.path("port").asInt(8080);
                    boolean healthy = h.path("healthy").asBoolean(true);
                    String id = textOrDefault(h.path("instanceId"), svcName + ":" + ip + ":" + port);
                    list.add(new RawDiscoveredInstance(id, svcName, ip, ip, port, false,
                            healthy ? "UP" : "DOWN", null, ""));
                }
            }
        }
        return list;
    }

    /**
     * Queries a Kubernetes API Endpoints resource ({@code /api/v1/namespaces/{ns}/endpoints} or
     * cluster-wide {@code /api/v1/endpoints}) for Spring Cloud Kubernetes workloads.
     *
     * @param config discovery server configuration
     * @return list of raw discovered instances
     * @throws Exception on HTTP/parse error
     */
    private List<RawDiscoveredInstance> queryKubernetes(SpringDiscoveryServerConfig config) throws Exception {
        String path = config.namespace().isBlank()
                ? "/api/v1/endpoints"
                : "/api/v1/namespaces/" + URLEncoder.encode(config.namespace(), StandardCharsets.UTF_8) + "/endpoints";
        HttpResponse<String> resp = httpClient.send(
                newDiscoveryRequestBuilder(config.baseUrl() + path, config).header("Accept", "application/json").GET().build(),
                HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw new IllegalStateException("Kubernetes API returned HTTP " + resp.statusCode());
        }
        List<RawDiscoveredInstance> list = new ArrayList<>();
        JsonNode items = objectMapper.readTree(resp.body()).path("items");
        for (JsonNode item : asIterable(items)) {
            String svcName = textOrDefault(item.path("metadata").path("name"), "k8s-service");
            if ("kubernetes".equals(svcName)) continue;
            for (JsonNode subset : asIterable(item.path("subsets"))) {
                int port = 8080;
                for (JsonNode p : asIterable(subset.path("ports"))) {
                    port = p.path("port").asInt(8080);
                    break;
                }
                for (JsonNode addr : asIterable(subset.path("addresses"))) {
                    String ip = addr.path("ip").asText("");
                    String host = firstNonBlank(addr.path("hostname").asText(""), ip);
                    if (!ip.isBlank()) {
                        list.add(new RawDiscoveredInstance(
                                svcName + ":" + ip + ":" + port, svcName, host, ip, port, false, "UP", null, ""));
                    }
                }
            }
        }
        return list;
    }

    /**
     * Queries a generic / ZooKeeper REST bridge or custom JSON discovery endpoint.
     *
     * @param config discovery server configuration
     * @return list of raw discovered instances
     * @throws Exception on HTTP/parse error
     */
    private List<RawDiscoveredInstance> queryCustomJson(SpringDiscoveryServerConfig config) throws Exception {
        HttpResponse<String> resp = httpClient.send(
                newDiscoveryRequestBuilder(config.baseUrl(), config).header("Accept", "application/json").GET().build(),
                HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw new IllegalStateException("Discovery endpoint returned HTTP " + resp.statusCode());
        }
        JsonNode root = objectMapper.readTree(resp.body());
        JsonNode items = root.isArray() ? root
                : root.has("instances") ? root.path("instances")
                : root.has("services") ? root.path("services")
                : root;
        List<RawDiscoveredInstance> list = new ArrayList<>();
        for (JsonNode n : asIterable(items)) {
            String app = firstNonBlank(n.path("serviceId").asText(""), n.path("appName").asText(""),
                    n.path("name").asText(""), "spring-service");
            String host = firstNonBlank(n.path("host").asText(""), n.path("hostName").asText(""),
                    n.path("ip").asText(""), "localhost");
            String ip = firstNonBlank(n.path("ip").asText(""), n.path("ipAddr").asText(""), host);
            int port = n.path("port").asInt(8080);
            String actuatorUrl = n.path("actuatorUrl").asText("");
            String status = textOrDefault(n.path("status"), "UP");
            String id = firstNonBlank(n.path("instanceId").asText(""), n.path("id").asText(""),
                    app + ":" + ip + ":" + port);
            list.add(new RawDiscoveredInstance(id, app, host, ip, port, n.path("secure").asBoolean(false),
                    status, actuatorUrl.isBlank() ? null : actuatorUrl, ""));
        }
        return list;
    }

    // -------------------------------------------------------------------------
    // Probing & Telemetry Helpers
    // -------------------------------------------------------------------------

    /**
     * Evaluates a raw discovered instance for Green / Yellow / Red connectivity status.
     *
     * @param config parent discovery server configuration
     * @param raw    raw discovered instance metadata
     * @return enriched {@link DiscoveredSpringServer}
     */
    private DiscoveredSpringServer probeInstance(SpringDiscoveryServerConfig config, RawDiscoveredInstance raw) {
        String actuatorUrl = resolveActuatorUrl(config, raw);
        int effectivePort = config.actuatorPortOverride() > 0 ? config.actuatorPortOverride() : raw.port;
        String targetHost = !raw.ipAddress.isBlank() ? raw.ipAddress : raw.host;
        Instant now = Instant.now();

        HttpProbeResult healthRes = sendActuatorGet(actuatorUrl + "/health", config);
        if (!healthRes.isSuccess() && healthRes.statusCode == 404) {
            healthRes = sendActuatorGet(actuatorUrl, config);
        }

        ConnectivityStatus connStatus;
        String detail;
        if (healthRes.isSuccess()) {
            connStatus = ConnectivityStatus.GREEN;
            String reported = "UP";
            if (healthRes.body != null && !healthRes.body.isBlank()) {
                try {
                    reported = textOrDefault(objectMapper.readTree(healthRes.body).path("status"), "UP");
                } catch (Exception ignored) {
                    // Non-JSON 200 OK still qualifies as Green
                }
            }
            detail = "Actuator " + reported + " (HTTP " + healthRes.statusCode + ")";
        } else if (hostReachabilityProbe.test(targetHost, effectivePort)) {
            connStatus = ConnectivityStatus.YELLOW;
            detail = "IP reachable, Actuator failed: " + formatActuatorFailure(healthRes);
        } else {
            connStatus = ConnectivityStatus.RED;
            detail = "Host unavailable (" + targetHost + ":" + effectivePort + ")";
        }

        String stableId = config.id() + ":" + raw.appName + ":" + targetHost + ":" + effectivePort;
        return new DiscoveredSpringServer(
                stableId,
                config.id(),
                config.name(),
                raw.appName,
                raw.host,
                raw.ipAddress,
                effectivePort,
                actuatorUrl,
                raw.registryStatus,
                connStatus,
                detail,
                now
        );
    }

    /**
     * Resolves the effective Actuator base URL for a discovered instance using explicit overrides
     * from {@link SpringDiscoveryServerConfig} when provided.
     *
     * @param config parent discovery server config
     * @param raw    raw discovered instance
     * @return Actuator base URL without trailing slash
     */
    private static String resolveActuatorUrl(SpringDiscoveryServerConfig config, RawDiscoveredInstance raw) {
        if (raw.explicitActuatorUrl != null && !raw.explicitActuatorUrl.isBlank()
                && config.actuatorPortOverride() <= 0 && !config.actuatorUseHttps()) {
            String u = raw.explicitActuatorUrl.trim();
            while (u.endsWith("/")) {
                u = u.substring(0, u.length() - 1);
            }
            return u;
        }
        String scheme = (config.actuatorUseHttps() || raw.secure) ? "https" : "http";
        String host = !raw.ipAddress.isBlank() ? raw.ipAddress : raw.host;
        int port = config.actuatorPortOverride() > 0 ? config.actuatorPortOverride() : raw.port;
        String path = !raw.managementContextPath.isBlank() ? raw.managementContextPath : config.actuatorBasePath();
        if (!path.startsWith("/")) {
            path = "/" + path;
        }
        while (path.length() > 1 && path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        return scheme + "://" + host + ":" + port + path;
    }

    /**
     * Returns the cached list of exposed Spring Boot Actuator endpoint IDs for the given server
     * instance ID (empty if not yet queried).
     *
     * @param instanceId server instance identifier
     * @return immutable list of exposed endpoint IDs
     */
    public List<String> getCachedExposedActuatorEndpoints(String instanceId) {
        if (instanceId == null || instanceId.isBlank()) {
            return List.of();
        }
        return cachedEndpointsByInstance.getOrDefault(instanceId, List.of());
    }

    /**
     * Queries the server's root {@code /actuator} HAL discovery document to discover which Actuator
     * endpoints are exposed, caches them, and returns the sorted list of base endpoint names.
     *
     * @param server target Spring Boot server
     * @return immutable list of exposed Actuator endpoint IDs (e.g., {@code health, info, loggers, threaddump})
     */
    public List<String> fetchExposedActuatorEndpoints(DiscoveredSpringServer server) {
        if (server == null || server.actuatorUrl() == null || server.actuatorUrl().isBlank()) {
            return List.of();
        }
        ActuatorAuth auth = resolveActuatorAuth(server);
        List<String> endpoints = parseActuatorRootEndpoints(sendActuatorGet(server.actuatorUrl(), auth));
        cachedEndpointsByInstance.put(server.instanceId(), endpoints);
        return endpoints;
    }

    /**
     * Invokes an exposed Spring Boot Actuator endpoint via authenticated HTTP GET or POST and
     * pretty-prints JSON payloads for inspection in the UI.
     *
     * @param server   target Spring Boot server
     * @param endpoint Actuator endpoint path relative to {@code actuatorUrl} (e.g., {@code "loggers"}, {@code "shutdown"})
     * @param isPost   {@code true} to send HTTP POST (for mutating endpoints like {@code shutdown} or {@code refresh})
     * @return {@link ActuatorEndpointResponse}
     */
    public ActuatorEndpointResponse invokeActuatorEndpoint(DiscoveredSpringServer server,
                                                           String endpoint,
                                                           boolean isPost) {
        if (server == null || endpoint == null || endpoint.isBlank()) {
            return new ActuatorEndpointResponse(-1, "", "Invalid server or endpoint");
        }
        String cleanEndpoint = endpoint.trim();
        while (cleanEndpoint.startsWith("/")) {
            cleanEndpoint = cleanEndpoint.substring(1);
        }
        String url = server.actuatorUrl() + "/" + cleanEndpoint;
        ActuatorAuth auth = resolveActuatorAuth(server);
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(REQUEST_TIMEOUT)
                    .header("Accept", "application/json, text/plain;q=0.9");
            if (auth != null) {
                applyAuth(builder, auth.authType, auth.username, auth.passwordOrToken, auth.headerName);
            }
            if (isPost) {
                builder.header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{}"));
            } else {
                builder.GET();
            }
            HttpResponse<String> resp = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            String body = resp.body() != null ? resp.body() : "";
            // Pretty-print JSON payloads so they are immediately readable in the viewer dialog
            String trimmed = body.trim();
            if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                try {
                    Object parsed = objectMapper.readValue(trimmed, Object.class);
                    body = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(parsed);
                } catch (Exception ignored) {
                    // Leave raw body if not valid JSON
                }
            }
            String err = (resp.statusCode() >= 200 && resp.statusCode() < 300)
                    ? null
                    : "HTTP " + resp.statusCode();
            return new ActuatorEndpointResponse(resp.statusCode(), body, err);
        } catch (Exception ex) {
            return new ActuatorEndpointResponse(-1, "", ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName());
        }
    }

    /**
     * Extracts base Actuator endpoint names from a root {@code /actuator} HAL {@code _links} response,
     * skipping parameterized template links (such as {@code metrics-requiredMetricName}).
     *
     * @param rootRes HTTP probe result for root {@code /actuator}
     * @return immutable list of unique base Actuator endpoint names
     */
    private List<String> parseActuatorRootEndpoints(HttpProbeResult rootRes) {
        if (rootRes == null || !rootRes.isSuccess() || rootRes.body == null || rootRes.body.isBlank()) {
            return List.of();
        }
        List<String> endpoints = new ArrayList<>();
        try {
            JsonNode links = objectMapper.readTree(rootRes.body).path("_links");
            if (links.isObject()) {
                links.fields().forEachRemaining(entry -> {
                    String name = entry.getKey();
                    JsonNode linkObj = entry.getValue();
                    boolean templated = linkObj.path("templated").asBoolean(false);
                    if (!"self".equals(name) && !templated && !name.contains("-")) {
                        endpoints.add(name);
                    }
                });
            }
        } catch (Exception ignored) {
            // Non-HAL actuator root
        }
        return List.copyOf(endpoints);
    }

    /**
     * Resolves Actuator authentication credentials from either the parent Discovery Server or
     * a directly configured {@link DirectSpringServerConfig}.
     *
     * @param server target discovered or direct server
     * @return resolved {@link ActuatorAuth}, or {@code null} when unauthenticated
     */
    private ActuatorAuth resolveActuatorAuth(DiscoveredSpringServer server) {
        String parentId = server.discoveryServerId();
        if (parentId != null && parentId.startsWith(DIRECT_SERVER_PREFIX)) {
            String directId = parentId.substring(DIRECT_SERVER_PREFIX.length());
            return directStore.findById(directId)
                    .map(c -> new ActuatorAuth(c.actuatorAuthType(), c.actuatorUsername(),
                            c.actuatorPasswordOrToken(), c.actuatorHeaderName()))
                    .orElse(null);
        }
        return store.findById(parentId)
                .map(c -> new ActuatorAuth(c.actuatorAuthType(), c.actuatorUsername(),
                        c.actuatorPasswordOrToken(), c.actuatorHeaderName()))
                .orElse(null);
    }

    /**
     * Sends an HTTP GET request to an Actuator endpoint with the configured Actuator authentication headers.
     *
     * @param url    full Actuator URL
     * @param config optional parent discovery config supplying Actuator credentials
     * @return {@link HttpProbeResult}
     */
    private HttpProbeResult sendActuatorGet(String url, SpringDiscoveryServerConfig config) {
        ActuatorAuth auth = config != null
                ? new ActuatorAuth(config.actuatorAuthType(), config.actuatorUsername(),
                config.actuatorPasswordOrToken(), config.actuatorHeaderName())
                : null;
        return sendActuatorGet(url, auth);
    }

    /**
     * Sends an HTTP GET request to an Actuator endpoint with explicit {@link ActuatorAuth} credentials.
     *
     * @param url  full Actuator URL
     * @param auth optional Actuator auth credentials
     * @return {@link HttpProbeResult}
     */
    private HttpProbeResult sendActuatorGet(String url, ActuatorAuth auth) {
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(REQUEST_TIMEOUT)
                    .header("Accept", "application/json");
            if (auth != null) {
                applyAuth(builder, auth.authType, auth.username, auth.passwordOrToken, auth.headerName);
            }
            HttpResponse<String> resp = httpClient.send(builder.GET().build(), HttpResponse.BodyHandlers.ofString());
            return new HttpProbeResult(resp.statusCode(), resp.body(), null);
        } catch (Exception ex) {
            return new HttpProbeResult(-1, null, ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName());
        }
    }

    /**
     * Fetches a single scalar measurement value from {@code /actuator/metrics/<metricName>}.
     *
     * @param actuatorBase base Actuator URL
     * @param metricName   Micrometer metric name
     * @param auth         optional Actuator auth credentials
     * @return metric value or {@code -1.0} if unavailable
     */
    private double fetchSingleMetricValue(String actuatorBase, String metricName, ActuatorAuth auth) {
        HttpProbeResult res = sendActuatorGet(actuatorBase + "/metrics/" + metricName, auth);
        if (!res.isSuccess() || res.body == null || res.body.isBlank()) {
            return -1.0;
        }
        try {
            JsonNode measurements = objectMapper.readTree(res.body).path("measurements");
            for (JsonNode m : asIterable(measurements)) {
                if (m.has("value")) {
                    return m.path("value").asDouble(-1.0);
                }
            }
        } catch (Exception ignored) {
            // Metric unavailable or unexpected shape
        }
        return -1.0;
    }

    /**
     * Fetches {@code http.server.requests} count, mean latency (ms), and max latency (ms).
     *
     * @param actuatorBase base Actuator URL
     * @param auth         optional Actuator auth credentials
     * @return {@link HttpMetricStats}
     */
    private HttpMetricStats fetchHttpMetrics(String actuatorBase, ActuatorAuth auth) {
        HttpProbeResult res = sendActuatorGet(actuatorBase + "/metrics/http.server.requests", auth);
        if (!res.isSuccess() || res.body == null || res.body.isBlank()) {
            return new HttpMetricStats(-1L, -1.0, -1.0);
        }
        try {
            long count = -1L;
            double totalTimeSecs = -1.0;
            double maxSecs = -1.0;
            JsonNode measurements = objectMapper.readTree(res.body).path("measurements");
            for (JsonNode m : asIterable(measurements)) {
                String stat = m.path("statistic").asText("").toUpperCase(Locale.ROOT);
                double val = m.path("value").asDouble(-1.0);
                switch (stat) {
                    case "COUNT" -> count = (long) val;
                    case "TOTAL_TIME" -> totalTimeSecs = val;
                    case "MAX" -> maxSecs = val;
                    default -> { /* ignore other statistics */ }
                }
            }
            double meanMs = (count > 0 && totalTimeSecs >= 0) ? (totalTimeSecs / count) * 1000.0 : -1.0;
            double maxMs = maxSecs >= 0 ? maxSecs * 1000.0 : -1.0;
            return new HttpMetricStats(count, meanMs, maxMs);
        } catch (Exception ignored) {
            return new HttpMetricStats(-1L, -1.0, -1.0);
        }
    }

    /**
     * Builds an {@link HttpRequest.Builder} with discovery server authentication headers applied.
     *
     * @param url    target discovery URL
     * @param config discovery server config
     * @return configured builder
     */
    private HttpRequest.Builder newDiscoveryRequestBuilder(String url, SpringDiscoveryServerConfig config) {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(REQUEST_TIMEOUT);
        applyAuth(builder, config.discoveryAuthType(), config.discoveryUsername(),
                config.discoveryPasswordOrToken(), config.discoveryHeaderName());
        return builder;
    }

    /**
     * Applies Basic, Bearer, or custom API Key header authentication to an {@link HttpRequest.Builder}.
     *
     * @param builder         request builder
     * @param authType        selected auth scheme
     * @param username        username (for Basic)
     * @param passwordOrToken password, bearer token, or API key value
     * @param headerName      custom header name (for API Key header)
     */
    static void applyAuth(HttpRequest.Builder builder,
                          AuthType authType,
                          String username,
                          String passwordOrToken,
                          String headerName) {
        if (authType == null || authType == AuthType.NONE) {
            return;
        }
        switch (authType) {
            case BASIC -> {
                String raw = (username != null ? username : "") + ":" + (passwordOrToken != null ? passwordOrToken : "");
                String encoded = Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
                builder.header("Authorization", "Basic " + encoded);
            }
            case BEARER -> {
                if (passwordOrToken != null && !passwordOrToken.isBlank()) {
                    builder.header("Authorization", "Bearer " + passwordOrToken.trim());
                }
            }
            case API_KEY_HEADER -> {
                String hdr = (headerName != null && !headerName.isBlank()) ? headerName.trim() : "X-API-Key";
                if (passwordOrToken != null && !passwordOrToken.isBlank()) {
                    builder.header(hdr, passwordOrToken.trim());
                }
            }
            case NONE -> { /* no-op */ }
        }
    }

    /**
     * Updates a cached {@link DiscoveredSpringServer}'s connectivity status in-place after an
     * Actuator snapshot refresh.
     *
     * @param server    original server reference
     * @param newStatus updated connectivity status
     * @param newDetail updated diagnostic detail
     * @param checkedAt probe timestamp
     */
    private void updateCachedServerStatus(DiscoveredSpringServer server,
                                          ConnectivityStatus newStatus,
                                          String newDetail,
                                          Instant checkedAt) {
        if (server.discoveryServerId() != null && server.discoveryServerId().startsWith(DIRECT_SERVER_PREFIX)) {
            String directId = server.discoveryServerId().substring(DIRECT_SERVER_PREFIX.length());
            probedDirectServers.put(directId, new DiscoveredSpringServer(
                    server.instanceId(), server.discoveryServerId(), server.discoveryServerName(),
                    server.appName(), server.host(), server.ipAddress(), server.port(),
                    server.actuatorUrl(), newStatus == ConnectivityStatus.GREEN ? "UP" : "UNKNOWN",
                    newStatus, newDetail, checkedAt));
            return;
        }
        List<DiscoveredSpringServer> existing = discoveredByRegistry.get(server.discoveryServerId());
        if (existing == null || existing.isEmpty()) {
            return;
        }
        List<DiscoveredSpringServer> updated = new ArrayList<>(existing.size());
        for (DiscoveredSpringServer item : existing) {
            if (item.instanceId().equals(server.instanceId())) {
                updated.add(new DiscoveredSpringServer(
                        item.instanceId(), item.discoveryServerId(), item.discoveryServerName(),
                        item.appName(), item.host(), item.ipAddress(), item.port(),
                        item.actuatorUrl(), item.registryStatus(), newStatus, newDetail, checkedAt));
            } else {
                updated.add(item);
            }
        }
        discoveredByRegistry.put(server.discoveryServerId(), List.copyOf(updated));
    }

    /**
     * Default host reachability probe: attempts a fast TCP connect to {@code host:port} first,
     * falling back to {@link InetAddress#isReachable(int)} so hosts that respond to ICMP/TCP but
     * refuse Actuator HTTP are classified as Yellow rather than Red.
     *
     * @param host IP address or hostname
     * @param port service port
     * @return {@code true} if the host is reachable on the network
     */
    private static boolean defaultIsHostReachable(String host, int port) {
        if (host == null || host.isBlank()) {
            return false;
        }
        if (port > 0 && port <= 65535) {
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(host, port), REACHABILITY_TIMEOUT_MS);
                return true;
            } catch (Exception ignored) {
                // Fall back to ICMP/OS reachability check
            }
        }
        try {
            return InetAddress.getByName(host).isReachable(REACHABILITY_TIMEOUT_MS);
        } catch (Exception ignored) {
            return false;
        }
    }

    /**
     * Formats an Actuator probe failure into a concise human-readable diagnostic string.
     *
     * @param probe failed probe result
     * @return formatted diagnostic message
     */
    private static String formatActuatorFailure(HttpProbeResult probe) {
        if (probe.statusCode > 0) {
            return switch (probe.statusCode) {
                case 401 -> "HTTP 401 Unauthorized (check Actuator credentials)";
                case 403 -> "HTTP 403 Forbidden (check Actuator permissions)";
                case 404 -> "HTTP 404 Not Found (check Actuator base path)";
                default -> "HTTP " + probe.statusCode;
            };
        }
        return probe.error != null ? probe.error : "Connection failed";
    }

    /**
     * Extracts the active port from a Eureka JSON instance object, honoring {@code securePort} when enabled.
     *
     * @param inst Eureka JSON instance node
     * @return port number (defaults to 8080)
     */
    private static int extractEurekaPort(JsonNode inst) {
        if (inst.path("securePort").path("@enabled").asBoolean(false)) {
            int sp = inst.path("securePort").path("$").asInt(-1);
            if (sp > 0) return sp;
        }
        JsonNode portNode = inst.path("port");
        if (portNode.isObject()) {
            return portNode.path("$").asInt(8080);
        }
        return portNode.asInt(8080);
    }

    /**
     * Normalizes a Jackson node that may be an array, a single object, or missing into an iterable.
     *
     * @param node Jackson node
     * @return list of child nodes
     */
    private static List<JsonNode> asIterable(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return Collections.emptyList();
        }
        if (node.isArray()) {
            List<JsonNode> items = new ArrayList<>();
            node.forEach(items::add);
            return items;
        }
        return List.of(node);
    }

    /**
     * Returns trimmed text of a JSON node or a fallback if missing/blank.
     *
     * @param node     JSON node
     * @param fallback default value
     * @return resolved text
     */
    private static String textOrDefault(JsonNode node, String fallback) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return fallback;
        }
        String text = node.asText("").trim();
        return text.isBlank() ? fallback : text;
    }

    /**
     * Returns the first non-blank string among candidates, or empty string if all are blank.
     *
     * @param candidates candidate strings
     * @return first non-blank string or {@code ""}
     */
    private static String firstNonBlank(String... candidates) {
        for (String c : candidates) {
            if (c != null && !c.isBlank()) {
                return c.trim();
            }
        }
        return "";
    }

    /**
     * Extracts text content of the first direct/descendant XML element matching {@code tagName}.
     *
     * @param parent   parent XML element
     * @param tagName  child tag name
     * @param fallback fallback text if absent
     * @return extracted text or fallback
     */
    private static String childText(Element parent, String tagName, String fallback) {
        NodeList nl = parent.getElementsByTagName(tagName);
        if (nl.getLength() > 0 && nl.item(0).getTextContent() != null) {
            String t = nl.item(0).getTextContent().trim();
            if (!t.isBlank()) {
                return t;
            }
        }
        return fallback;
    }

    /**
     * Parses a positive integer or returns {@code fallback}.
     *
     * @param text     numeric string
     * @param fallback default value
     * @return parsed positive integer or fallback
     */
    private static int parsePositiveInt(String text, int fallback) {
        if (text == null || text.isBlank()) {
            return fallback;
        }
        try {
            int val = Integer.parseInt(text.trim());
            return val > 0 ? val : fallback;
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    /**
     * Safely parses a URI string without throwing on malformed input.
     *
     * @param raw URI string
     * @return parsed {@link URI} or {@code null}
     */
    private static URI safeUri(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return URI.create(raw.trim());
        } catch (Exception ignored) {
            return null;
        }
    }

    /**
     * Internal representation of an instance parsed from a discovery server before Actuator probing.
     */
    private record RawDiscoveredInstance(
            String instanceId,
            String appName,
            String host,
            String ipAddress,
            int port,
            boolean secure,
            String registryStatus,
            String explicitActuatorUrl,
            String managementContextPath
    ) {}

    /**
     * Internal result holder for an HTTP GET probe against an Actuator endpoint.
     */
    private record HttpProbeResult(int statusCode, String body, String error) {
        /**
         * Returns {@code true} when HTTP status is in the 2xx range.
         *
         * @return {@code true} if 2xx
         */
        boolean isSuccess() {
            return statusCode >= 200 && statusCode < 300;
        }
    }

    /**
     * Internal aggregate holder for {@code http.server.requests} metric statistics.
     */
    private record HttpMetricStats(long count, double meanMs, double maxMs) {}

    /**
     * Internal credential holder for authenticated Spring Boot Actuator requests.
     */
    private record ActuatorAuth(AuthType authType, String username, String passwordOrToken, String headerName) {}
}
