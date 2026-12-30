package com.nadia.plugin.network.model;

import java.time.Instant;

/**
 * Immutable runtime representation of a Spring application instance learned from a configured
 * {@link SpringDiscoveryServerConfig}, enriched with its live Green/Yellow/Red connectivity status.
 *
 * <p><b>Connectivity Semantics:</b>
 * <ul>
 *   <li>{@link ConnectivityStatus#GREEN}: Successfully connected to the instance over Spring Boot Actuator.</li>
 *   <li>{@link ConnectivityStatus#YELLOW}: The server IP/host is reachable, but the Actuator connection failed
 *       (e.g., authentication rejected, Actuator endpoint disabled/404, or HTTP error).</li>
 *   <li>{@link ConnectivityStatus#RED}: The server IP/host is unreachable / unavailable.</li>
 * </ul>
 * </p>
 *
 * @param instanceId          unique key identifying this discovered instance within its discovery server
 * @param discoveryServerId   parent {@link SpringDiscoveryServerConfig#id()}
 * @param discoveryServerName parent {@link SpringDiscoveryServerConfig#name()}
 * @param appName             logical Spring application/service name (e.g., {@code "ORDER-SERVICE"})
 * @param host                discovered hostname or IP address
 * @param ipAddress           resolved or reported IP address
 * @param port                service port (or management port if overridden)
 * @param actuatorUrl         resolved base URL for Spring Boot Actuator (e.g., {@code http://10.0.0.15:8080/actuator})
 * @param registryStatus      status reported by the discovery server (e.g., {@code UP}, {@code STARTING})
 * @param connectivityStatus  live Green / Yellow / Red probe result
 * @param statusDetail        concise diagnostic explanation of the current connectivity state
 * @param lastChecked         timestamp of the most recent reachability &amp; Actuator probe
 */
public record DiscoveredSpringServer(
        String instanceId,
        String discoveryServerId,
        String discoveryServerName,
        String appName,
        String host,
        String ipAddress,
        int port,
        String actuatorUrl,
        String registryStatus,
        ConnectivityStatus connectivityStatus,
        String statusDetail,
        Instant lastChecked
) {

    /**
     * Three-state connectivity indicator for discovered Spring servers.
     */
    public enum ConnectivityStatus {
        /** Successfully connected over Spring Boot Actuator. */
        GREEN("#10b981", "Actuator Connected"),
        /** Host/IP is reachable, but Spring Boot Actuator connection failed. */
        YELLOW("#f59e0b", "Host Reachable / Actuator Unavailable"),
        /** Host/IP is unavailable / unreachable. */
        RED("#ef4444", "Host Unavailable");

        /** Hex color used for UI indicator dots and badges. */
        private final String hexColor;
        /** Default human-readable description. */
        private final String label;

        /**
         * Creates a connectivity status enum constant.
         *
         * @param hexColor hex accent color
         * @param label    human-readable label
         */
        ConnectivityStatus(String hexColor, String label) {
            this.hexColor = hexColor;
            this.label = label;
        }

        /**
         * Returns the CSS hex color for this status.
         *
         * @return hex color string (e.g., {@code "#10b981"})
         */
        public String getHexColor() {
            return hexColor;
        }

        /**
         * Returns the default human-readable label for this status.
         *
         * @return label text
         */
        public String getLabel() {
            return label;
        }
    }

    /**
     * Returns a compact display title suitable for toolbar chips and indented tree rows.
     *
     * @return formatted label {@code "<appName> (<host>:<port>)"}
     */
    public String displayLabel() {
        String target = (ipAddress != null && !ipAddress.isBlank()) ? ipAddress : host;
        return appName + " (" + target + ":" + port + ")";
    }
}
