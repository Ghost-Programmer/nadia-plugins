package com.nadia.plugin.network.store;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.plugin.network.NetworkOpsPlugin;
import com.nadia.plugin.network.model.DirectSpringServerConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Thread-safe JSON-backed store persisting standalone {@link DirectSpringServerConfig} entries
 * under {@code ~/.nadia/plugins/data/network-ops-center/direct-spring-servers.json}.
 *
 * <p><b>Export/Import Compatibility:</b> Storing configuration inside
 * {@code context.getPluginDataDir("network-ops-center")} ensures automatic inclusion in Nadia's
 * {@code system-export} and {@code system-import} archives.</p>
 */
public class DirectSpringServerStore {

    /** SLF4J logger for direct server persistence diagnostics. */
    private static final Logger logger = LoggerFactory.getLogger(DirectSpringServerStore.class);

    /** Pretty-printing JSON mapper for persistence. */
    private final ObjectMapper mapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    /** Path to the persisted JSON file on disk. */
    private final Path storageFile;

    /** Thread-safe in-memory cache of direct server configurations in display order. */
    private final List<DirectSpringServerConfig> configs = new CopyOnWriteArrayList<>();

    /**
     * Constructs a {@code DirectSpringServerStore} and loads any previously saved direct servers.
     *
     * @param context optional host {@link NadiaPluginContext}
     */
    public DirectSpringServerStore(NadiaPluginContext context) {
        Path baseDir = (context != null && context.getPluginDataDir(NetworkOpsPlugin.PLUGIN_ID) != null)
                ? context.getPluginDataDir(NetworkOpsPlugin.PLUGIN_ID)
                : Path.of(System.getProperty("user.home"), ".nadia", "plugins", "data", NetworkOpsPlugin.PLUGIN_ID);
        this.storageFile = baseDir.resolve("direct-spring-servers.json");
        load();
    }

    /**
     * Returns an immutable snapshot of all configured direct Spring servers.
     *
     * @return list of {@link DirectSpringServerConfig}
     */
    public List<DirectSpringServerConfig> findAll() {
        return List.copyOf(configs);
    }

    /**
     * Looks up a direct server configuration by ID.
     *
     * @param id direct server ID
     * @return optional matching configuration
     */
    public Optional<DirectSpringServerConfig> findById(String id) {
        if (id == null || id.isBlank()) {
            return Optional.empty();
        }
        return configs.stream().filter(c -> id.equals(c.id())).findFirst();
    }

    /**
     * Adds or updates a direct server configuration and flushes to disk.
     *
     * @param config configuration to save
     * @return saved configuration
     */
    public synchronized DirectSpringServerConfig save(DirectSpringServerConfig config) {
        if (config == null) {
            throw new IllegalArgumentException("Direct server configuration must not be null");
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
     * Deletes a direct server configuration by ID and flushes to disk.
     *
     * @param id direct server ID to remove
     * @return {@code true} if removed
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
                List<DirectSpringServerConfig> loaded = mapper.readValue(
                        storageFile.toFile(), new TypeReference<>() {});
                if (loaded != null) {
                    configs.addAll(loaded);
                }
            }
        } catch (Exception ex) {
            logger.warn("[DirectSpringServerStore] Failed to load direct servers from {}: {}",
                    storageFile, ex.getMessage());
        }
    }

    /**
     * Writes the current configuration list to {@link #storageFile}.
     */
    private void persist() {
        try {
            Files.createDirectories(storageFile.getParent());
            mapper.writeValue(storageFile.toFile(), new ArrayList<>(configs));
        } catch (Exception ex) {
            logger.warn("[DirectSpringServerStore] Failed to persist direct servers to {}: {}",
                    storageFile, ex.getMessage());
        }
    }
}
