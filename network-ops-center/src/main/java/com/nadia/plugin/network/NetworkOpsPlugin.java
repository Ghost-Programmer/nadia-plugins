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
                        PLUGIN_ID, NocEventBus.EVENT_SOURCE, NocEventBus.EVENT_SYSTEM_DATA_REVIEW,
                        "NOC: System Data Review",
                        "Fires whenever Spring Boot Actuator or Docker container data changes (and every 1 minute while NOC is open). Parameter {3} contains a full JSON snapshot of all currently monitored systems.",
                        "ORDER-SERVICE (10.0.0.15:8080)", "{\"changedSystem\":\"ORDER-SERVICE\",\"changeSummary\":\"health UP->DOWN\",\"springServers\":[],\"dockerContainers\":[]}"),
                new PluginStaffEventDescriptor(
                        PLUGIN_ID, NocEventBus.EVENT_SOURCE, NocEventBus.EVENT_WAN_OUTAGE_DETECTED,
                        "NOC: WAN / DNS Outage Detected",
                        "Fires when the NOC WAN/DNS health monitor detects a transition from healthy to unreachable WAN (1.1.1.1) or DNS connectivity.",
                        "WAN (1.1.1.1)", "Gateway=2 ms, WAN(1.1.1.1)=Unreachable, DNS=Unreachable (GW 192.168.1.1)")
        ));

        context.registerStaffEventTriggers(List.of(
                new PluginStaffEventTriggerDescriptor(
                        PLUGIN_ID,
                        "NOC: System Data Review",
                        NocEventBus.EVENT_SOURCE,
                        NocEventBus.EVENT_SYSTEM_DATA_REVIEW,
                        "*",
                        "*",
                        "Production Support Engineer",
                        """
                        ## NOC SYSTEM DATA REVIEW
                        A monitored system reported a data change across the NOC fleet:
                        - Source: `{0}`
                        - Event: `{1}`
                        - Changed System: `{2}`
                        - Full Monitored Systems Snapshot (JSON):
                        ```json
                        {3}
                        ```

                        Review the full monitored-systems JSON snapshot above for anomalies, unhealthy/down Spring Actuator or Docker instances, resource spikes, or cascading impacts. Cross-reference reported Spring Boot, Java, and Docker image versions against `cisaSearchKev` / `nvdGetCve` if vulnerable or newly changed versions appear. Collaborate with `@Network Operations Engineer` if network or infrastructure triage is required, and record key findings in the executive brief.
                        """,
                        true,
                        80,
                        "Routes unified Spring Actuator & Docker telemetry data-change reviews (with full monitored systems JSON snapshot and CVE cross-check) to Production Support Engineer."
                ),
                new PluginStaffEventTriggerDescriptor(
                        PLUGIN_ID,
                        "NOC: WAN / DNS Outage Detected",
                        NocEventBus.EVENT_SOURCE,
                        NocEventBus.EVENT_WAN_OUTAGE_DETECTED,
                        "*",
                        "*",
                        "Production Support Engineer",
                        """
                        ## NOC ALERT: WAN / DNS OUTAGE DETECTED
                        The NOC health monitor detected a loss of external connectivity:
                        - Source: `{0}`
                        - Event: `{1}`
                        - Affected Path: `{2}`
                        - Probe Details: `{3}`

                        Coordinate with `@Network Operations Engineer` to run `InternetOutageInvestigatorSkill` (`cloudflareRadarGetOutages`, `cloudflareRadarGetTrafficAnomalies`, `cloudflareRadarGetBgpEvents`, `gdeltSearchArticles`) to determine whether this is a local router fault or an ISP/regional Internet outage, plot any confirmed regional outage on the World Map using `addMapPin` (`category: "outage"`, color `"#f59e0b"`) and `setFlag`, and log findings in the executive brief.
                        """,
                        true,
                        90,
                        "Routes WAN/DNS outage transitions to Production Support Engineer & Network Operations Engineer for Cloudflare Radar + GDELT outage investigation."
                ),
                new PluginStaffEventTriggerDescriptor(
                        PLUGIN_ID,
                        "NOC: Docker Compose Deployment Completed",
                        NocEventBus.EVENT_SOURCE,
                        NocEventBus.EVENT_COMPOSE_COMPLETED,
                        "*",
                        "*failed*",
                        "Production Support Engineer",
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
                        "Routes failed Docker Compose deployments from the NOC Docker Deployment panel to Production Support Engineer."
                ),
                new PluginStaffEventTriggerDescriptor(
                        PLUGIN_ID,
                        "NOC: Monitored System Added",
                        NocEventBus.EVENT_SOURCE,
                        NocEventBus.EVENT_MONITORED_SYSTEM_ADDED,
                        "*",
                        "*",
                        "Production Support Engineer",
                        """
                        ## NOC NOTIFICATION: NEW MONITORED SYSTEM
                        A new system was added to Monitored Systems:
                        - System: `{2}`
                        - Details: `{3}`

                        Verify baseline reachability and log it to operational memory if relevant.
                        """,
                        false,
                        50,
                        "Optional trigger notifying Production Support Engineer whenever a new Spring instance or Docker container appears."
                ),
                new PluginStaffEventTriggerDescriptor(
                        PLUGIN_ID,
                        "NOC: Operator System Action Audit",
                        NocEventBus.EVENT_SOURCE,
                        NocEventBus.EVENT_SYSTEM_ACTION,
                        "*",
                        "*",
                        "Production Support Engineer",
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
