package com.nadia.plugin.network.store;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.nadia.app.plugin.api.NadiaPluginContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe JSON-backed store persisting user-assigned nicknames, trusted/known flags, and notes
 * for LAN devices discovered by {@code network-ops-center}.
 *
 * <p>Records are keyed by normalized MAC address when available, falling back to IP address.</p>
 */
public class NetworkDeviceMetadataStore {

    /** SLF4J logger for device metadata persistence diagnostics. */
    private static final Logger logger = LoggerFactory.getLogger(NetworkDeviceMetadataStore.class);

    /**
     * Immutable user metadata record for a LAN device.
     *
     * @param key      normalized MAC address or IP key
     * @param nickname user-assigned friendly name (blank to use discovered hostname)
     * @param trusted  {@code true} when the device is explicitly marked Known/Trusted
     * @param notes    optional operator notes
     */
    public record DeviceMetadata(String key, String nickname, boolean trusted, String notes) {}

    /** JSON serializer for persisting the metadata map. */
    private final ObjectMapper mapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    /** Path to the plugin-local {@code device-metadata.json} file. */
    private final Path storageFile;

    /** In-memory cache of device metadata keyed by normalized MAC or IP. */
    private final Map<String, DeviceMetadata> cache = new ConcurrentHashMap<>();

    /**
     * Constructs the metadata store and loads any previously saved device metadata from disk.
     *
     * @param context optional host plugin context for resolving plugin data directory
     */
    public NetworkDeviceMetadataStore(NadiaPluginContext context) {
        Path baseDir = (context != null && context.getPluginDataDir("network-ops-center") != null)
                ? context.getPluginDataDir("network-ops-center")
                : Path.of(System.getProperty("user.home"), ".nadia", "plugins", "data", "network-ops-center");
        this.storageFile = baseDir.resolve("device-metadata.json");
        load();
    }

    /**
     * Builds a canonical lookup key preferring normalized MAC address over IP address.
     *
     * @param mac device MAC address (nullable)
     * @param ip  device IP address (nullable)
     * @return normalized key string
     */
    public static String canonicalKey(String mac, String ip) {
        if (mac != null && !mac.isBlank() && !"Unknown".equalsIgnoreCase(mac.trim())) {
            return mac.trim().toUpperCase(Locale.ROOT).replace('-', ':');
        }
        return ip != null ? ip.trim() : "unknown";
    }

    /**
     * Retrieves saved metadata for the given MAC/IP device if present.
     *
     * @param mac device MAC address
     * @param ip  device IP address
     * @return optional {@link DeviceMetadata}
     */
    public Optional<DeviceMetadata> get(String mac, String ip) {
        String key = canonicalKey(mac, ip);
        DeviceMetadata meta = cache.get(key);
        if (meta == null && ip != null && !ip.isBlank()) {
            meta = cache.get(ip.trim());
        }
        return Optional.ofNullable(meta);
    }

    /**
     * Saves or updates metadata for a LAN device and flushes to disk.
     *
     * @param mac      device MAC address
     * @param ip       device IP address
     * @param nickname custom display nickname
     * @param trusted  whether the device is marked Known/Trusted
     * @param notes    optional operator notes
     * @return saved {@link DeviceMetadata}
     */
    public synchronized DeviceMetadata save(String mac, String ip, String nickname, boolean trusted, String notes) {
        String key = canonicalKey(mac, ip);
        DeviceMetadata meta = new DeviceMetadata(
                key,
                nickname != null ? nickname.trim() : "",
                trusted,
                notes != null ? notes.trim() : ""
        );
        cache.put(key, meta);
        persist();
        return meta;
    }

    /**
     * Loads persisted metadata from {@link #storageFile} if it exists.
     */
    private void load() {
        try {
            if (Files.exists(storageFile)) {
                Map<String, DeviceMetadata> loaded = mapper.readValue(
                        storageFile.toFile(), new TypeReference<>() {});
                if (loaded != null) {
                    cache.putAll(loaded);
                }
            }
        } catch (Exception ex) {
            logger.warn("[NetworkDeviceMetadataStore] Failed to load device metadata: {}", ex.getMessage());
        }
    }

    /**
     * Writes the current metadata map to {@link #storageFile}.
     */
    private void persist() {
        try {
            Files.createDirectories(storageFile.getParent());
            mapper.writeValue(storageFile.toFile(), cache);
        } catch (Exception ex) {
            logger.warn("[NetworkDeviceMetadataStore] Failed to persist device metadata: {}", ex.getMessage());
        }
    }
}
