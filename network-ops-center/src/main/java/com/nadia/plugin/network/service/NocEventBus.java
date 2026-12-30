package com.nadia.plugin.network.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.plugin.network.model.SpringDiscoveryServerConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Centralized event bus for the Network Operations Center ({@code network-ops-center}) plugin.
 *
 * <p>Publishes structured NOC lifecycle, user-action, Docker Compose deployment, and unified
 * {@link #EVENT_SYSTEM_DATA_REVIEW} telemetry-change events (carrying a full JSON snapshot of all
 * monitored systems) both to in-plugin listeners and to Nadia's host autonomous staff event bus
 * via {@link NadiaPluginContext#publishEvent}.</p>
 *
 * <p><b>Threading Model:</b> Thread-safe; backed by {@link CopyOnWriteArrayList} and safe to invoke
 * from JavaFX UI threads or virtual background threads.</p>
 */
public class NocEventBus {

    /** SLF4J logger for NOC event dispatch diagnostics. */
    private static final Logger logger = LoggerFactory.getLogger(NocEventBus.class);

    /** Event source identifier published onto Nadia's host event bus. */
    public static final String EVENT_SOURCE = "noc";

    /** Event type emitted when a new Spring Discovery Server is added to Monitored Systems. */
    public static final String EVENT_DISCOVERY_SERVER_ADDED = "discovery_server_added";
    /** Event type emitted when a new standalone Direct Spring Server is added to Monitored Systems. */
    public static final String EVENT_DIRECT_SERVER_ADDED = "direct_server_added";
    /** Event type emitted when a new Spring instance or Docker container appears in Monitored Systems. */
    public static final String EVENT_MONITORED_SYSTEM_ADDED = "monitored_system_added";
    /** Event type emitted when the operator clicks/invokes an action on a monitored system. */
    public static final String EVENT_SYSTEM_ACTION = "system_action_triggered";
    /** Event type emitted when a Docker Compose file deployment is started from the Docker Deployment panel. */
    public static final String EVENT_COMPOSE_STARTED = "docker_compose_started";
    /** Event type emitted when a Docker Compose file deployment completes (success or failure). */
    public static final String EVENT_COMPOSE_COMPLETED = "docker_compose_completed";
    /** Event type emitted when a Docker Compose stack is stopped via {@code docker compose down}. */
    public static final String EVENT_COMPOSE_STOPPED = "docker_compose_stopped";
    /**
     * Unified event type emitted whenever monitored system data changes (either Spring Boot Actuator
     * or Docker container telemetry). Its {@code details} payload is a JSON string containing all
     * currently known data across every monitored system.
     */
    public static final String EVENT_SYSTEM_DATA_REVIEW = "system_data_review";
    /**
     * Event type emitted when the NOC WAN/DNS health monitor detects a transition from healthy
     * to unreachable WAN ({@code 1.1.1.1}) or DNS connectivity.
     */
    public static final String EVENT_WAN_OUTAGE_DETECTED = "wan_outage_detected";

    /**
     * Immutable NOC event record.
     *
     * @param source    originating source ({@code "noc"})
     * @param eventType structured event type constant
     * @param target    target system, container, discovery server, or compose file name
     * @param details   human-readable summary or JSON payload
     * @param timestamp UTC instant when the event was published
     */
    public record NocEvent(
            String source,
            String eventType,
            String target,
            String details,
            Instant timestamp
    ) {}

    /** Optional host plugin context for forwarding events to Nadia's {@code StaffEventService}. */
    private final NadiaPluginContext pluginContext;

    /** ISO-8601 JSON serializer used to build {@link #EVENT_SYSTEM_DATA_REVIEW} payloads. */
    private final ObjectMapper objectMapper = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    /** Registered in-process event listeners. */
    private final List<Consumer<NocEvent>> listeners = new CopyOnWriteArrayList<>();

    /** Bounded recent event history for diagnostics and tests. */
    private final List<NocEvent> recentEvents = new CopyOnWriteArrayList<>();

    /** Maximum number of recent events retained in memory. */
    private static final int MAX_RECENT_EVENTS = 100;

    /** Optional reference to {@link SpringDiscoveryService} for full-fleet JSON snapshots. */
    private volatile SpringDiscoveryService springDiscoveryService;

    /** Optional reference to {@link DockerMonitorService} for full-fleet JSON snapshots. */
    private volatile DockerMonitorService dockerMonitorService;

    /**
     * Constructs a {@code NocEventBus}.
     *
     * @param pluginContext optional host {@link NadiaPluginContext}
     */
    public NocEventBus(NadiaPluginContext pluginContext) {
        this.pluginContext = pluginContext;
    }

    /**
     * Binds the Spring Discovery and Docker Monitor services so {@link #publishSystemDataReview}
     * can serialize all currently known data across every monitored system into one JSON payload.
     *
     * @param springDiscoveryService Spring discovery &amp; Actuator service (nullable)
     * @param dockerMonitorService   Docker CLI monitor service (nullable)
     */
    public void bindMonitoredSystemsSources(SpringDiscoveryService springDiscoveryService,
                                            DockerMonitorService dockerMonitorService) {
        this.springDiscoveryService = springDiscoveryService;
        this.dockerMonitorService = dockerMonitorService;
    }

    /**
     * Registers an in-process listener invoked synchronously whenever a {@link NocEvent} is published.
     *
     * @param listener event consumer
     */
    public void addListener(Consumer<NocEvent> listener) {
        if (listener != null) {
            listeners.add(listener);
        }
    }

    /**
     * Unregisters a previously registered listener.
     *
     * @param listener event consumer to remove
     */
    public void removeListener(Consumer<NocEvent> listener) {
        if (listener != null) {
            listeners.remove(listener);
        }
    }

    /**
     * Returns an immutable snapshot of recent NOC events (newest last).
     *
     * @return list of recent {@link NocEvent}s
     */
    public List<NocEvent> getRecentEvents() {
        return List.copyOf(recentEvents);
    }

    /**
     * Builds a unified JSON string containing all currently known data across every monitored
     * system (sanitized Spring Discovery configs, discovered/direct Spring servers, Actuator
     * telemetry snapshots, Docker containers, and Docker container stats) and publishes a single
     * {@link #EVENT_SYSTEM_DATA_REVIEW} event.
     *
     * @param changedTarget name/identifier of the system whose data changed
     * @param changeSummary concise summary of what changed
     */
    public void publishSystemDataReview(String changedTarget, String changeSummary) {
        String jsonPayload = buildAllMonitoredSystemsJson(changedTarget, changeSummary);
        publish(EVENT_SYSTEM_DATA_REVIEW, changedTarget, jsonPayload);
    }

    /**
     * Serializes all currently available data across all monitored systems into a single JSON string
     * (with credentials redacted).
     *
     * @param changedTarget system that triggered the review
     * @param changeSummary concise change delta description
     * @return JSON string representing the full monitored-systems snapshot
     */
    public String buildAllMonitoredSystemsJson(String changedTarget, String changeSummary) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("timestamp", Instant.now().toString());
        payload.put("changedSystem", changedTarget != null ? changedTarget : "");
        payload.put("changeSummary", changeSummary != null ? changeSummary : "");

        SpringDiscoveryService springSvc = this.springDiscoveryService;
        if (springSvc != null) {
            // Redact credentials from Discovery Server configs before serializing
            List<Map<String, Object>> sanitizedDisc = new ArrayList<>();
            for (SpringDiscoveryServerConfig cfg : springSvc.listDiscoveryServers()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", cfg.id());
                m.put("name", cfg.name());
                m.put("discoveryType", cfg.discoveryType().name());
                m.put("baseUrl", cfg.baseUrl());
                m.put("namespace", cfg.namespace());
                m.put("actuatorBasePath", cfg.actuatorBasePath());
                sanitizedDisc.add(m);
            }
            payload.put("springDiscoveryServers", sanitizedDisc);
            payload.put("springServers", springSvc.getAllCachedServers());
            payload.put("actuatorSnapshots", springSvc.getAllCachedActuatorSnapshots());
        } else {
            payload.put("springDiscoveryServers", List.of());
            payload.put("springServers", List.of());
            payload.put("actuatorSnapshots", Map.of());
        }

        DockerMonitorService dockerSvc = this.dockerMonitorService;
        if (dockerSvc != null) {
            payload.put("dockerContainers", dockerSvc.getCachedContainers());
            payload.put("dockerContainerStats", dockerSvc.getAllCachedContainerStats());
        } else {
            payload.put("dockerContainers", List.of());
            payload.put("dockerContainerStats", Map.of());
        }

        try {
            return objectMapper.writeValueAsString(payload);
        } catch (Exception ex) {
            logger.warn("[NocEventBus] Failed to serialize monitored systems JSON: {}", ex.getMessage());
            return "{\"changedSystem\":\"" + (changedTarget != null ? changedTarget : "")
                    + "\",\"changeSummary\":\"" + (changeSummary != null ? changeSummary : "") + "\"}";
        }
    }

    /**
     * Publishes a NOC event to all in-plugin listeners and forwards it to Nadia's host event bus
     * when a {@link NadiaPluginContext} is attached.
     *
     * @param eventType structured event type constant
     * @param target    target entity identifier (server, container, compose file, etc.)
     * @param details   concise event details or JSON payload
     */
    public void publish(String eventType, String target, String details) {
        String safeType = eventType != null ? eventType : "unknown";
        String safeTarget = target != null ? target : "";
        String safeDetails = details != null ? details : "";
        NocEvent event = new NocEvent(EVENT_SOURCE, safeType, safeTarget, safeDetails, Instant.now());

        recentEvents.add(event);
        while (recentEvents.size() > MAX_RECENT_EVENTS) {
            recentEvents.remove(0);
        }

        logger.debug("[NocEventBus] {} | {} | ({} chars)", safeType, safeTarget, safeDetails.length());

        if (pluginContext != null) {
            try {
                pluginContext.publishEvent(EVENT_SOURCE, safeType, safeTarget, safeDetails);
            } catch (Exception ex) {
                logger.warn("[NocEventBus] Failed to forward event '{}' to host context: {}", safeType, ex.getMessage());
            }
        }

        for (Consumer<NocEvent> listener : listeners) {
            try {
                listener.accept(event);
            } catch (Exception ex) {
                logger.debug("[NocEventBus] Event listener threw exception: {}", ex.getMessage());
            }
        }
    }
}
