package com.nadia.plugin.wordpress;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nadia.app.plugin.api.NadiaPluginContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Plugin-local JSON-backed service managing WordPress site editorial profiles, MCP server bindings,
 * publishing guardrails, feature-image specs, maintenance policies, and live site health probes.
 */
public class WordpressConnectionService {

    private static final Logger logger = LoggerFactory.getLogger(WordpressConnectionService.class);

    public static final String DEFAULT_POST_STATUS = "draft";
    public static final String DEFAULT_FEATURE_IMAGE_SPEC = "1200x630 landscape, clean editorial banner";
    public static final String POLICY_REPORT_ONLY = "REPORT_ONLY";
    public static final String POLICY_AUTO_UPDATE = "AUTO_UPDATE";
    public static final String POLICY_DISABLED = "DISABLED";

    /**
     * Persisted WordPress site profile combining MCP server binding, editorial rules,
     * feature-image specifications, maintenance policy, and optional REST fallback credentials.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record WordpressConnection(
            String name,
            String url,
            String username,
            String password,
            String note,
            String mcpServerName,
            String defaultStatus,
            String defaultCategories,
            String editorialVoice,
            String featureImageSpec,
            String autoUpdatePolicy
    ) {
        /** Backwards-compatible 5-argument constructor. */
        public WordpressConnection(String name, String url, String username, String password, String note) {
            this(name, url, username, password, note, "", DEFAULT_POST_STATUS, "", "", DEFAULT_FEATURE_IMAGE_SPEC, POLICY_REPORT_ONLY);
        }

        public String effectiveDefaultStatus() {
            return (defaultStatus != null && !defaultStatus.isBlank()) ? defaultStatus.trim() : DEFAULT_POST_STATUS;
        }

        public String effectiveFeatureImageSpec() {
            return (featureImageSpec != null && !featureImageSpec.isBlank()) ? featureImageSpec.trim() : DEFAULT_FEATURE_IMAGE_SPEC;
        }

        public String effectiveAutoUpdatePolicy() {
            return (autoUpdatePolicy != null && !autoUpdatePolicy.isBlank()) ? autoUpdatePolicy.trim().toUpperCase(Locale.ROOT) : POLICY_REPORT_ONLY;
        }

        public boolean hasMcpBinding() {
            return mcpServerName != null && !mcpServerName.isBlank();
        }

        public boolean hasRestCredentials() {
            return username != null && !username.isBlank() && password != null && !password.isBlank();
        }

