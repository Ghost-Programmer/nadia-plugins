package com.nadia.plugin.network.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.nadia.plugin.network.model.SpringDiscoveryServerConfig.AuthType;

import java.util.UUID;

/**
 * Immutable persisted configuration for a standalone Spring server added directly by the operator
 * (without a Spring Discovery Server) for direct Spring Boot Actuator monitoring.
 *
 * <p><b>Lifecycle &amp; Threading:</b> Immutable value object serialized to JSON by
 * {@link com.nadia.plugin.network.store.DirectSpringServerStore}. Safe to share across JavaFX UI
 * threads and virtual probing threads.</p>
 *
 * @param id                      unique stable identifier (UUID string)
 * @param name                    operator-friendly application/server name (e.g., {@code "Payments API"})
 * @param host                    IP address or hostname of the Spring server
 * @param port                    HTTP/HTTPS port exposing Spring Boot Actuator (defaults to {@code 8080})
 * @param useHttps                when {@code true}, connects over {@code https://} instead of {@code http://}
 * @param actuatorBasePath        Actuator base path (defaults to {@code "/actuator"})
 * @param actuatorAuthType        authentication scheme for Actuator endpoints
 * @param actuatorUsername        username when {@code actuatorAuthType} is {@link AuthType#BASIC}
 * @param actuatorPasswordOrToken password, bearer token, or API key value
 * @param actuatorHeaderName      custom header name when {@code actuatorAuthType} is {@link AuthType#API_KEY_HEADER}
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record DirectSpringServerConfig(
        String id,
        String name,
        String host,
        int port,
        boolean useHttps,
        String actuatorBasePath,
        AuthType actuatorAuthType,
        String actuatorUsername,
        String actuatorPasswordOrToken,
        String actuatorHeaderName
) {

    /**
     * Compact constructor normalizing defaults and ensuring non-null fields.
     */
    public DirectSpringServerConfig {
        id = (id == null || id.isBlank()) ? UUID.randomUUID().toString() : id.trim();
        host = host != null ? host.trim() : "";
        name = (name == null || name.isBlank()) ? (host.isBlank() ? "Spring Server" : host) : name.trim();
        port = (port > 0 && port <= 65535) ? port : (useHttps ? 443 : 8080);
        actuatorBasePath = normalizeActuatorPath(actuatorBasePath);
        actuatorAuthType = actuatorAuthType != null ? actuatorAuthType : AuthType.NONE;
        actuatorUsername = actuatorUsername != null ? actuatorUsername.trim() : "";
        actuatorPasswordOrToken = actuatorPasswordOrToken != null ? actuatorPasswordOrToken : "";
        actuatorHeaderName = actuatorHeaderName != null ? actuatorHeaderName.trim() : "";
    }

    /**
     * Builds the resolved base Actuator URL (without trailing slash) for this direct server.
     *
     * @return full Actuator base URL (e.g., {@code http://10.0.0.25:8080/actuator})
     */
    public String resolvedActuatorUrl() {
        String scheme = useHttps ? "https" : "http";
        return scheme + "://" + host + ":" + port + actuatorBasePath;
    }

    /**
     * Ensures the Actuator base path starts with {@code /} and has no trailing slash.
     *
     * @param raw raw path string
     * @return normalized path
     */
    private static String normalizeActuatorPath(String raw) {
        if (raw == null || raw.isBlank()) {
            return "/actuator";
        }
        String p = raw.trim();
        if (!p.startsWith("/")) {
            p = "/" + p;
        }
        while (p.length() > 1 && p.endsWith("/")) {
            p = p.substring(0, p.length() - 1);
        }
        return p;
    }
}
