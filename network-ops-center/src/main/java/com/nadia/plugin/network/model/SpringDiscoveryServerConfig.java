package com.nadia.plugin.network.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.UUID;

/**
 * Immutable persisted configuration for a Spring Discovery Server and the credentials used to
 * query both the discovery registry and each discovered instance's Spring Boot Actuator endpoints.
 *
 * <p><b>Lifecycle &amp; Threading:</b> Immutable value object serialized to JSON by
 * {@link com.nadia.plugin.network.store.SpringDiscoveryStore}. Safe to share across JavaFX UI
 * threads and virtual discovery/polling threads.</p>
 *
 * @param id                       unique stable identifier (UUID string)
 * @param name                     operator-friendly display name (e.g., {@code "Production Eureka"})
 * @param discoveryType            supported Spring service discovery protocol type
 * @param baseUrl                  base HTTP/HTTPS URL of the discovery server (e.g., {@code http://10.0.0.10:8761})
 * @param namespace                optional namespace (used by Kubernetes or Nacos registries; may be blank)
 * @param discoveryAuthType        authentication scheme used when calling the discovery server
 * @param discoveryUsername        username for Basic auth against the discovery server
 * @param discoveryPasswordOrToken password (Basic), bearer token (Bearer), or API key value
 * @param discoveryHeaderName      custom header name when {@code discoveryAuthType} is {@link AuthType#API_KEY_HEADER}
 * @param actuatorBasePath         base Actuator path on discovered instances (defaults to {@code "/actuator"})
 * @param actuatorAuthType         authentication scheme used when calling discovered servers' Actuator endpoints
 * @param actuatorUsername         username for Basic auth against Spring Boot Actuator
 * @param actuatorPasswordOrToken  password, bearer token, or API key for Spring Boot Actuator
 * @param actuatorHeaderName       custom header name when {@code actuatorAuthType} is {@link AuthType#API_KEY_HEADER}
 * @param actuatorUseHttps         when {@code true}, forces {@code https://} for Actuator requests even if registry reports {@code http://}
 * @param actuatorPortOverride     optional management port override ({@code <= 0} uses discovered instance/management port)
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record SpringDiscoveryServerConfig(
        String id,
        String name,
        DiscoveryType discoveryType,
        String baseUrl,
        String namespace,
        AuthType discoveryAuthType,
        String discoveryUsername,
        String discoveryPasswordOrToken,
        String discoveryHeaderName,
        String actuatorBasePath,
        AuthType actuatorAuthType,
        String actuatorUsername,
        String actuatorPasswordOrToken,
        String actuatorHeaderName,
        boolean actuatorUseHttps,
        int actuatorPortOverride
) {

    /**
     * Supported Spring Cloud / Spring Boot service discovery server implementations.
     */
    public enum DiscoveryType {
        /** Spring Cloud Netflix Eureka ({@code /eureka/apps} JSON or XML). */
        EUREKA("Spring Cloud Eureka", "http://localhost:8761", false),
        /** Spring Cloud Consul ({@code /v1/agent/services} &amp; {@code /v1/catalog/services}). */
        CONSUL("Spring Cloud Consul", "http://localhost:8500", false),
        /** Spring Boot Admin Server ({@code /instances}). */
        SPRING_BOOT_ADMIN("Spring Boot Admin", "http://localhost:8080", false),
        /** Spring Cloud Alibaba Nacos ({@code /nacos/v1/ns/service/list}). */
        NACOS("Spring Cloud Nacos", "http://localhost:8848", true),
        /** Spring Cloud Kubernetes API ({@code /api/v1/namespaces/{ns}/endpoints}). */
        KUBERNETES("Spring Cloud Kubernetes", "https://kubernetes.default.svc", true),
        /** Generic / ZooKeeper REST Bridge or Custom JSON service registry endpoint. */
        CUSTOM_JSON("Custom / ZooKeeper JSON", "http://localhost:8080/discovery/instances", false);

        /** Human-readable display label shown in UI dropdowns. */
        private final String displayName;
        /** Suggested placeholder URL shown in the Add Discovery Server dialog. */
        private final String defaultUrlPlaceholder;
        /** Whether this discovery type supports an optional namespace field. */
        private final boolean supportsNamespace;

        /**
         * Creates a discovery type enum constant.
         *
         * @param displayName           human-readable label
         * @param defaultUrlPlaceholder example URL placeholder
         * @param supportsNamespace     whether namespace scoping applies
         */
        DiscoveryType(String displayName, String defaultUrlPlaceholder, boolean supportsNamespace) {
            this.displayName = displayName;
            this.defaultUrlPlaceholder = defaultUrlPlaceholder;
            this.supportsNamespace = supportsNamespace;
        }

        /**
         * Returns the human-readable display name.
         *
         * @return display name
         */
        public String getDisplayName() {
            return displayName;
        }

        /**
         * Returns the default placeholder URL for this discovery type.
         *
         * @return placeholder URL
         */
        public String getDefaultUrlPlaceholder() {
            return defaultUrlPlaceholder;
        }

        /**
         * Returns whether this discovery type uses an optional namespace parameter.
         *
         * @return {@code true} if namespace applies
         */
        public boolean supportsNamespace() {
            return supportsNamespace;
        }

        @Override
        public String toString() {
            return displayName;
        }
    }

    /**
     * Authentication methods supported for both Discovery Server queries and Spring Boot Actuator connections.
     */
    public enum AuthType {
        /** No authentication headers sent. */
        NONE("None"),
        /** HTTP Basic authentication ({@code Authorization: Basic <base64>}). */
        BASIC("Basic Auth"),
        /** HTTP Bearer token authentication ({@code Authorization: Bearer <token>}). */
        BEARER("Bearer Token"),
        /** Custom HTTP header API key (e.g., {@code X-Consul-Token} or {@code X-API-Key}). */
        API_KEY_HEADER("API Key Header");

        /** Human-readable label shown in UI selectors. */
        private final String displayName;

        /**
         * Creates an authentication type enum constant.
         *
         * @param displayName human-readable label
         */
        AuthType(String displayName) {
            this.displayName = displayName;
        }

        /**
         * Returns the human-readable display name.
         *
         * @return display name
         */
        public String getDisplayName() {
            return displayName;
        }

        @Override
        public String toString() {
            return displayName;
        }
    }

    /**
     * Compact constructor normalizing defaults and ensuring non-null required fields.
     */
    public SpringDiscoveryServerConfig {
        id = (id == null || id.isBlank()) ? UUID.randomUUID().toString() : id.trim();
        name = (name == null || name.isBlank()) ? "Discovery Server" : name.trim();
        discoveryType = discoveryType != null ? discoveryType : DiscoveryType.EUREKA;
        baseUrl = normalizeBaseUrl(baseUrl);
        namespace = namespace != null ? namespace.trim() : "";
        discoveryAuthType = discoveryAuthType != null ? discoveryAuthType : AuthType.NONE;
        discoveryUsername = discoveryUsername != null ? discoveryUsername.trim() : "";
        discoveryPasswordOrToken = discoveryPasswordOrToken != null ? discoveryPasswordOrToken : "";
        discoveryHeaderName = discoveryHeaderName != null ? discoveryHeaderName.trim() : "";
        actuatorBasePath = normalizeActuatorPath(actuatorBasePath);
        actuatorAuthType = actuatorAuthType != null ? actuatorAuthType : AuthType.NONE;
        actuatorUsername = actuatorUsername != null ? actuatorUsername.trim() : "";
        actuatorPasswordOrToken = actuatorPasswordOrToken != null ? actuatorPasswordOrToken : "";
        actuatorHeaderName = actuatorHeaderName != null ? actuatorHeaderName.trim() : "";
    }

    /**
     * Strips trailing slashes from a discovery server base URL.
     *
     * @param raw raw user-entered URL
     * @return normalized base URL
     */
    private static String normalizeBaseUrl(String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    /**
     * Ensures the Actuator base path starts with {@code /} and has no trailing slash.
     *
     * @param raw raw actuator path
     * @return normalized actuator path (defaults to {@code /actuator})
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
