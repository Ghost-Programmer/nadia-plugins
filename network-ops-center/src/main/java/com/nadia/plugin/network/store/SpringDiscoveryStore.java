package com.nadia.plugin.network.store;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.plugin.network.NetworkOpsPlugin;
import com.nadia.plugin.network.model.SpringDiscoveryServerConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Thread-safe JSON-backed store persisting configured {@link SpringDiscoveryServerConfig} entries
 * under {@code ~/.nadia/plugins/data/network-ops-center/spring-discovery-servers.json}.
 *
 * <p><b>Export/Import Compatibility:</b> Storing configuration inside
 * {@code context.getPluginDataDir("network-ops-center")} ensures automatic inclusion in Nadia's
 * {@code system-export} and {@code system-import} archives.</p>
 */
public class SpringDiscoveryStore {

    /** SLF4J logger for persistence diagnostics. */
    private static final Logger logger = LoggerFactory.getLogger(SpringDiscoveryStore.class);

    /** Pretty-printing JSON mapper for configuration persistence. */
    private final ObjectMapper mapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    /** Path to the persisted JSON file on disk. */
    private final Path storageFile;

    /** Thread-safe in-memory cache of discovery server configurations in display order. */
    private final List<SpringDiscoveryServerConfig> configs = new CopyOnWriteArrayList<>();

    /**
     * Constructs a {@code SpringDiscoveryStore} and loads any previously saved discovery servers.
     *
     * @param context optional host {@link NadiaPluginContext} for resolving the plugin data directory
     */
    public SpringDiscoveryStore(NadiaPluginContext context) {
        Path baseDir = (context != null && context.getPluginDataDir(NetworkOpsPlugin.PLUGIN_ID) != null)
                ? context.getPluginDataDir(NetworkOpsPlugin.PLUGIN_ID)
                : Path.of(System.getProperty("user.home"), ".nadia", "plugins", "data", NetworkOpsPlugin.PLUGIN_ID);
        this.storageFile = baseDir.resolve("spring-discovery-servers.json");
        load();
    }

    /**
     * Returns an immutable snapshot of all configured Spring discovery servers.
     *
     * @return list of {@link SpringDiscoveryServerConfig}
     */
    public List<SpringDiscoveryServerConfig> findAll() {
        return List.copyOf(configs);
    }

    /**
     * Looks up a discovery server configuration by its unique ID.
     *
     * @param id discovery server ID
     * @return optional matching configuration
     */
    public Optional<SpringDiscoveryServerConfig> findById(String id) {
        if (id == null || id.isBlank()) {
            return Optional.empty();
        }
        return configs.stream().filter(c -> id.equals(c.id())).findFirst();
    }

    /**
     * Adds or updates a discovery server configuration and persists the updated list to disk.
     *
     * @param config discovery server configuration to save
     * @return the saved configuration
     */
    public synchronized SpringDiscoveryServerConfig save(SpringDiscoveryServerConfig config) {
        if (config == null) {
            throw new IllegalArgumentException("Discovery server configuration must not be null");
        }
        int existingIdx = -1;
        for (int i = 0; i < configs.size(); i++) {
            if (configs.get(i).id().equals(config.id())) {
                existingIdx = i;
                break;
            }
        }
        if (existingIdx >= 0) {
            configs.set(existingIdx, config);
        } else {
            configs.add(config);
        }
        persist();
        return config;
    }

    /**
     * Deletes a discovery server configuration by ID and persists the change to disk.
     *
     * @param id discovery server ID to remove
     * @return {@code true} if a matching configuration was removed
     */
    public synchronized boolean delete(String id) {
        if (id == null || id.isBlank()) {
            return false;
        }
        boolean removed = configs.removeIf(c -> id.equals(c.id()));
        if (removed) {
            persist();
        }
        return removed;
    }

    /**
     * Loads saved configurations from {@link #storageFile} if present.
     */
    private void load() {
        try {
            if (Files.exists(storageFile)) {
                List<SpringDiscoveryServerConfig> loaded = mapper.readValue(
                        storageFile.toFile(), new TypeReference<>() {});
                if (loaded != null) {
                    configs.addAll(loaded);
                }
            }
        } catch (Exception ex) {
            logger.warn("[SpringDiscoveryStore] Failed to load discovery servers from {}: {}",
                    storageFile, ex.getMessage());
        }
    }

    /**
     * Flushes the current configuration list to {@link #storageFile}.
     */
    private void persist() {
        try {
            Files.createDirectories(storageFile.getParent());
            mapper.writeValue(storageFile.toFile(), new ArrayList<>(configs));
        } catch (Exception ex) {
            logger.warn("[SpringDiscoveryStore] Failed to persist discovery servers to {}: {}",
                    storageFile, ex.getMessage());
        }
    }
}
