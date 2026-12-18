package com.nadia.plugin.bambu.store;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.plugin.bambu.BambuPlugin;
import com.nadia.plugin.bambu.model.BambuErrorAnalysisEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Plugin-local JSON store replacing Spring Data JPA {@code BambuErrorAnalysisRepository}.
 */
public class BambuErrorAnalysisStore {

    private static final Logger logger = LoggerFactory.getLogger(BambuErrorAnalysisStore.class);
    private static final Comparator<BambuErrorAnalysisEntity> BY_LAST_DETECTED_DESC =
            Comparator.comparing((BambuErrorAnalysisEntity e) -> e.getLastDetectedAt() != null ? e.getLastDetectedAt() : Instant.EPOCH).reversed();

    private final NadiaPluginContext context;
    private final ObjectMapper objectMapper;
    private final AtomicLong idSeq = new AtomicLong(1);
    private List<BambuErrorAnalysisEntity> cache;

    public BambuErrorAnalysisStore(NadiaPluginContext context) {
        this.context = context;
        this.objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
    }

    private Path filePath() {
        Path dir = context != null
                ? context.getPluginDataDir(BambuPlugin.PLUGIN_ID)
                : Path.of(System.getProperty("java.io.tmpdir"), "nadia-bambu-printer");
        return dir.resolve("bambu_error_analyses.json");
    }

    private synchronized List<BambuErrorAnalysisEntity> load() {
        if (cache != null) return cache;
        cache = new ArrayList<>();
        Path file = filePath();
        if (Files.exists(file)) {
            try {
                List<BambuErrorAnalysisEntity> loaded = objectMapper.readValue(file.toFile(), new TypeReference<>() {});
                cache.addAll(loaded);
                long maxId = cache.stream().filter(e -> e.getId() != null).mapToLong(BambuErrorAnalysisEntity::getId).max().orElse(0);
                idSeq.set(maxId + 1);
            } catch (Exception e) {
                logger.warn("[BambuErrorAnalysisStore] Failed to load bambu_error_analyses.json: {}", e.getMessage());
            }
        }
        return cache;
    }

    private synchronized void persist() {
        try {
            Path file = filePath();
            Files.createDirectories(file.getParent());
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), load());
        } catch (Exception e) {
            logger.error("[BambuErrorAnalysisStore] Failed to save bambu_error_analyses.json", e);
        }
    }

    public synchronized Optional<BambuErrorAnalysisEntity> findFirstByPrinterIpAndErrorCodeOrderByLastDetectedAtDesc(String printerIp, String errorCode) {
        return load().stream()
                .filter(e -> printerIp != null && printerIp.equals(e.getPrinterIp()) && errorCode != null && errorCode.equals(e.getErrorCode()))
                .sorted(BY_LAST_DETECTED_DESC).findFirst();
    }

    public synchronized Optional<BambuErrorAnalysisEntity> findFirstByErrorCodeAndAnalysisResponseIsNotNullOrderByLastDetectedAtDesc(String errorCode) {
        return load().stream()
                .filter(e -> errorCode != null && errorCode.equals(e.getErrorCode()) && e.getAnalysisResponse() != null)
                .sorted(BY_LAST_DETECTED_DESC).findFirst();
    }

    public synchronized List<BambuErrorAnalysisEntity> findByPrinterIpOrderByLastDetectedAtDesc(String printerIp) {
        return load().stream()
                .filter(e -> printerIp != null && printerIp.equals(e.getPrinterIp()))
                .sorted(BY_LAST_DETECTED_DESC).toList();
    }

    public synchronized List<BambuErrorAnalysisEntity> findByResolvedFalseOrderByLastDetectedAtDesc() {
        return load().stream().filter(e -> !e.isResolved()).sorted(BY_LAST_DETECTED_DESC).toList();
    }

    public synchronized List<BambuErrorAnalysisEntity> findByPrinterIpAndResolvedFalse(String printerIp) {
        return load().stream().filter(e -> printerIp != null && printerIp.equals(e.getPrinterIp()) && !e.isResolved()).toList();
    }

    public synchronized List<BambuErrorAnalysisEntity> findAllByOrderByLastDetectedAtDesc() {
        return load().stream().sorted(BY_LAST_DETECTED_DESC).toList();
    }

    public synchronized long countByPrinterIpAndResolvedFalse(String printerIp) {
        return load().stream().filter(e -> printerIp != null && printerIp.equals(e.getPrinterIp()) && !e.isResolved()).count();
    }

    public synchronized BambuErrorAnalysisEntity save(BambuErrorAnalysisEntity entity) {
        List<BambuErrorAnalysisEntity> list = load();
        if (entity.getId() == null) {
            entity.setId(idSeq.getAndIncrement());
            list.add(entity);
        } else {
            list.removeIf(e -> entity.getId().equals(e.getId()));
            list.add(entity);
        }
        persist();
        return entity;
    }

    public synchronized List<BambuErrorAnalysisEntity> saveAll(Iterable<BambuErrorAnalysisEntity> entities) {
        List<BambuErrorAnalysisEntity> out = new ArrayList<>();
        for (BambuErrorAnalysisEntity e : entities) {
            out.add(save(e));
        }
        return out;
    }
}
