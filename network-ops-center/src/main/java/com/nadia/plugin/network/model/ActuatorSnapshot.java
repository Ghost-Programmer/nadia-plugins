package com.nadia.plugin.network.model;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Immutable telemetry snapshot fetched from a discovered Spring server's Actuator endpoints
 * ({@code /health}, {@code /info}, {@code /metrics/*}, and root {@code /actuator}) for display
 * in the TilesFX System Dashboard and agent diagnostic tools.
 *
 * @param instanceId          unique discovered server instance identifier
 * @param appName             Spring application name
 * @param host                target host or IP
 * @param port                target port
 * @param actuatorUrl         base Actuator URL queried
 * @param connectivityStatus  live {@link DiscoveredSpringServer.ConnectivityStatus}
 * @param statusDetail        diagnostic summary or HTTP error detail
 * @param healthStatus        Actuator {@code /health} aggregate status (e.g., {@code UP}, {@code DOWN}, {@code UNKNOWN})
 * @param healthComponents    map of Actuator health component names to their reported status
 * @param systemCpuUsage      {@code system.cpu.usage} ratio in {@code [0.0, 1.0]}, or {@code -1.0} if unavailable
 * @param processCpuUsage     {@code process.cpu.usage} ratio in {@code [0.0, 1.0]}, or {@code -1.0} if unavailable
 * @param jvmMemoryUsedBytes  {@code jvm.memory.used} in bytes, or {@code -1} if unavailable
 * @param jvmMemoryMaxBytes   {@code jvm.memory.max} in bytes, or {@code -1} if unavailable
 * @param jvmThreadsLive      {@code jvm.threads.live} count, or {@code -1} if unavailable
 * @param jvmThreadsPeak      {@code jvm.threads.peak} count, or {@code -1} if unavailable
 * @param jvmThreadsDaemon    {@code jvm.threads.daemon} count, or {@code -1} if unavailable
 * @param processUptimeSecs   {@code process.uptime} in seconds, or {@code -1.0} if unavailable
 * @param diskFreeBytes       free disk space in bytes, or {@code -1} if unavailable
 * @param diskTotalBytes      total disk space in bytes, or {@code -1} if unavailable
 * @param httpRequestCount    cumulative {@code http.server.requests} count, or {@code -1} if unavailable
 * @param httpRequestMeanMs   average HTTP request duration in milliseconds, or {@code -1.0} if unavailable
 * @param httpRequestMaxMs    max HTTP request duration in milliseconds, or {@code -1.0} if unavailable
 * @param appVersion          application version from {@code /actuator/info} (may be blank)
 * @param javaVersion         Java runtime version from {@code /actuator/info} (may be blank)
 * @param springBootVersion   Spring Boot version from {@code /actuator/info} (may be blank)
 * @param availableEndpoints  list of exposed Actuator endpoint names from root {@code /actuator}
 * @param capturedAt          timestamp when this snapshot was captured
 */
public record ActuatorSnapshot(
        String instanceId,
        String appName,
        String host,
        int port,
        String actuatorUrl,
        DiscoveredSpringServer.ConnectivityStatus connectivityStatus,
        String statusDetail,
        String healthStatus,
        Map<String, String> healthComponents,
        double systemCpuUsage,
        double processCpuUsage,
        long jvmMemoryUsedBytes,
        long jvmMemoryMaxBytes,
        int jvmThreadsLive,
        int jvmThreadsPeak,
        int jvmThreadsDaemon,
        double processUptimeSecs,
        long diskFreeBytes,
        long diskTotalBytes,
        long httpRequestCount,
        double httpRequestMeanMs,
        double httpRequestMaxMs,
        String appVersion,
        String javaVersion,
        String springBootVersion,
        List<String> availableEndpoints,
        Instant capturedAt
) {

    /**
     * Compact constructor ensuring defensive immutable copies for collections and non-null strings.
     */
    public ActuatorSnapshot {
        healthStatus = (healthStatus == null || healthStatus.isBlank()) ? "UNKNOWN" : healthStatus.trim();
        healthComponents = (healthComponents != null && !healthComponents.isEmpty())
                ? Collections.unmodifiableMap(new LinkedHashMap<>(healthComponents))
                : Map.of();
        availableEndpoints = availableEndpoints != null ? List.copyOf(availableEndpoints) : List.of();
        appVersion = appVersion != null ? appVersion : "";
        javaVersion = javaVersion != null ? javaVersion : "";
        springBootVersion = springBootVersion != null ? springBootVersion : "";
        capturedAt = capturedAt != null ? capturedAt : Instant.now();
    }

    /**
     * Computes JVM memory utilization percentage in {@code [0, 100]}, or {@code -1} if unavailable.
     *
     * @return utilization percentage or {@code -1.0}
     */
    public double jvmMemoryPercent() {
        if (jvmMemoryUsedBytes < 0 || jvmMemoryMaxBytes <= 0) {
            return -1.0;
        }
        return Math.min(100.0, Math.max(0.0, (jvmMemoryUsedBytes * 100.0) / jvmMemoryMaxBytes));
    }

    /**
     * Computes disk utilization percentage in {@code [0, 100]}, or {@code -1} if unavailable.
     *
     * @return disk used percentage or {@code -1.0}
     */
    public double diskUsedPercent() {
        if (diskFreeBytes < 0 || diskTotalBytes <= 0) {
            return -1.0;
        }
        long used = Math.max(0L, diskTotalBytes - diskFreeBytes);
        return Math.min(100.0, Math.max(0.0, (used * 100.0) / diskTotalBytes));
    }
}
