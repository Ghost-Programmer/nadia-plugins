package com.nadia.plugin.network;

import com.nadia.app.plugin.api.NadiaPlugin;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginStaffEventDescriptor;
import com.nadia.app.plugin.api.PluginStaffEventTriggerDescriptor;
import com.nadia.plugin.network.service.NocEventBus;
import org.pf4j.PluginWrapper;

import java.util.List;

/**
 * PF4J {@link NadiaPlugin} entry point for the Network Operations Center plugin ({@code network-ops-center}).
 *
 * <p>On startup, initializes {@link NetworkOpsRuntime} and registers all NOC Staff Event types and
 * default trigger configurations into Nadia's {@code StaffEventService}.</p>
 */
public class NetworkOpsPlugin extends NadiaPlugin {

    /** Unique PF4J plugin identifier. */
    public static final String PLUGIN_ID = "network-ops-center";

    /**
     * Constructs the {@code NetworkOpsPlugin}.
     *
     * @param wrapper PF4J plugin wrapper
     */
    public NetworkOpsPlugin(PluginWrapper wrapper) {
        super(wrapper);
    }

    @Override
    protected void onStart(NadiaPluginContext context) {
        NetworkOpsRuntime.getOrCreate(context);
        registerNocStaffEventsAndTriggers(context);
        logger.info("[NetworkOpsPlugin] Started Network Operations Center plugin (id='{}').", PLUGIN_ID);
    }

    @Override
    protected void onStop(NadiaPluginContext context) {
        NetworkOpsRuntime.shutdownCurrent();
        logger.info("[NetworkOpsPlugin] Stopped Network Operations Center plugin.");
    }