        public String wpAdminUrl() {
            if (url == null || url.isBlank()) return "";
            String base = url.trim().endsWith("/") ? url.trim().substring(0, url.trim().length() - 1) : url.trim();
            return base + "/wp-admin/";
        }
    }

    /** Lightweight summary of an MCP server discovered from {@code ~/.nadia/mcp-servers.json}. */
    public record McpServerSummary(String name, boolean enabled, String command, String description) {}

    /** Result of a public WordPress REST API health probe ({@code GET /wp-json/}). */
    public record SiteHealthResult(boolean reachable, int statusCode, long latencyMs, String siteTitle, String message) {}

    private final NadiaPluginContext context;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    public WordpressConnectionService(NadiaPluginContext context) {
        this.context = context;
    }

    private Path storageFile() {
        Path dir = context != null
                ? context.getPluginDataDir(WordpressPlugin.PLUGIN_ID)
                : Path.of(System.getProperty("java.io.tmpdir"), "nadia-wordpress-connector");
        return dir.resolve("connections.json");
    }

    private List<Path> mcpConfigFiles() {
        Path home = (context != null && context.getNadiaHomeDir() != null)
                ? context.getNadiaHomeDir()
                : Path.of(System.getProperty("user.home"), ".nadia");
        List<Path> candidates = new ArrayList<>();
        candidates.add(home.resolve("mcp_config.json"));
        candidates.add(home.resolve("mcp-servers.json"));
        Path geminiMcp = Path.of(System.getProperty("user.home"), ".gemini", "config", "mcp_config.json");
        if (!candidates.contains(geminiMcp)) {
            candidates.add(geminiMcp);
        }
        return candidates;
    }

    private synchronized Map<String, WordpressConnection> loadAllMap() {
        Path file = storageFile();
        Map<String, WordpressConnection> map = new LinkedHashMap<>();
        if (Files.exists(file)) {
            try {
                List<WordpressConnection> list = objectMapper.readValue(file.toFile(), new TypeReference<>() {});
                for (WordpressConnection c : list) {
                    if (c.name() != null && !c.name().isBlank()) {
                        map.put(c.name(), c);
                    }
                }
            } catch (Exception e) {
                logger.warn("[WordpressConnectionService] Failed to read connections.json: {}", e.getMessage());
            }
        }
        return map;
    }

    private synchronized void persistAllMap(Map<String, WordpressConnection> map) {
        try {
            Path file = storageFile();
            Files.createDirectories(file.getParent());
            List<WordpressConnection> list = new ArrayList<>(map.values());
            list.sort(Comparator.comparing(WordpressConnection::name, String.CASE_INSENSITIVE_ORDER));
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), list);
        } catch (Exception e) {
            logger.error("[WordpressConnectionService] Failed to save connections.json", e);
        }
    }

    public List<WordpressConnection> getAllConnections() {
        List<WordpressConnection> list = new ArrayList<>(loadAllMap().values());
        list.sort(Comparator.comparing(WordpressConnection::name, String.CASE_INSENSITIVE_ORDER));
        return list;
    }

    public Optional<WordpressConnection> getConnectionByName(String name) {
        if (name == null) return Optional.empty();
        Map<String, WordpressConnection> map = loadAllMap();
        WordpressConnection exact = map.get(name.trim());
        if (exact != null) return Optional.of(exact);
        for (WordpressConnection c : map.values()) {
            if (c.name() != null && c.name().equalsIgnoreCase(name.trim())) {
                return Optional.of(c);
            }
        }
        return Optional.empty();
    }

    public synchronized WordpressConnection saveConnection(WordpressConnection connection) {
        if (connection == null || connection.name() == null || connection.name().isBlank()) {
            throw new IllegalArgumentException("WordPress site name is required.");
        }
        if (connection.url() == null || connection.url().isBlank()) {
            throw new IllegalArgumentException("WordPress site URL is required.");
        }
        Map<String, WordpressConnection> map = loadAllMap();
        map.put(connection.name().trim(), connection);
        persistAllMap(map);
        return connection;
    }

    public synchronized void deleteConnection(String name) {
        if (name == null) return;
        Map<String, WordpressConnection> map = loadAllMap();
        if (map.remove(name) != null) {
            persistAllMap(map);
        }
    }

    /**
     * Reads configured MCP servers from Nadia's {@code ~/.nadia/mcp_config.json} (as well as
     * legacy {@code mcp-servers.json} and {@code ~/.gemini/config/mcp_config.json}) so WordPress
     * sites can bind directly to an MCP server without duplicating credentials.
     */
    public List<McpServerSummary> discoverConfiguredMcpServers() {
        Map<String, McpServerSummary> byName = new LinkedHashMap<>();
        for (Path cfg : mcpConfigFiles()) {
            if (!Files.exists(cfg)) {
                continue;
            }
            try {
                JsonNode root = objectMapper.readTree(cfg.toFile());
                JsonNode servers = root.has("mcpServers") ? root.get("mcpServers") : root;
                if (servers != null && servers.isObject()) {
                    servers.fields().forEachRemaining(entry -> {
                        String name = entry.getKey();
                        if (name == null || name.isBlank() || byName.containsKey(name)) return;
                        JsonNode node = entry.getValue();
                        boolean enabled = !node.has("enabled") || node.get("enabled").asBoolean(true);
                        String cmd = node.has("command") ? node.get("command").asText("") : "";
                        String desc = node.has("description") ? node.get("description").asText("") : "";
                        byName.put(name, new McpServerSummary(name, enabled, cmd, desc));
                    });
                } else if (servers != null && servers.isArray()) {
                    for (JsonNode node : servers) {
                        String name = node.has("name") ? node.get("name").asText("") : "";
                        if (name.isBlank() || byName.containsKey(name)) continue;
                        boolean enabled = !node.has("enabled") || node.get("enabled").asBoolean(true);
                        String cmd = node.has("command") ? node.get("command").asText("") : "";
                        String desc = node.has("description") ? node.get("description").asText("") : "";
                        byName.put(name, new McpServerSummary(name, enabled, cmd, desc));
                    }
                }
            } catch (Exception e) {
                logger.warn("[WordpressConnectionService] Failed to read {}: {}", cfg.getFileName(), e.getMessage());
            }
        }
        List<McpServerSummary> results = new ArrayList<>(byName.values());
        results.sort(Comparator.comparing(McpServerSummary::name, String.CASE_INSENSITIVE_ORDER));
        return results;
    }

    public Optional<McpServerSummary> findMcpServer(String serverName) {
        if (serverName == null || serverName.isBlank()) {
            return Optional.empty();
        }
        String target = serverName.trim();
        return discoverConfiguredMcpServers().stream()
                .filter(s -> s.name().equalsIgnoreCase(target))
                .findFirst();
    }

    /**
     * Probes the public WordPress REST API discovery endpoint ({@code GET /wp-json/}) to verify
     * site uptime, HTTPS reachability, latency, and published site title without requiring Basic Auth.
     */
    public SiteHealthResult checkPublicSiteHealth(String url) {
        if (url == null || url.isBlank()) {
            return new SiteHealthResult(false, 0, 0, "", "WordPress URL is blank.");
        }
        long start = System.currentTimeMillis();
        try {
            String base = url.trim().endsWith("/") ? url.trim().substring(0, url.trim().length() - 1) : url.trim();
            String endpoint = base + "/wp-json/";
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(10))
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            long elapsed = System.currentTimeMillis() - start;
            if (resp.statusCode() >= 200 && resp.statusCode() < 300) {
                String title = "";
                try {
                    JsonNode root = objectMapper.readTree(resp.body());
                    if (root.has("name")) {
                        title = root.get("name").asText("");
                    }
                } catch (Exception ignored) {
                    // Non-JSON body still counts as reachable HTTP 2xx
                }
                String msg = "WP REST API reachable (" + elapsed + " ms"
                        + (title.isBlank() ? "" : ", title: \"" + title + "\"") + ")";
                return new SiteHealthResult(true, resp.statusCode(), elapsed, title, msg);
            }
            return new SiteHealthResult(false, resp.statusCode(), elapsed, "",
                    "HTTP " + resp.statusCode() + " from " + endpoint);
        } catch (Exception e) {
            long elapsed = System.currentTimeMillis() - start;
            return new SiteHealthResult(false, 0, elapsed, "", "Connection error: " + e.getMessage());
        }
    }

    /**
     * Optional Basic Auth REST API connectivity test ({@code GET /wp-json/wp/v2/users/me}).
     */
    public boolean testConnection(String url, String username, String password) throws Exception {
        if (url == null || url.isBlank()) {
            throw new IllegalArgumentException("WordPress URL is required.");
        }
        String base = url.trim().endsWith("/") ? url.trim().substring(0, url.trim().length() - 1) : url.trim();
        String endpoint = base + "/wp-json/wp/v2/users/me";
        HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                .uri(URI.create(endpoint))
                .timeout(Duration.ofSeconds(10))
                .GET();
        if (username != null && !username.isBlank() && password != null && !password.isBlank()) {
            String auth = Base64.getEncoder().encodeToString(
                    (username.trim() + ":" + password.trim()).getBytes(StandardCharsets.UTF_8));
            reqBuilder.header("Authorization", "Basic " + auth);
        }
        HttpResponse<String> response = httpClient.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() >= 200 && response.statusCode() < 300) {
            return true;
        }
        throw new IllegalStateException("WordPress REST API returned HTTP " + response.statusCode());
    }
}
