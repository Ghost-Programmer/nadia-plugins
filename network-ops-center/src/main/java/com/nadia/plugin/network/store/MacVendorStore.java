package com.nadia.plugin.network.store;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.plugin.network.NetworkOpsPlugin;
import com.nadia.plugin.network.model.MacVendorEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Plugin-local JSON store replacing Spring Data JPA {@code MacVendorRepository}.
 */
public class MacVendorStore {

    private static final Logger logger = LoggerFactory.getLogger(MacVendorStore.class);

    private final NadiaPluginContext context;
    private final ObjectMapper objectMapper;
    private Map<String, MacVendorEntity> cache;

    public MacVendorStore(NadiaPluginContext context) {
        this.context = context;
        this.objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
    }

    private Path filePath() {
        Path dir = context != null
                ? context.getPluginDataDir(NetworkOpsPlugin.PLUGIN_ID)
                : Path.of(System.getProperty("java.io.tmpdir"), "nadia-network-ops");
        return dir.resolve("mac_vendors.json");
    }

    private synchronized Map<String, MacVendorEntity> load() {
        if (cache != null) return cache;
        cache = new LinkedHashMap<>();
        Path file = filePath();
        if (Files.exists(file)) {
            try {
                List<MacVendorEntity> loaded = objectMapper.readValue(file.toFile(), new TypeReference<>() {});
                for (MacVendorEntity e : loaded) {
                    if (e.getPrefix() != null) cache.put(e.getPrefix().toUpperCase(), e);
                }
            } catch (Exception e) {
                logger.warn("[MacVendorStore] Failed to load mac_vendors.json: {}", e.getMessage());
            }
        }
        return cache;
    }

    private synchronized void persist() {
        try {
            Path file = filePath();
            Files.createDirectories(file.getParent());
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), new ArrayList<>(load().values()));
        } catch (Exception e) {
            logger.error("[MacVendorStore] Failed to save mac_vendors.json", e);
        }
    }

    public synchronized Optional<MacVendorEntity> findByPrefix(String prefix) {
        if (prefix == null) return Optional.empty();
        return Optional.ofNullable(load().get(prefix.trim().toUpperCase()));
    }

    public synchronized Optional<MacVendorEntity> findById(String prefix) {
        return findByPrefix(prefix);
    }

    public synchronized List<MacVendorEntity> findByPrefixIn(Collection<String> prefixes) {
        if (prefixes == null) return List.of();
        Map<String, MacVendorEntity> map = load();
        List<MacVendorEntity> result = new ArrayList<>();
        for (String p : prefixes) {
            if (p != null) {
                MacVendorEntity e = map.get(p.trim().toUpperCase());
                if (e != null) result.add(e);
            }
        }
        return result;
    }

    public synchronized long count() {
        return load().size();
    }

    public synchronized MacVendorEntity save(MacVendorEntity entity) {
        if (entity != null && entity.getPrefix() != null) {
            load().put(entity.getPrefix().toUpperCase(), entity);
            persist();
        }
        return entity;
    }

    public synchronized List<MacVendorEntity> saveAll(Iterable<MacVendorEntity> entities) {
        List<MacVendorEntity> saved = new ArrayList<>();
        Map<String, MacVendorEntity> map = load();
        for (MacVendorEntity e : entities) {
            if (e != null && e.getPrefix() != null) {
                map.put(e.getPrefix().toUpperCase(), e);
                saved.add(e);
            }
        }
        if (!saved.isEmpty()) persist();
        return saved;
    }
}
