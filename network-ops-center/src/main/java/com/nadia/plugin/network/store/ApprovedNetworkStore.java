package com.nadia.plugin.network.store;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.plugin.network.NetworkOpsPlugin;
import com.nadia.plugin.network.model.ApprovedNetworkEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Plugin-local JSON store replacing Spring Data JPA {@code ApprovedNetworkRepository}.
 */
public class ApprovedNetworkStore {

    private static final Logger logger = LoggerFactory.getLogger(ApprovedNetworkStore.class);

    private final NadiaPluginContext context;
    private final ObjectMapper objectMapper;
    private final AtomicLong idSeq = new AtomicLong(1);
    private List<ApprovedNetworkEntity> cache;

    public ApprovedNetworkStore(NadiaPluginContext context) {
        this.context = context;
        this.objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
    }

    private Path filePath() {
        Path dir = context != null
                ? context.getPluginDataDir(NetworkOpsPlugin.PLUGIN_ID)
                : Path.of(System.getProperty("java.io.tmpdir"), "nadia-network-ops");
        return dir.resolve("approved_networks.json");
    }

    private synchronized List<ApprovedNetworkEntity> load() {
        if (cache != null) return cache;
        cache = new ArrayList<>();
        Path file = filePath();
        if (Files.exists(file)) {
            try {
                List<ApprovedNetworkEntity> loaded = objectMapper.readValue(file.toFile(), new TypeReference<>() {});
                cache.addAll(loaded);
                long maxId = cache.stream().filter(e -> e.getId() != null).mapToLong(ApprovedNetworkEntity::getId).max().orElse(0);
                idSeq.set(maxId + 1);
            } catch (Exception e) {
                logger.warn("[ApprovedNetworkStore] Failed to load approved_networks.json: {}", e.getMessage());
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
            logger.error("[ApprovedNetworkStore] Failed to save approved_networks.json", e);
        }
    }

    public synchronized List<ApprovedNetworkEntity> findAll() {
        return new ArrayList<>(load());
    }

    public synchronized Optional<ApprovedNetworkEntity> findById(Long id) {
        if (id == null) return Optional.empty();
        return load().stream().filter(e -> id.equals(e.getId())).findFirst();
    }

    public synchronized Optional<ApprovedNetworkEntity> findBySubnet(String subnet) {
        if (subnet == null) return Optional.empty();
        return load().stream().filter(e -> subnet.equalsIgnoreCase(e.getSubnet())).findFirst();
    }

    public synchronized Optional<ApprovedNetworkEntity> findByGatewayMacIgnoreCase(String gatewayMac) {
        if (gatewayMac == null) return Optional.empty();
        return load().stream().filter(e -> gatewayMac.equalsIgnoreCase(e.getGatewayMac())).findFirst();
    }

    public synchronized List<ApprovedNetworkEntity> findByApprovedTrue() {
        return load().stream().filter(ApprovedNetworkEntity::isApproved).toList();
    }

    public synchronized boolean existsBySubnetAndApprovedTrue(String subnet) {
        return subnet != null && load().stream().anyMatch(e -> e.isApproved() && subnet.equalsIgnoreCase(e.getSubnet()));
    }

    public synchronized boolean existsByGatewayMacIgnoreCaseAndApprovedTrue(String gatewayMac) {
        return gatewayMac != null && load().stream().anyMatch(e -> e.isApproved() && gatewayMac.equalsIgnoreCase(e.getGatewayMac()));
    }

    public synchronized ApprovedNetworkEntity save(ApprovedNetworkEntity entity) {
        List<ApprovedNetworkEntity> list = load();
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

    public synchronized void deleteById(Long id) {
        if (id == null) return;
        if (load().removeIf(e -> id.equals(e.getId()))) {
            persist();
        }
    }

    public synchronized void delete(ApprovedNetworkEntity entity) {
        if (entity != null) deleteById(entity.getId());
    }
}
