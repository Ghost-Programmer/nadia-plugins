package com.nadia.plugin.network.model;

import com.nadia.plugin.network.model.DiscoveredSpringServer.ConnectivityStatus;

import java.time.Instant;

/**
 * Immutable summary of a local Docker container discovered via {@code docker ps -a --format "{{json .}}"}.
 *
 * @param containerId        short or full Docker container ID
 * @param name               container name
 * @param image              container image reference (e.g., {@code postgres:16-alpine})
 * @param state              Docker container state ({@code running}, {@code exited}, {@code paused}, {@code restarting}, etc.)
 * @param status             human-readable Docker status string (e.g., {@code Up 2 hours (healthy)})
 * @param ports              published/exposed port mappings string
 * @param networks           attached Docker network names
 * @param size               container writable/virtual size summary
 * @param connectivityStatus Green (running/healthy), Yellow (unhealthy/paused/restarting), or Red (stopped/exited/dead)
 * @param lastChecked        timestamp when container state was queried
 */
public record DockerContainerInfo(
        String containerId,
        String name,
        String image,
        String state,
        String status,
        String ports,
        String networks,
        String size,
        ConnectivityStatus connectivityStatus,
        Instant lastChecked
) {

    /** Prefix used on {@link DiscoveredSpringServer#instanceId()} and {@code discoveryServerId()} for Docker containers. */
    public static final String DOCKER_PREFIX = "docker:";

    /**
     * Adapts this Docker container into a {@link DiscoveredSpringServer} entry so it integrates
     * uniformly with the Monitored Systems panel and System Dashboard top server-switcher toolbar.
     *
     * @return unified {@link DiscoveredSpringServer} representation
     */
    public DiscoveredSpringServer toMonitoredSystem() {
        String cleanName = (name != null && !name.isBlank()) ? name : containerId;
        String detail = (status != null && !status.isBlank() ? status : state)
                + (image != null && !image.isBlank() ? " • " + image : "");
        return new DiscoveredSpringServer(
                DOCKER_PREFIX + containerId,
                DOCKER_PREFIX + "local",
                "Docker Containers",
                cleanName,
                image != null && !image.isBlank() ? image : "docker",
                containerId,
                0,
                "docker://" + containerId,
                state != null ? state.toUpperCase() : "UNKNOWN",
                connectivityStatus != null ? connectivityStatus : ConnectivityStatus.RED,
                detail,
                lastChecked != null ? lastChecked : Instant.now()
        );
    }

    /**
     * Returns {@code true} if the given {@link DiscoveredSpringServer} represents a Docker container.
     *
     * @param server monitored server descriptor
     * @return {@code true} if Docker container
     */
    public static boolean isDockerSystem(DiscoveredSpringServer server) {
        return server != null
                && server.instanceId() != null
                && server.instanceId().startsWith(DOCKER_PREFIX);
    }

    /**
     * Extracts the raw Docker container ID from a Docker-backed {@link DiscoveredSpringServer}.
     *
     * @param server monitored server descriptor
     * @return container ID or empty string
     */
    public static String extractContainerId(DiscoveredSpringServer server) {
        if (!isDockerSystem(server)) {
            return "";
        }
        return server.instanceId().substring(DOCKER_PREFIX.length());
    }
}