    /**
     * Registers all NOC Staff Event descriptors and default trigger rule configurations into Nadia's
     * Staff Events system via {@link NadiaPluginContext}.
     *
     * @param context host plugin context (no-op when {@code null})
     */
    public static void registerNocStaffEventsAndTriggers(NadiaPluginContext context) {
        if (context == null) {
            return;
        }

        context.registerStaffEvents(List.of(
                new PluginStaffEventDescriptor(
                        PLUGIN_ID, NocEventBus.EVENT_SOURCE, NocEventBus.EVENT_DISCOVERY_SERVER_ADDED,
                        "NOC: Discovery Server Added",
                        "Fires when a new Spring Discovery Server (Eureka, Consul, Boot Admin, Nacos, Kubernetes) is added to Monitored Systems.",
                        "Production Eureka", "Added Spring Cloud Eureka discovery server (http://10.0.0.10:8761)"),
                new PluginStaffEventDescriptor(
                        PLUGIN_ID, NocEventBus.EVENT_SOURCE, NocEventBus.EVENT_DIRECT_SERVER_ADDED,
                        "NOC: Direct Spring Server Added",
                        "Fires when a standalone Spring Actuator server is added directly to Monitored Systems.",
                        "Payments API", "Added direct Spring Actuator server (http://10.0.0.25:8080/actuator)"),
                new PluginStaffEventDescriptor(
                        PLUGIN_ID, NocEventBus.EVENT_SOURCE, NocEventBus.EVENT_MONITORED_SYSTEM_ADDED,
                        "NOC: Monitored System Added",
                        "Fires when a new Spring service instance or Docker container appears in Monitored Systems.",
                        "ORDER-SERVICE (10.0.0.15:8080)", "Discovered via Production Eureka [GREEN]"),
                new PluginStaffEventDescriptor(
                        PLUGIN_ID, NocEventBus.EVENT_SOURCE, NocEventBus.EVENT_SYSTEM_ACTION,
                        "NOC: Operator System Action",
                        "Fires when an operator clicks an action on a monitored system (Actuator endpoint, Docker start/stop/pause/delete, edit/refresh).",
                        "nadia-postgres", "[docker_restart] Restarting Docker container nadia-postgres"),
                new PluginStaffEventDescriptor(
                        PLUGIN_ID, NocEventBus.EVENT_SOURCE, NocEventBus.EVENT_COMPOSE_STARTED,
                        "NOC: Docker Compose Started",
                        "Fires when a Docker Compose deployment is started from the Right-side Docker Deployment panel.",
                        "docker-compose.yml", "Started Docker Compose deployment (3 service(s): api, db, redis)"),
                new PluginStaffEventDescriptor(
                        PLUGIN_ID, NocEventBus.EVENT_SOURCE, NocEventBus.EVENT_COMPOSE_COMPLETED,
                        "NOC: Docker Compose Completed",
                        "Fires when a Docker Compose deployment finishes (success or failure).",
                        "docker-compose.yml", "Compose deployment failed (exit 1): port is already allocated"),
                new PluginStaffEventDescriptor(
                        PLUGIN_ID, NocEventBus.EVENT_SOURCE, NocEventBus.EVENT_COMPOSE_STOPPED,
                        "NOC: Docker Compose Stopped",
                        "Fires when a Docker Compose stack is stopped via docker compose down.",
                        "docker-compose.yml", "Compose stack stopped"),
                new PluginStaffEventDescriptor(
                        PLUGIN_ID, NocEventBus.EVENT_SOURCE, NocEventBus.EVENT_ACTUATOR_DATA_CHANGED,
                        "NOC: Spring Actuator Data Changed",
                        "Fires when a Spring server's connectivity (Green/Yellow/Red), health status, components, version, or CPU/JVM memory changes significantly.",
                        "ORDER-SERVICE (10.0.0.15:8080)", "health UP->DOWN; JVM mem 42.0%->89.5%"),
                new PluginStaffEventDescriptor(
                        PLUGIN_ID, NocEventBus.EVENT_SOURCE, NocEventBus.EVENT_DOCKER_DATA_CHANGED,
                        "NOC: Docker Container Data Changed",
                        "Fires when a Docker container's state, healthcheck, image, restart count, OOMKilled flag, or CPU/memory changes significantly.",
                        "nadia-postgres", "state running->exited; restarts 0->1")
        ));

        context.registerStaffEventTriggers(List.of(
                new PluginStaffEventTriggerDescriptor(
                        PLUGIN_ID,
                        "NOC: Spring Actuator Data Changed",
                        NocEventBus.EVENT_SOURCE,
                        NocEventBus.EVENT_ACTUATOR_DATA_CHANGED,
                        "*",
                        "*",
                        "Production Support Engineer",
                        """
                        ## NOC ALERT: SPRING ACTUATOR TELEMETRY CHANGE
                        A monitored Spring Boot service reported a telemetry or status change:
                        - Source: `{0}`
                        - Event: `{1}`
                        - System: `{2}`
                        - Change Details: `{3}`

                        Please inspect live Actuator telemetry via `getSpringActuatorTelemetry`, assess impact, and log findings in the executive brief.
                        """,
                        true,
                        80,
                        "Routes Spring Boot Actuator health, connectivity, and resource delta events to Production Support Engineer."
                ),
                new PluginStaffEventTriggerDescriptor(
                        PLUGIN_ID,
                        "NOC: Docker Container Data Changed",
                        NocEventBus.EVENT_SOURCE,
                        NocEventBus.EVENT_DOCKER_DATA_CHANGED,
                        "*",
                        "*",
                        "Network Operations Engineer",
                        """
                        ## NOC ALERT: DOCKER CONTAINER STATE / TELEMETRY CHANGE
                        A monitored Docker container changed state, image, or resource profile:
                        - Source: `{0}`
                        - Event: `{1}`
                        - Container: `{2}`
                        - Change Details: `{3}`

                        Please inspect the container via `dockerInspectContainer` and `dockerContainerLogs`, verify health, and record any anomalies in the brief.
                        """,
                        true,
                        80,
                        "Routes Docker container state, health, restart, OOM, and image change events to Network Operations Engineer."
                ),
                new PluginStaffEventTriggerDescriptor(
                        PLUGIN_ID,
                        "NOC: Docker Compose Deployment Completed",
                        NocEventBus.EVENT_SOURCE,
                        NocEventBus.EVENT_COMPOSE_COMPLETED,
                        "*",
                        "*failed*",
                        "Network Operations Engineer",
                        """
                        ## NOC ALERT: DOCKER COMPOSE DEPLOYMENT FAILURE
                        A Docker Compose deployment failed in the Network Operations Center:
                        - Source: `{0}`
                        - Event: `{1}`
                        - Compose File: `{2}`
                        - Error Summary: `{3}`

                        Please diagnose the failure and provide actionable remediation steps.
                        """,
                        true,
                        75,
                        "Routes failed Docker Compose deployments from the NOC Docker Deployment panel to Network Operations Engineer."
                ),
                new PluginStaffEventTriggerDescriptor(
                        PLUGIN_ID,
                        "NOC: Monitored System Added",
                        NocEventBus.EVENT_SOURCE,
                        NocEventBus.EVENT_MONITORED_SYSTEM_ADDED,
                        "*",
                        "*",
                        "Network Operations Engineer",
                        """
                        ## NOC NOTIFICATION: NEW MONITORED SYSTEM
                        A new system was added to Monitored Systems:
                        - System: `{2}`
                        - Details: `{3}`

                        Verify baseline reachability and log it to operational memory if relevant.
                        """,
                        false,
                        50,
                        "Optional trigger notifying Network Operations Engineer whenever a new Spring instance or Docker container appears."
                ),
                new PluginStaffEventTriggerDescriptor(
                        PLUGIN_ID,
                        "NOC: Operator System Action Audit",
                        NocEventBus.EVENT_SOURCE,
                        NocEventBus.EVENT_SYSTEM_ACTION,
                        "*",
                        "*",
                        "Network Operations Engineer",
                        """
                        ## NOC AUDIT: OPERATOR SYSTEM ACTION
                        An operator triggered a manual action in Monitored Systems:
                        - Target: `{2}`
                        - Action: `{3}`

                        Record this operational action in the daily brief if audit logging is enabled.
                        """,
                        false,
                        40,
                        "Optional audit trigger logging operator actions on monitored systems."
                )
        ));
    }
}
