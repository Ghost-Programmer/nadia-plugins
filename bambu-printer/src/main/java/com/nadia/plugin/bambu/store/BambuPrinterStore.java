package com.nadia.plugin.bambu.store;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.plugin.bambu.BambuPlugin;
import com.nadia.plugin.bambu.model.BambuPrinterEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Plugin-local JSON store replacing Spring Data JPA {@code BambuPrinterRepository}.
 */
public class BambuPrinterStore {

    private static final Logger logger = LoggerFactory.getLogger(BambuPrinterStore.class);

    private final NadiaPluginContext context;
    private final ObjectMapper objectMapper;
    private Map<String, BambuPrinterEntity> cache;

    public BambuPrinterStore(NadiaPluginContext context) {
        this.context = context;
        this.objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
    }

    private Path filePath() {
        Path dir = context != null
                ? context.getPluginDataDir(BambuPlugin.PLUGIN_ID)
                : Path.of(System.getProperty("java.io.tmpdir"), "nadia-bambu-printer");
        return dir.resolve("bambu_printers.json");
    }

    private synchronized Map<String, BambuPrinterEntity> load() {
        if (cache != null) return cache;
        cache = new LinkedHashMap<>();
        Path file = filePath();
        if (Files.exists(file)) {
            try {
                List<BambuPrinterEntity> loaded = objectMapper.readValue(file.toFile(), new TypeReference<>() {});
                for (BambuPrinterEntity e : loaded) {
                    if (e.getHostname() != null) cache.put(e.getHostname(), e);
                }
            } catch (Exception e) {
                logger.warn("[BambuPrinterStore] Failed to load bambu_printers.json: {}", e.getMessage());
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
            logger.error("[BambuPrinterStore] Failed to save bambu_printers.json", e);
        }
    }

    public synchronized List<BambuPrinterEntity> findAll() { return new ArrayList<>(load().values()); }
    public synchronized long count() { return load().size(); }
    public synchronized Optional<BambuPrinterEntity> findById(String ip) { return ip == null ? Optional.empty() : Optional.ofNullable(load().get(ip)); }
    public synchronized boolean existsById(String ip) { return ip != null && load().containsKey(ip); }
    public synchronized List<BambuPrinterEntity> findByIgnoredFalse() { return load().values().stream().filter(p -> !p.isIgnored()).toList(); }
    public synchronized List<BambuPrinterEntity> findByIgnoredTrue() { return load().values().stream().filter(BambuPrinterEntity::isIgnored).toList(); }

    public synchronized BambuPrinterEntity save(BambuPrinterEntity entity) {
        if (entity != null && entity.getHostname() != null) {
            load().put(entity.getHostname(), entity);
            persist();
        }
        return entity;
    }

    public synchronized void deleteById(String ip) {
        if (ip != null && load().remove(ip) != null) persist();
    }

    public synchronized void delete(BambuPrinterEntity entity) {
        if (entity != null) deleteById(entity.getHostname());
    }
}
