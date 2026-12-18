package com.nadia.plugin.wordpress;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nadia.app.plugin.api.NadiaPluginContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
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
import java.util.Map;
import java.util.Optional;

/**
 * Plugin-local JSON-backed service managing WordPress site connections and REST API connectivity checks.
 */
public class WordpressConnectionService {

    private static final Logger logger = LoggerFactory.getLogger(WordpressConnectionService.class);

    public record WordpressConnection(String name, String url, String username, String password, String note) {}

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
        return Optional.ofNullable(loadAllMap().get(name));
    }

    public synchronized WordpressConnection saveConnection(WordpressConnection connection) {
        if (connection == null || connection.name() == null || connection.name().isBlank()) {
            throw new IllegalArgumentException("WordPress connection name is required.");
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
        if (password != null && !password.isBlank()) {
            String user = (username != null && !username.isBlank()) ? username : "admin";
            String encoded = Base64.getEncoder().encodeToString((user + ":" + password).getBytes(StandardCharsets.UTF_8));
            reqBuilder.header("Authorization", "Basic " + encoded);
        }
        HttpResponse<String> resp = httpClient.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw new IOException("WordPress REST API returned HTTP " + resp.statusCode() + ": " + resp.body());
        }
        Map<?, ?> map = objectMapper.readValue(resp.body(), Map.class);
        if (map.containsKey("error") || map.containsKey("code")) {
            throw new IOException(map.get("message") != null ? String.valueOf(map.get("message")) : "Authentication failed");
        }
        return true;
    }
}
