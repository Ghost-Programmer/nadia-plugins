package com.nadia.plugin.network.service;

import com.nadia.app.plugin.api.NadiaPluginContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Centralized event bus for the Network Operations Center ({@code network-ops-center}) plugin.
 *
 * <p>Publishes structured NOC lifecycle, user-action, Docker Compose deployment, and Actuator/Docker
 * telemetry-change events both to in-plugin listeners (such as {@link com.nadia.plugin.network.ui.NetworkOpsWindowView})
 * and to Nadia's host autonomous staff event bus via {@link NadiaPluginContext#publishEvent}.</p>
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
    /** Event type emitted when a Spring Boot server's Actuator telemetry or connectivity state changes. */
    public static final String EVENT_ACTUATOR_DATA_CHANGED = "actuator_data_changed";
    /** Event type emitted when a Docker container's state, health, image, or resource metrics change. */
    public static final String EVENT_DOCKER_DATA_CHANGED = "docker_data_changed";

    /**
     * Immutable NOC event record.
     *
     * @param source    originating source ({@code "noc"})
     * @param eventType structured event type constant
     * @param target    target system, container, discovery server, or compose file name
     * @param details   human-readable summary of the event or detected delta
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

    /** Registered in-process event listeners. */
    private final List<Consumer<NocEvent>> listeners = new CopyOnWriteArrayList<>();

    /** Bounded recent event history for diagnostics and tests. */
    private final List<NocEvent> recentEvents = new CopyOnWriteArrayList<>();

    /** Maximum number of recent events retained in memory. */
    private static final int MAX_RECENT_EVENTS = 100;

    /**
     * Constructs a {@code NocEventBus}.
     *
     * @param pluginContext optional host {@link NadiaPluginContext}
     */
    public NocEventBus(NadiaPluginContext pluginContext) {
        this.pluginContext = pluginContext;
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
     * Publishes a NOC event to all in-plugin listeners and forwards it to Nadia's host event bus
     * when a {@link NadiaPluginContext} is attached.
     *
     * @param eventType structured event type constant
     * @param target    target entity identifier (server, container, compose file, etc.)
     * @param details   concise event details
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

        logger.debug("[NocEventBus] {} | {} | {}", safeType, safeTarget, safeDetails);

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
