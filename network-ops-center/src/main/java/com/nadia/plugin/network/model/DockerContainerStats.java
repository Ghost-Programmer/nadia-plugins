package com.nadia.plugin.network.model;

import com.nadia.plugin.network.model.DiscoveredSpringServer.ConnectivityStatus;

import java.time.Instant;

/**
 * Immutable live telemetry snapshot for a Docker container gathered via {@code docker stats --no-stream}
 * and {@code docker inspect}, used to populate the TilesFX System Dashboard.
 *
 * @param containerId        Docker container ID
 * @param name               container name
 * @param image              container image reference
 * @param state              container state ({@code running}, {@code exited}, {@code paused}, etc.)
 * @param status             human-readable status (e.g., {@code Up 3 hours (healthy)})
 * @param healthStatus       Docker healthcheck status ({@code healthy}, {@code unhealthy}, {@code starting}, or {@code none})
 * @param connectivityStatus Green / Yellow / Red status
 * @param cpuPercent         CPU utilization percentage (0–100+, or {@code -1.0} if stopped/unavailable)
 * @param memoryPercent      memory utilization percentage (0–100, or {@code -1.0} if stopped/unavailable)
 * @param memoryUsageText    human-readable memory usage string (e.g., {@code 128.4MiB / 7.77GiB})
 * @param pids               active process/thread count inside container, or {@code -1} if unavailable
 * @param restartCount       number of container restarts recorded by Docker
 * @param exitCode           last process exit code
 * @param oomKilled          {@code true} if container was killed by the OOM killer
 * @param startedAt          ISO-8601 start timestamp from {@code docker inspect}
 * @param netIo              network I/O summary (e.g., {@code 1.42MB / 890kB})
 * @param blockIo            block/disk I/O summary (e.g., {@code 12.3MB / 4.1MB})
 * @param ipAddress          primary container IP address
 * @param networks           attached Docker network names
 * @param ports              published port mappings
 * @param mountsCount        number of mounted volumes/bind mounts
 * @param capturedAt         snapshot capture timestamp
 */
public record DockerContainerStats(
        String containerId,
        String name,
        String image,
        String state,
        String status,
        String healthStatus,
        ConnectivityStatus connectivityStatus,
        double cpuPercent,
        double memoryPercent,
        String memoryUsageText,
        int pids,
        int restartCount,
        int exitCode,
        boolean oomKilled,
        String startedAt,
        String netIo,
        String blockIo,
        String ipAddress,
        String networks,
        String ports,
        int mountsCount,
        Instant capturedAt
) {

    /**
     * Compact constructor normalizing nullable strings and timestamp defaults.
     */
    public DockerContainerStats {
        state = state != null ? state : "unknown";
        status = status != null ? status : state;
        healthStatus = (healthStatus == null || healthStatus.isBlank()) ? "none" : healthStatus;
        connectivityStatus = connectivityStatus != null ? connectivityStatus : ConnectivityStatus.RED;
        memoryUsageText = memoryUsageText != null ? memoryUsageText : "--";
        startedAt = startedAt != null ? startedAt : "";
        netIo = netIo != null ? netIo : "--";
        blockIo = blockIo != null ? blockIo : "--";
        ipAddress = ipAddress != null ? ipAddress : "";
        networks = networks != null ? networks : "";
        ports = ports != null ? ports : "";
        capturedAt = capturedAt != null ? capturedAt : Instant.now();
    }
}
