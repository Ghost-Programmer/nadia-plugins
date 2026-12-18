package com.nadia.plugin.bambu.service;

import com.nadia.app.plugin.api.NadiaPluginContext;

import com.nadia.plugin.bambu.model.BambuPrinterEntity;
import com.nadia.plugin.bambu.store.BambuPrinterStore;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import pl.grzeslowski.jbambuapi.camera.ASeriesCamera;
import pl.grzeslowski.jbambuapi.camera.CameraConfig;
import pl.grzeslowski.jbambuapi.camera.PSeriesCamera;
import pl.grzeslowski.jbambuapi.camera.TlsCamera;
import pl.grzeslowski.jbambuapi.mqtt.PrinterClient;
import pl.grzeslowski.jbambuapi.mqtt.PrinterClientConfig;
import pl.grzeslowski.jbambuapi.mqtt.PrinterWatcher;
import pl.grzeslowski.jbambuapi.mqtt.Report;

import java.io.File;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Service managing Bambu Lab 3D printer fleet discovery, MQTT telemetry, HMS error alerting,
 * and printer control (print jobs, lighting, camera streaming).
 * <p>
 * Supports local SSDP/UDP broadcast discovery, persistent database/JSON configuration,
 * background telemetry monitoring via {@code JBambuAPI}, and real-time HMS alert event dispatching.
 * Active MQTT clients, watchers, latest telemetry reports, and failure backoff timestamps are
 * maintained in concurrent per-printer maps with per-IP connection locks; all open MQTT resources
 * are closed on bean destruction via {@link #closeAllConnections()}.
 * </p>
 */
public class BambuServiceImpl implements BambuService {
    /**
     * Logger for Bambu service discovery, MQTT connection lifecycle, telemetry, and error alerting.
     */
    private static final Logger logger = LoggerFactory.getLogger(BambuService.class);

    /**
     * Legacy JSON file location used for standalone printer config fallback and one-time DB migration.
     */
    private static final File CONFIG_FILE = new File(System.getProperty("user.home"), ".nadia/plugins/data/bambu-printer/bambu_config.json");

    /**
     * Jackson object mapper used for config file serialization and converting nested AMS report structures.
     */
    private final ObjectMapper objectMapper;

    /**
     * Optional Spring event publisher for dispatching {@link BambuHmsAlertEvent} and {@link StaffArrayEvent}.
     */
    private final NadiaPluginContext pluginContext;

    /**
     * Optional JPA repository for persisting printer configurations; falls back to {@link #CONFIG_FILE} if {@code null}.
     */
    private final BambuPrinterStore repository;

    /**
     * Active TLS MQTT {@link PrinterClient} connections keyed by trimmed printer IP/hostname.
     */
    private final Map<String, PrinterClient> activeClients = new ConcurrentHashMap<>();

    /**
     * Active {@link PrinterWatcher} instances attached to connected MQTT clients, keyed by printer IP/hostname.
     */
    private final Map<String, PrinterWatcher> activeWatchers = new ConcurrentHashMap<>();

    /**
     * Most recent full telemetry {@link Report} received for each connected printer IP/hostname.
     */
    private final Map<String, Report> latestReports = new ConcurrentHashMap<>();

    /**
     * In-memory simulated HMS hardware alerts injected for diagnostics/testing, keyed by printer IP.
     */
    private final Map<String, List<Map<String, Object>>> simulatedHmsAlerts = new ConcurrentHashMap<>();

    /**
     * Deduplication set of already-dispatched alerts formatted as {@code "<ip>:<code_or_thermal_key>"}.
     */
    private final Set<String> reportedHmsErrors = ConcurrentHashMap.newKeySet();

    /**
     * Last observed uppercase {@code gcode_state} (e.g., {@code RUNNING}, {@code IDLE}) per printer IP for transition detection.
     */
    private final Map<String, String> lastKnownStates = new ConcurrentHashMap<>();

    /**
     * Epoch millisecond timestamp of the most recent failed reachability or connect attempt per printer IP for backoff.
     */
    private final Map<String, Long> lastFailedConnectAt = new ConcurrentHashMap<>();

    /**
     * Per-printer monitor objects synchronizing concurrent MQTT client initialization attempts.
     */
    private final Map<String, Object> clientConnectLocks = new ConcurrentHashMap<>();

    /**
     * Optional service for persisting and tracking resolution of decoded HMS errors.
     */
    private final BambuErrorAnalysisService errorAnalysisService;

    /**
     * Optional network scanner used to enforce zero-trust subnet approval checks before printer communication.
     */
        /**
     * Optional repository of approved /24 subnets used as fallback when {@link #networkScannerService} is unavailable.
     */
        /**
     * Default constructor initializing with default dependencies.
     */
    public BambuServiceImpl() { this(null, null, null); }
    public BambuServiceImpl(ObjectMapper objectMapper) { this(null, null, null); }
    public BambuServiceImpl(BambuPrinterStore bambuPrinterRepository, BambuErrorAnalysisService errorAnalysisService, NadiaPluginContext pluginContext) {
        this.repository = bambuPrinterRepository;
        this.objectMapper = new ObjectMapper();
        this.pluginContext = pluginContext;
        this.errorAnalysisService = errorAnalysisService;
    }
    @Override public BambuErrorAnalysisService getErrorAnalysisService() { return errorAnalysisService; }
    @Override public boolean isNetworkApprovedFor(String ip) { return true; }
    public void disconnectAll() { try { for (var c : activeClients.values()) { try { c.close(); } catch (Exception ignored) {} } activeClients.clear(); } catch (Exception ignored) {} }

    // =========================================================================
    // Configuration Persistence
    // =========================================================================

    /**
     * Loads the legacy JSON configuration file if present.
     *
     * @return map of hostnames to configuration property maps
     */
    @Override
    public synchronized Map<String, Map<String, String>> loadConfig() {
        if (CONFIG_FILE.exists()) {
            try {
                return objectMapper.readValue(CONFIG_FILE, new TypeReference<Map<String, Map<String, String>>>() {});
            } catch (Exception e) {
                logger.warn("[BambuService] Error loading config from {}: {}", CONFIG_FILE.getPath(), e.getMessage());
            }
        }
        return new HashMap<>();
    }

    /**
     * Persists the given configuration map into the legacy JSON configuration file.
     *
     * @param config the configuration map to persist
     */
    @Override
    public synchronized void saveConfig(Map<String, Map<String, String>> config) {
        try {
            // Ensure session directory exists before writing JSON configuration
            File parent = CONFIG_FILE.getParentFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(CONFIG_FILE, config);
        } catch (Exception e) {
            logger.error("[BambuService] Error saving config to {}: {}", CONFIG_FILE.getPath(), e.getMessage());
        }
    }

    /**
     * Guard flag ensuring legacy {@code bambu_config.json} migration runs at most once per service lifecycle.
     */
    private boolean legacyConfigMigrated = false;

    /**
     * Performs a one-time migration of printer entries from the legacy {@link #CONFIG_FILE} JSON file
     * into the database repository when the repository is present and currently empty.
     */
    private synchronized void migrateLegacyConfigFileIfPresent() {
        if (legacyConfigMigrated || repository == null) {
            return;
        }
        // Mark attempted immediately so repeated errors do not re-trigger on every lookup
        legacyConfigMigrated = true;
        if (!CONFIG_FILE.exists()) {
            return;
        }
        try {
            // Only import legacy entries into an empty database to avoid overwriting newer DB edits
            if (repository.count() == 0) {
                Map<String, Map<String, String>> config = loadConfig();
                if (!config.isEmpty()) {
                    for (Map.Entry<String, Map<String, String>> entry : config.entrySet()) {
                        String host = entry.getKey();
                        Map<String, String> info = entry.getValue();
                        BambuPrinterEntity entity = new BambuPrinterEntity();
                        entity.setHostname(info.getOrDefault("hostname", host));
                        entity.setName(info.getOrDefault("name", info.getOrDefault("model", host)));
                        entity.setSerial(info.getOrDefault("serial", ""));
                        entity.setAccessCode(info.getOrDefault("access_code", ""));
                        entity.setModel(info.getOrDefault("model", "Bambu Lab Printer"));
                        entity.setNote(info.getOrDefault("note", ""));
                        entity.setIgnored(Boolean.parseBoolean(info.getOrDefault("ignored", "false")));
                        repository.save(entity);
                    }
                    logger.info("[BambuService] Migrated {} printer configurations from legacy JSON file into database.", config.size());
                }
            }
        } catch (Exception e) {
            logger.warn("[BambuService] Failed to migrate legacy config: {}", e.getMessage());
        }
    }

    /**
     * Retrieves all configured printers sorted alphabetically by name.
     *
     * @return list of configured printer entities
     */
    @Override
    public List<BambuPrinterEntity> getAllConfiguredPrinters() {
        if (repository != null) {
            migrateLegacyConfigFileIfPresent();
            List<BambuPrinterEntity> list = new ArrayList<>(repository.findAll());
            list.sort((a, b) -> String.CASE_INSENSITIVE_ORDER.compare(
                    a.getName() != null ? a.getName() : "",
                    b.getName() != null ? b.getName() : ""
            ));
            return list;
        }
        // Standalone fallback when JPA repository is absent: reconstruct entities from JSON config
        Map<String, Map<String, String>> config = loadConfig();
        List<BambuPrinterEntity> list = new ArrayList<>();
        for (Map.Entry<String, Map<String, String>> entry : config.entrySet()) {
            String host = entry.getKey();
            Map<String, String> info = entry.getValue();
            BambuPrinterEntity entity = new BambuPrinterEntity();
            entity.setHostname(info.getOrDefault("hostname", host));
            entity.setName(info.getOrDefault("name", info.getOrDefault("model", host)));
            entity.setSerial(info.getOrDefault("serial", ""));
            entity.setAccessCode(info.getOrDefault("access_code", ""));
            entity.setModel(info.getOrDefault("model", "Bambu Lab Printer"));
            entity.setNote(info.getOrDefault("note", ""));
            entity.setIgnored(Boolean.parseBoolean(info.getOrDefault("ignored", "false")));
            list.add(entity);
        }
        list.sort((a, b) -> String.CASE_INSENSITIVE_ORDER.compare(
                a.getName() != null ? a.getName() : "",
                b.getName() != null ? b.getName() : ""
        ));
        return list;
    }

    /**
     * Finds a printer entity matching the given hostname, IP, or serial number.
     *
     * @param hostOrIp the hostname, IP address, or serial number
     * @return optional containing the printer entity if found
     */
    @Override
    public Optional<BambuPrinterEntity> getPrinter(String hostOrIp) {
        if (hostOrIp == null || hostOrIp.isBlank()) {
            return Optional.empty();
        }
        String key = hostOrIp.trim();
        if (repository != null) {
            migrateLegacyConfigFileIfPresent();
            Optional<BambuPrinterEntity> entity = repository.findById(key);
            if (entity.isPresent()) {
                return entity;
            }
            // Fall back to case-insensitive hostname or serial scan when primary key lookup misses
            for (BambuPrinterEntity p : repository.findAll()) {
                if ((p.getHostname() != null && p.getHostname().equalsIgnoreCase(key))
                        || (p.getSerial() != null && p.getSerial().equalsIgnoreCase(key))) {
                    return Optional.of(p);
                }
            }
            return Optional.empty();
        }
        Map<String, Map<String, String>> config = loadConfig();
        Map<String, String> info = config.get(key);
        if (info == null) {
            for (Map.Entry<String, Map<String, String>> entry : config.entrySet()) {
                String host = entry.getValue().get("hostname");
                String serial = entry.getValue().get("serial");
                if ((host != null && host.equalsIgnoreCase(key))
                        || (serial != null && serial.equalsIgnoreCase(key))) {
                    info = entry.getValue();
                    break;
                }
            }
        }
        if (info != null) {
            BambuPrinterEntity entity = new BambuPrinterEntity();
            entity.setHostname(info.getOrDefault("hostname", key));
            entity.setName(info.getOrDefault("name", info.getOrDefault("model", key)));
            entity.setSerial(info.getOrDefault("serial", ""));
            entity.setAccessCode(info.getOrDefault("access_code", ""));
            entity.setModel(info.getOrDefault("model", "Bambu Lab Printer"));
            entity.setNote(info.getOrDefault("note", ""));
            entity.setIgnored(Boolean.parseBoolean(info.getOrDefault("ignored", "false")));
            return Optional.of(entity);
        }
        return Optional.empty();
    }

    /**
     * Checks if a printer identified by host or IP is marked as ignored.
     *
     * @param hostOrIp the hostname or IP address
     * @return true if ignored, false otherwise
     */
    @Override
    public boolean isPrinterIgnored(String hostOrIp) {
        if (hostOrIp == null || hostOrIp.isBlank()) {
            return false;
        }
        return getPrinter(hostOrIp).map(BambuPrinterEntity::isIgnored).orElse(false);
    }

    /**
     * Sets the ignored status for a printer identified by host or IP.
     *
     * @param hostOrIp the hostname or IP address
     * @param ignored  whether the printer should be ignored
     * @return map with execution result status
     */
    @Override
    public synchronized Map<String, Object> setPrinterIgnored(String hostOrIp, boolean ignored) {
        if (hostOrIp == null || hostOrIp.isBlank()) {
            return Map.of("success", false, "error", "Hostname is required");
        }
        String key = hostOrIp.trim();
        Optional<BambuPrinterEntity> existing = getPrinter(key);
        // Create a minimal placeholder record if ignoring/unignoring an unconfigured printer
        BambuPrinterEntity entity = existing.orElseGet(() -> {
            BambuPrinterEntity newEntity = new BambuPrinterEntity();
            newEntity.setHostname(key);
            newEntity.setName(key);
            newEntity.setModel("Bambu Lab Printer");
            return newEntity;
        });
        entity.setIgnored(ignored);
        savePrinter(entity);
        if (ignored) {
            // Actively drop any live MQTT session when a printer is muted/ignored
            disconnectPrinter(key);
        }
        logger.info("[BambuService] Set ignored={} for Bambu printer {}", ignored, key);
        notifyConfigChangeListeners();
        return Map.of(
                "success", true,
                "ip", key,
                "ignored", ignored,
                "message", "Printer " + key + (ignored ? " is now ignored" : " is no longer ignored")
        );
    }

    /**
     * Marks a printer as ignored.
     *
     * @param hostOrIp the hostname or IP address
     * @return map with execution result status
     */
    @Override
    public synchronized Map<String, Object> ignorePrinter(String hostOrIp) {
        return setPrinterIgnored(hostOrIp, true);
    }

    /**
     * Unmarks a printer from being ignored.
     *
     * @param hostOrIp the hostname or IP address
     * @return map with execution result status
     */
    @Override
    public synchronized Map<String, Object> unignorePrinter(String hostOrIp) {
        return setPrinterIgnored(hostOrIp, false);
    }

    /**
     * Thread-safe list of callbacks invoked whenever printer configuration state changes.
     */
    private final List<Runnable> configChangeListeners = new java.util.concurrent.CopyOnWriteArrayList<>();

    /**
     * Registers a listener to be notified when printer configuration changes.
     *
     * @param listener the runnable callback
     */
    @Override
    public void addConfigChangeListener(Runnable listener) {
        if (listener != null) {
            configChangeListeners.add(listener);
        }
    }

    /**
     * Unregisters a configuration change listener.
     *
     * @param listener the runnable callback
     */
    @Override
    public void removeConfigChangeListener(Runnable listener) {
        if (listener != null) {
            configChangeListeners.remove(listener);
        }
    }

    /**
     * Invokes all registered configuration change listeners, isolating exceptions per listener.
     */
    private void notifyConfigChangeListeners() {
        for (Runnable listener : configChangeListeners) {
            try {
                // Isolate listener failures so remaining subscribers still receive notifications
                listener.run();
            } catch (Exception e) {
                logger.error("[BambuService] Error invoking config change listener: {}", e.getMessage());
            }
        }
    }

    /**
     * Saves or updates a printer entity and clears any cached client connection.
     *
     * @param entity the printer entity to save
     */
    @Override
    public synchronized void savePrinter(BambuPrinterEntity entity) {
        if (entity == null || entity.getHostname() == null || entity.getHostname().isBlank()) return;
        String host = entity.getHostname().trim();
        entity.setHostname(host);
        if (entity.getName() != null) entity.setName(entity.getName().trim());
        if (entity.getSerial() != null) entity.setSerial(entity.getSerial().trim());
        if (entity.getAccessCode() != null) entity.setAccessCode(entity.getAccessCode().trim());
        if (entity.getModel() != null) entity.setModel(entity.getModel().trim());
        if (entity.getNote() != null) entity.setNote(entity.getNote().trim());

        if (repository != null) {
            repository.save(entity);
        } else {
            Map<String, Map<String, String>> config = loadConfig();
            Map<String, String> info = config.computeIfAbsent(host, k -> new HashMap<>());
            info.put("hostname", host);
            if (entity.getName() != null) info.put("name", entity.getName());
            if (entity.getSerial() != null) info.put("serial", entity.getSerial());
            if (entity.getAccessCode() != null) info.put("access_code", entity.getAccessCode());
            if (entity.getModel() != null) info.put("model", entity.getModel());
            if (entity.getNote() != null) info.put("note", entity.getNote());
            info.put("ignored", String.valueOf(entity.isIgnored()));
            saveConfig(config);
        }

        // Disconnect cached client and clear offline backoff so next access uses updated config
        disconnectPrinter(host);
        clearOfflineBackoff(host);
        logger.info("[BambuService] Saved printer configuration for {}: model={}, SN={}, ignored={}", host, entity.getModel(), entity.getSerial(), entity.isIgnored());
        notifyConfigChangeListeners();
    }

    /**
     * Deletes a printer configuration by hostname or IP address.
     *
     * @param hostOrIp the hostname or IP address
     * @return map with deletion results
     */
    @Override
    public synchronized Map<String, Object> deletePrinter(String hostOrIp) {
        if (hostOrIp == null || hostOrIp.isBlank()) {
            return Map.of("success", false, "error", "Hostname is required");
        }
        String key = hostOrIp.trim();
        boolean deleted = false;
        if (repository != null) {
            if (repository.existsById(key)) {
                repository.deleteById(key);
                deleted = true;
            }
        } else {
            Map<String, Map<String, String>> config = loadConfig();
            Map<String, String> removed = config.remove(key);
            saveConfig(config);
            deleted = removed != null;
        }
        disconnectPrinter(key);
        clearOfflineBackoff(key);
        logger.info("[BambuService] Deleted printer configuration for {}", key);
        notifyConfigChangeListeners();
        return Map.of(
                "success", true,
                "message", "Deleted printer " + key,
                "deleted", deleted
        );
    }

    /**
     * Tests TLS MQTT connectivity to a Bambu Lab printer without saving the configuration.
     *
     * @param hostname   the printer IP or hostname
     * @param serial     the printer serial number
     * @param accessCode the LAN access code
     * @return map indicating success or failure message
     */
    @Override
    public Map<String, Object> testConnection(String hostname, String serial, String accessCode) {
        if (hostname == null || hostname.isBlank()) {
            return Map.of("success", false, "error", "Hostname or IP address is required.");
        }
        if (serial == null || serial.isBlank()) {
            return Map.of("success", false, "error", "Serial number is required.");
        }
        if (accessCode == null || accessCode.isBlank()) {
            return Map.of("success", false, "error", "Access code is required.");
        }

        String cleanHost = hostname.trim();
        // Enforce zero-trust network approval before probing or connecting
        if (!isNetworkApprovedFor(cleanHost)) {
            logger.warn("[BambuService] Connection test blocked for {}: network is not approved.", cleanHost);
            return Map.of(
                    "success", false,
                    "error", "Network is not approved for Bambu printer at " + cleanHost + ". Please approve the network first."
            );
        }

        // Fast TCP pre-check avoids waiting for the full MQTT TLS handshake timeout on offline hosts
        if (!isPrinterReachable(cleanHost, DEFAULT_MQTT_PORT, 1500)) {
            logger.warn("[BambuService] Connection test failed for {}: TCP port {} is unreachable.", cleanHost, DEFAULT_MQTT_PORT);
            return Map.of(
                    "success", false,
                    "error", "Could not reach Bambu printer at " + cleanHost + ":" + DEFAULT_MQTT_PORT + " (printer is offline or unreachable)."
            );
        }

        PrinterClient testClient = null;
        try {
            logger.info("[BambuService] Testing connection to {}:8883 (SN: {})...", cleanHost, serial);
            PrinterClientConfig defaultCfg = PrinterClientConfig.buildDefault(cleanHost, serial.trim(), accessCode.trim().toCharArray());
            // Disable automatic reconnect on ephemeral probe clients
            PrinterClientConfig clientConfig = new PrinterClientConfig(
                    defaultCfg.uri(),
                    defaultCfg.clientId(),
                    defaultCfg.username(),
                    defaultCfg.serial(),
                    defaultCfg.accessCode(),
                    DEFAULT_MQTT_CONNECT_TIMEOUT_SECONDS,
                    defaultCfg.keepAliveInterval(),
                    false
            );
            testClient = new PrinterClient(clientConfig);
            testClient.connect();

            if (testClient.isConnected()) {
                clearOfflineBackoff(cleanHost);
                logger.info("[BambuService] Connection test successful for {}", cleanHost);
                return Map.of(
                        "success", true,
                        "message", "Successfully connected to Bambu printer at " + cleanHost + ":8883"
                );
            } else {
                return Map.of(
                        "success", false,
                        "error", "Could not establish TLS connection to " + cleanHost + ":8883. Check hostname and port."
                );
            }
        } catch (Exception e) {
            logger.warn("[BambuService] Connection test failed for {}: {}", cleanHost, e.getMessage());
            return Map.of(
                    "success", false,
                    "error", "Connection failed: " + (e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName())
            );
        } finally {
            // Always close the temporary probe client so no background socket leaks
            if (testClient != null) {
                try {
                    testClient.close();
                } catch (Exception ignored) {}
            }
        }
    }

    /**
     * Configures and persists printer settings.
     *
     * @param ip         the printer IP address
     * @param accessCode the LAN access code
     * @param serial     the serial number
     * @param model      the printer model name
     * @return map with configuration result
     */
    @Override
    public Map<String, Object> configurePrinter(String ip, String accessCode, String serial, String model) {
        BambuPrinterEntity entity = new BambuPrinterEntity(model, ip, serial, accessCode, model, "");
        savePrinter(entity);
        return Map.of(
                "success", true,
                "message", "Saved configuration for Bambu printer " + ip,
                "ip", ip
        );
    }

    // =========================================================================
    // Native UDP Broadcast / SSDP Discovery
    // =========================================================================

    /**
     * Performs UDP multicast SSDP discovery across the local subnet to detect Bambu Lab printers,
     * merging discovered devices with existing configured printers.
     *
     * @return list of discovered/configured printer maps
     */
    @Override
    public List<Map<String, Object>> discoverPrinters() {
        List<Map<String, Object>> discovered = new ArrayList<>();
        List<BambuPrinterEntity> configuredPrinters = getAllConfiguredPrinters();

        // If current network is unapproved, do not send UDP SSDP broadcast
        if (!isNetworkApprovedFor(null)) {
            logger.info("[BambuService] Current network is not approved. Skipping SSDP printer discovery.");
            for (com.nadia.plugin.bambu.model.BambuPrinterEntity p : configuredPrinters) {
                if (!p.isIgnored()) {
                    Map<String, Object> printer = new HashMap<>();
                    printer.put("ip", p.getHostname());
                    printer.put("model", p.getModel() != null && !p.getModel().isBlank() ? p.getModel() : "Bambu 3D Printer");
                    printer.put("serial", p.getSerial() != null && !p.getSerial().isBlank() ? p.getSerial() : "Unknown");
                    printer.put("status", "unapproved_network");
                    discovered.add(printer);
                }
            }
            return discovered;
        }

        // 1. Native UDP SSDP Discovery on local subnet (skip when disabled for fast test runs)
        if (!Boolean.getBoolean("nadia.bambu.skip-ssdp-discovery")) {
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setBroadcast(true);
            socket.setSoTimeout(300);

            String ssdpMsg = "M-SEARCH * HTTP/1.1\r\n" +
                    "HOST: 239.255.255.250:1900\r\n" +
                    "MAN: \"ssdp:discover\"\r\n" +
                    "MX: 1\r\n" +
                    "ST: urn:bambulab-com:device:3dprinter:1\r\n\r\n";
            byte[] sendData = ssdpMsg.getBytes();

            // Probe both standard SSDP (1900) and Bambu's proprietary discovery port (2021) via multicast and broadcast
            for (int port : new int[]{1900, 2021}) {
                try {
                    DatagramPacket packet1 = new DatagramPacket(sendData, sendData.length, InetAddress.getByName("239.255.255.250"), port);
                    socket.send(packet1);
                    DatagramPacket packet2 = new DatagramPacket(sendData, sendData.length, InetAddress.getByName("255.255.255.255"), port);
                    socket.send(packet2);
                } catch (Exception ignored) {}
            }

            long startTime = System.currentTimeMillis();
            byte[] recvBuf = new byte[2048];
            // Collect UDP responses within a bounded 350ms discovery window
            while (System.currentTimeMillis() - startTime < 350) {
                try {
                    DatagramPacket recvPacket = new DatagramPacket(recvBuf, recvBuf.length);
                    socket.receive(recvPacket);
                    String ip = recvPacket.getAddress().getHostAddress();
                    if (isPrinterIgnored(ip)) {
                        continue;
                    }
                    String text = new String(recvPacket.getData(), 0, recvPacket.getLength());

                    String devName = "Bambu 3D Printer";
                    String devModel = "Bambu Lab Printer";
                    String devSerial = "Unknown";

                    // Parse Bambu SSDP response headers for device name, model, and serial/USN
                    for (String line : text.split("\r?\n")) {
                        String upper = line.toUpperCase();
                        if (upper.startsWith("DEVNAME:")) {
                            devName = line.substring(line.indexOf(':') + 1).trim();
                        } else if (upper.startsWith("DEVMODEL:")) {
                            devModel = line.substring(line.indexOf(':') + 1).trim();
                        } else if (upper.startsWith("DEVSERIAL:") || upper.startsWith("USN:")) {
                            devSerial = line.substring(line.indexOf(':') + 1).trim();
                        }
                    }

                    // Also skip if the printer was ignored by serial number rather than IP
                    if (isPrinterIgnored(devSerial)) {
                        continue;
                    }

                    if (discovered.stream().noneMatch(d -> ip.equals(d.get("ip")))) {
                        Map<String, Object> printer = new HashMap<>();
                        printer.put("ip", ip);
                        printer.put("model", !"Bambu Lab Printer".equals(devModel) ? devModel : devName);
                        printer.put("serial", devSerial);
                        printer.put("status", "online");
                        discovered.add(printer);
                    }
                } catch (SocketTimeoutException e) {
                    break;
                } catch (Exception e) {
                    break;
                }
            }
        } catch (Exception e) {
            logger.debug("[BambuService] UDP Discovery scan exception: {}", e.getMessage());
        }
        }

        // 2. Add configured printers (excluding ignored)
        for (com.nadia.plugin.bambu.model.BambuPrinterEntity p : configuredPrinters) {
            if (p.isIgnored()) {
                continue;
            }
            String ip = p.getHostname();
            if (discovered.stream().noneMatch(d -> ip.equals(d.get("ip")))) {
                Map<String, Object> printer = new HashMap<>();
                printer.put("ip", ip);
                printer.put("model", p.getModel() != null && !p.getModel().isBlank() ? p.getModel() : "Bambu 3D Printer");
                printer.put("serial", p.getSerial() != null && !p.getSerial().isBlank() ? p.getSerial() : "Unknown");
                printer.put("status", !isNetworkApprovedFor(ip) ? "unapproved_network" : "configured");
                discovered.add(printer);
            }
        }

        return discovered;
    }

    // =========================================================================
    // JBambuAPI Connection Management & Reachability Pre-Checks
    // =========================================================================

    /**
     * Performs a fast TCP socket connection check to verify whether a printer port is reachable
     * before initiating blocking TLS/MQTT or TLS camera handshakes.
     *
     * @param ip        the target printer IPv4 address or hostname
     * @param port      the TCP port to probe (e.g. {@code 8883} for MQTT or {@code 6000} for TLS camera)
     * @param timeoutMs connection timeout in milliseconds
     * @return {@code true} if the TCP port accepted a connection within {@code timeoutMs}, {@code false} otherwise
     */
    public static boolean isTcpPortReachable(String ip, int port, int timeoutMs) {
        if (ip == null || ip.isBlank() || port <= 0) {
            return false;
        }
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(ip.trim(), port), Math.max(100, timeoutMs));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Checks whether the specified printer IP and TCP port are reachable within the given timeout.
     *
     * @param ip        the printer IP address or hostname
     * @param port      the TCP port to probe
     * @param timeoutMs timeout in milliseconds
     * @return {@code true} if reachable, {@code false} if offline or unreachable
     */
    @Override
    public boolean isPrinterReachable(String ip, int port, int timeoutMs) {
        return isTcpPortReachable(ip, port, timeoutMs);
    }

    /**
     * Checks whether the specified printer's MQTT service (port {@code 8883}) is reachable on the network.
     *
     * @param ip the printer IP address or hostname
     * @return {@code true} if port 8883 is reachable within {@link #DEFAULT_REACHABILITY_TIMEOUT_MS}
     */
    @Override
    public boolean isPrinterReachable(String ip) {
        return isPrinterReachable(ip, DEFAULT_MQTT_PORT, DEFAULT_REACHABILITY_TIMEOUT_MS);
    }

    /**
     * Checks whether the specified printer's TLS camera service (default port {@code 6000}) is reachable.
     * Short-circuits immediately if the printer is currently in the offline retry cooldown window.
     *
     * @param ip   the printer IP address or hostname
     * @param port the camera TLS port (defaults to {@code 6000} if {@code <= 0})
     * @return {@code true} if the camera port is reachable within {@link #DEFAULT_REACHABILITY_TIMEOUT_MS}
     */
    @Override
    public boolean isPrinterCameraReachable(String ip, int port) {
        if (ip == null || ip.isBlank()) {
            return false;
        }
        String cleanIp = ip.trim();
        if (isInOfflineCooldown(cleanIp)) {
            return false;
        }
        boolean reachable = isPrinterReachable(cleanIp, port > 0 ? port : DEFAULT_CAMERA_PORT, DEFAULT_REACHABILITY_TIMEOUT_MS);
        if (!reachable) {
            lastFailedConnectAt.put(cleanIp, System.currentTimeMillis());
        }
        return reachable;
    }

    /**
     * Checks whether a printer IP is currently in the offline retry cooldown window after a failed connection attempt.
     *
     * @param ip the printer IP address or hostname
     * @return {@code true} if a recent connection attempt failed within {@link #OFFLINE_RETRY_COOLDOWN_MS}
     */
    @Override
    public boolean isInOfflineCooldown(String ip) {
        if (ip == null || ip.isBlank()) {
            return false;
        }
        Long lastFail = lastFailedConnectAt.get(ip.trim());
        return lastFail != null && (System.currentTimeMillis() - lastFail) < OFFLINE_RETRY_COOLDOWN_MS;
    }

    /**
     * Clears any cached offline retry backoff timestamp for the specified printer IP so the next query
     * immediately probes the printer.
     *
     * @param ip the printer IP address or hostname
     */
    @Override
    public void clearOfflineBackoff(String ip) {
        if (ip != null && !ip.isBlank()) {
            lastFailedConnectAt.remove(ip.trim());
        }
    }

    /**
     * Returns an existing connected MQTT {@link PrinterClient} for the given printer IP, or establishes
     * a new connection if the printer is configured, approved, and not in offline cooldown.
     *
     * @param ip the printer IP address or hostname
     * @return a connected {@link PrinterClient}, or {@code null} if unavailable, ignored, unapproved, or offline
     */
    private PrinterClient getOrConnectClient(String ip) {
        return getOrConnectClient(ip, false);
    }

    /**
     * Returns an existing connected MQTT {@link PrinterClient} for the given printer IP, or establishes
     * a new TLS MQTT connection and telemetry {@link PrinterWatcher} subscription.
     *
     * @param ip         the printer IP address or hostname
     * @param forceRetry {@code true} to bypass the offline retry cooldown window
     * @return a connected {@link PrinterClient}, or {@code null} if unavailable, ignored, unapproved, or unreachable
     */
    private PrinterClient getOrConnectClient(String ip, boolean forceRetry) {
        if (ip == null || ip.isBlank()) {
            return null;
        }
        String cleanIp = ip.trim();
        // Guardrail: never connect to ignored printers or on unapproved networks
        if (isPrinterIgnored(cleanIp)) {
            return null;
        }
        if (!isNetworkApprovedFor(cleanIp)) {
            logger.debug("[BambuService] Zero-trust network security: Refusing connection to printer {} because current network is unapproved", cleanIp);
            return null;
        }
        // Fast path if an active client is already connected
        PrinterClient client = activeClients.get(cleanIp);
        if (client != null && client.isConnected()) {
            return client;
        }

        Optional<com.nadia.plugin.bambu.model.BambuPrinterEntity> printerOpt = getPrinter(cleanIp);
        if (printerOpt.isEmpty()) {
            return null;
        }

        com.nadia.plugin.bambu.model.BambuPrinterEntity info = printerOpt.get();
        if (info.isIgnored()) {
            return null;
        }

        String accessCode = info.getAccessCode();
        // Use a placeholder serial when omitted so JBambuAPI client initialization still succeeds
        String serial = (info.getSerial() != null && !info.getSerial().isBlank()) ? info.getSerial() : "00M00A000000000";
        if (accessCode == null || accessCode.isBlank()) {
            return null;
        }

        if (!forceRetry && isInOfflineCooldown(cleanIp)) {
            return null;
        }

        // Synchronize connection creation per printer IP to avoid duplicate sockets under concurrent polls
        Object lock = clientConnectLocks.computeIfAbsent(cleanIp, k -> new Object());
        synchronized (lock) {
            // Re-check connection and cooldown state after acquiring the per-printer lock
            client = activeClients.get(cleanIp);
            if (client != null && client.isConnected()) {
                return client;
            }
            if (!forceRetry && isInOfflineCooldown(cleanIp)) {
                return null;
            }

            // Fast TCP reachability pre-check so offline printers fail in <=800ms instead of blocking for 30s
            if (!isPrinterReachable(cleanIp, DEFAULT_MQTT_PORT, DEFAULT_REACHABILITY_TIMEOUT_MS)) {
                lastFailedConnectAt.put(cleanIp, System.currentTimeMillis());
                logger.debug("[BambuService] Bambu printer at {}:{} is offline/unreachable (fast TCP check); skipping MQTT connect.", cleanIp, DEFAULT_MQTT_PORT);
                return null;
            }

            PrinterClient newClient = null;
            PrinterWatcher watcher = null;
            try {
                logger.info("[BambuService] Establishing native JBambuAPI connection to {}:8883 (SN: {})...", cleanIp, serial);
                PrinterClientConfig defaultCfg = PrinterClientConfig.buildDefault(cleanIp, serial, accessCode.trim().toCharArray());
                PrinterClientConfig clientConfig = new PrinterClientConfig(
                        defaultCfg.uri(),
                        defaultCfg.clientId(),
                        defaultCfg.username(),
                        defaultCfg.serial(),
                        defaultCfg.accessCode(),
                        DEFAULT_MQTT_CONNECT_TIMEOUT_SECONDS,
                        defaultCfg.keepAliveInterval(),
                        false
                );
                newClient = new PrinterClient(clientConfig);
                watcher = new PrinterWatcher();

                // Wire watcher callback before connecting so initial retained/pushall reports are captured
                newClient.subscribe(watcher);
                watcher.subscribe((delta, fullState) -> {
                    if (fullState != null) {
                        latestReports.put(cleanIp, fullState);
                        checkAndDispatchHmsAlerts(cleanIp, fullState);
                        checkAndDispatchTelemetryEvents(cleanIp, fullState);
                    }
                });

                newClient.connect();

                // Request full telemetry snapshot
                try {
                    newClient.getChannel().sendCommand(new PrinterClient.Channel.PushingCommand(1, 0));
                } catch (Exception ex) {
                    logger.trace("[BambuService] Initial pushall command note: {}", ex.getMessage());
                }

                lastFailedConnectAt.remove(cleanIp);
                activeClients.put(cleanIp, newClient);
                activeWatchers.put(cleanIp, watcher);
                return newClient;
            } catch (Exception e) {
                lastFailedConnectAt.put(cleanIp, System.currentTimeMillis());
                logger.warn("[BambuService] Unable to connect to Bambu printer at {}:8883 via JBambuAPI: {}", cleanIp, e.getMessage());
                // Clean up partially initialized watcher and client on failure
                if (watcher != null) {
                    try {
                        watcher.close();
                    } catch (Exception ignored) {}
                }
                if (newClient != null) {
                    try {
                        newClient.close();
                    } catch (Exception ignored) {}
                }
                return null;
            }
        }
    }

    /**
     * Disconnects and releases active MQTT clients and watchers for the specified printer IP.
     *
     * @param ip the printer IP address
     */
    @Override
    public synchronized void disconnectPrinter(String ip) {
        if (ip == null) {
            return;
        }
        String cleanIp = ip.trim();
        PrinterClient client = activeClients.remove(cleanIp);
        if (client != null) {
            try {
                client.close();
            } catch (Exception ignored) {}
        }
        PrinterWatcher watcher = activeWatchers.remove(cleanIp);
        if (watcher != null) {
            try {
                watcher.close();
            } catch (Exception ignored) {}
        }
        latestReports.remove(cleanIp);
    }

    /**
     * Closes all active printer MQTT connections and releases background watcher resources.
     */
    @Override
        public synchronized void closeAllConnections() {
        // Snapshot keys to avoid mutating the map while disconnectPrinter removes entries
        for (String ip : new HashSet<>(activeClients.keySet())) {
            disconnectPrinter(ip);
        }
    }

    // =========================================================================
    // Real Telemetry Extraction & Refresh via JBambuAPI
    // =========================================================================

    /**
     * Clears any cached offline backoff for the printer and requests a fresh telemetry push over MQTT.
     * Intended for explicit user-initiated refresh actions.
     *
     * @param ip the printer IP address
     * @return map of printer telemetry and status statistics
     */
    @Override
    public Map<String, Object> forceRefreshPrinterStats(String ip) {
        clearOfflineBackoff(ip);
        return refreshPrinterStats(ip);
    }

    /**
     * Requests a fresh telemetry push from the printer over MQTT and returns updated statistics.
     *
     * @param ip the printer IP address
     * @return map of printer telemetry and status statistics
     */
    @Override
    public Map<String, Object> refreshPrinterStats(String ip) {
        PrinterClient client = getOrConnectClient(ip);
        if (client != null && client.isConnected()) {
            // Register a one-shot latch subscriber to wait briefly for the pushall telemetry reply
            CountDownLatch latch = new CountDownLatch(1);
            PrinterWatcher watcher = activeWatchers.get(ip != null ? ip.trim() : "");
            PrinterWatcher.StateSubscriber sub = (delta, full) -> {
                if (full != null) latch.countDown();
            };
            if (watcher != null) {
                watcher.subscribe(sub);
            }
            try {
                logger.trace("[BambuService] Requesting full telemetry push via JBambuAPI for IP: {}", ip);
                client.getChannel().sendCommand(new PrinterClient.Channel.PushingCommand(1, 0));
                latch.await(1500, TimeUnit.MILLISECONDS);
            } catch (Exception e) {
                logger.trace("[BambuService] Telemetry refresh push command exception for IP {}: {}", ip, e.getMessage());
            } finally {
                if (watcher != null) {
                    watcher.unsubscribe(sub);
                }
            }
        }
        return getPrinterStats(ip);
    }

    /**
     * Retrieves the latest cached or polled telemetry stats for the given printer.
     *
     * @param ip the printer IP address
     * @return map containing temperatures, speeds, print progress, AMS trays, and HMS alerts
     */
    @Override
    public Map<String, Object> getPrinterStats(String ip) {
        Optional<com.nadia.plugin.bambu.model.BambuPrinterEntity> printerOpt = getPrinter(ip);
        String modelName = printerOpt.map(com.nadia.plugin.bambu.model.BambuPrinterEntity::getModel).orElse("Bambu 3D Printer");

        if (!isNetworkApprovedFor(ip)) {
            // Surface simulated diagnostic alerts even on unapproved networks so local error-pipeline tests can run
            List<Map<String, Object>> simAlerts = simulatedHmsAlerts.getOrDefault(ip, List.of());
            if (!simAlerts.isEmpty()) {
                Map<String, Object> diagStats = new HashMap<>();
                diagStats.put("ip", ip);
                diagStats.put("model", modelName);
                diagStats.put("status", "unapproved_network");
                diagStats.put("current_state", "Idle");
                diagStats.put("progress", 0.0);
                diagStats.put("layer_num", 0);
                diagStats.put("total_layer_num", 0);
                diagStats.put("nozzle_temp", 25.0);
                diagStats.put("nozzle_target_temp", 0.0);
                diagStats.put("bed_temp", 25.0);
                diagStats.put("bed_target_temp", 0.0);
                diagStats.put("chamber_temp", 25.0);
                diagStats.put("cooling_fan_speed", 0);
                diagStats.put("aux_fan_speed", 0);
                diagStats.put("chamber_fan_speed", 0);
                diagStats.put("speed_mode", "Standard");
                diagStats.put("ams_trays", List.of());
                diagStats.put("hms_errors", simAlerts);
                return diagStats;
            }
            Map<String, Object> unapproved = new HashMap<>();
            unapproved.put("error", "Network unapproved for printer at " + ip + ". Zero-trust security prevents connecting to printers on unapproved networks.");
            unapproved.put("ip", ip);
            unapproved.put("status", "unapproved_network");
            return unapproved;
        }

        PrinterClient client = getOrConnectClient(ip);
        Report report = latestReports.get(ip);

        // If no report yet, wait up to 2 seconds for initial payload
        if (report == null && client != null && client.isConnected()) {
            CountDownLatch latch = new CountDownLatch(1);
            PrinterWatcher watcher = activeWatchers.get(ip);
            if (watcher != null) {
                PrinterWatcher.StateSubscriber sub = (delta, full) -> {
                    if (full != null) latch.countDown();
                };
                watcher.subscribe(sub);
                try {
                    latch.await(2, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                } finally {
                    watcher.unsubscribe(sub);
                }
                report = latestReports.get(ip);
            }
        }

        if (report == null || report.print() == null) {
            // Check if simulated alerts exist for diagnostic testing
            List<Map<String, Object>> simAlerts = simulatedHmsAlerts.getOrDefault(ip, List.of());
            if (!simAlerts.isEmpty()) {
                Map<String, Object> diagStats = new HashMap<>();
                diagStats.put("ip", ip);
                diagStats.put("model", modelName);
                diagStats.put("status", "online");
                diagStats.put("current_state", "Idle");
                diagStats.put("progress", 0.0);
                diagStats.put("layer_num", 0);
                diagStats.put("total_layer_num", 0);
                diagStats.put("nozzle_temp", 25.0);
                diagStats.put("nozzle_target_temp", 0.0);
                diagStats.put("bed_temp", 25.0);
                diagStats.put("bed_target_temp", 0.0);
                diagStats.put("chamber_temp", 25.0);
                diagStats.put("cooling_fan_speed", 0);
                diagStats.put("aux_fan_speed", 0);
                diagStats.put("chamber_fan_speed", 0);
                diagStats.put("speed_mode", "Standard");
                diagStats.put("ams_trays", List.of());
                diagStats.put("hms_errors", simAlerts);
                return diagStats;
            }

            Map<String, Object> err = new HashMap<>();
            err.put("error", "Unable to connect to Bambu printer at " + ip + ":8883 via MQTT. Check IP and LAN Access Code.");
            err.put("ip", ip);
            err.put("status", "offline");
            return err;
        }

        return parseReportToStats(ip, modelName, report);
    }

    /**
     * Converts a raw {@code JBambuAPI} MQTT telemetry {@link Report} into the normalized statistics map
     * consumed by controllers, UI cards, and HMS alert handlers.
     *
     * @param ip        the printer IP address or hostname
     * @param modelName the display model name of the printer
     * @param report    the full MQTT telemetry report containing print, AMS, fan, temperature, and HMS sections
     * @return normalized telemetry map including {@code ams_trays}, {@code current_state}, temperatures, fan speeds, and {@code hms_errors}
     */
    @SuppressWarnings("unchecked")
    private Map<String, Object> parseReportToStats(String ip, String modelName, Report report) {
        Report.Print print = report.print();
        Map<String, Object> stats = new HashMap<>();
        stats.put("ip", ip);
        stats.put("model", modelName);

        // 1. Parse Real AMS Multi-Color Trays (255 indicates no active AMS tray selected)
        List<Map<String, Object>> amsTrays = new ArrayList<>();
        String trayNow = print.ams() != null && print.ams().trayNow() != null ? print.ams().trayNow() : "255";

        if (print.ams() != null && print.ams().ams() != null) {
            List<?> amsList = print.ams().ams();
            for (int amsIdx = 0; amsIdx < amsList.size(); amsIdx++) {
                Object amsItem = amsList.get(amsIdx);
                if (amsItem != null) {
                    try {
                        Map<String, Object> amsMap = objectMapper.convertValue(amsItem, Map.class);
                        List<Map<String, Object>> trays = (List<Map<String, Object>>) amsMap.get("tray");
                        if (trays != null) {
                            for (Map<String, Object> tray : trays) {
                                int subId = 0;
                                try { subId = Integer.parseInt(String.valueOf(tray.get("id"))); } catch (Exception ignored) {}
                                // Flatten 0-based unit/slot indices into 1-based global tray IDs (4 slots per AMS unit)
                                int trayId = (amsIdx * 4) + subId + 1;
                                String color = (String) tray.getOrDefault("tray_color", "");
                                String trayType = (String) tray.getOrDefault("tray_type", "PLA");
                                String trayBrand = (String) tray.getOrDefault("tray_sub_brands", trayType);
                                int remain = 100;
                                try { remain = Integer.parseInt(String.valueOf(tray.get("remain"))); } catch (Exception ignored) {}
                                boolean active = String.valueOf(subId).equals(trayNow);

                                Map<String, Object> trayEntry = new HashMap<>();
                                trayEntry.put("tray_id", trayId);
                                trayEntry.put("color", color);
                                trayEntry.put("tray_color", color);
                                trayEntry.put("type", trayType);
                                trayEntry.put("brand", trayBrand);
                                trayEntry.put("remain", remain);
                                trayEntry.put("active", active);
                                amsTrays.add(trayEntry);
                            }
                        }
                    } catch (Exception ex) {
                        logger.debug("[BambuService] Tray mapping exception: {}", ex.getMessage());
                    }
                }
            }
        }

        // External spool tray fallback if no AMS unit
        if (amsTrays.isEmpty() && print.vtTray() != null) {
            Report.Print.VtTray vt = print.vtTray();
            Map<String, Object> vtEntry = new HashMap<>();
            vtEntry.put("tray_id", 1);
            vtEntry.put("color", vt.trayColor() != null ? vt.trayColor() : "00AE42FF");
            vtEntry.put("tray_color", vt.trayColor() != null ? vt.trayColor() : "00AE42FF");
            vtEntry.put("type", vt.trayType() != null ? vt.trayType() : "PLA");
            vtEntry.put("brand", vt.traySubBrands() != null ? vt.traySubBrands() : "External Spool");
            vtEntry.put("remain", vt.remain() != null ? vt.remain() : 100);
            vtEntry.put("active", true);
            amsTrays.add(vtEntry);
        }
        stats.put("ams_trays", amsTrays);

        // 2. State & Progress
        String gcodeState = print.gcodeState() != null ? print.gcodeState().toUpperCase() : "IDLE";
        String currentState = switch (gcodeState) {
            case "RUNNING" -> "Printing";
            case "PAUSE" -> "Paused";
            case "FINISH" -> "Completed";
            case "PREPARE" -> "Preparing";
            case "FAILED" -> "Cancelled";
            default -> "Idle";
        };
        stats.put("current_state", currentState);

        int percent = print.mcPercent() != null ? print.mcPercent() : 0;
        stats.put("progress", (double) percent);
        stats.put("layer_num", print.layerNum() != null ? print.layerNum() : 0);
        stats.put("total_layer_num", print.totalLayerNum() != null ? print.totalLayerNum() : 0);
        int eta = print.mcRemainingTime() != null ? print.mcRemainingTime() : 0;
        stats.put("eta_minutes", eta);
        stats.put("total_time_minutes", eta + (int) (percent * 0.6));

        String filename = print.subtaskName() != null ? print.subtaskName() : print.gcodeFile();
        stats.put("filename", filename != null ? filename : "model.gcode");

        // 3. Temperatures & Fans
        stats.put("nozzle_temp", print.nozzleTemper() != null ? print.nozzleTemper() : 0.0);
        stats.put("nozzle_target_temp", print.nozzleTargetTemper() != null ? print.nozzleTargetTemper() : 0.0);
        stats.put("bed_temp", print.bedTemper() != null ? print.bedTemper() : 0.0);
        stats.put("bed_target_temp", print.bedTargetTemper() != null ? print.bedTargetTemper() : 0.0);
        stats.put("chamber_temp", print.chamberTemper() != null ? print.chamberTemper() : 25.0);

        int coolingFan = 0;
        if (print.fanGear() != null) coolingFan = print.fanGear();
        else if (print.coolingFanSpeed() != null) {
            try { coolingFan = Integer.parseInt(print.coolingFanSpeed()); } catch (Exception ignored) {}
        }
        stats.put("cooling_fan_speed", coolingFan);

        int auxFan = 0;
        if (print.bigFan1Speed() != null) {
            try { auxFan = Integer.parseInt(print.bigFan1Speed()); } catch (Exception ignored) {}
        }
        stats.put("aux_fan_speed", auxFan);

        int chamberFan = 0;
        if (print.bigFan2Speed() != null) {
            try { chamberFan = Integer.parseInt(print.bigFan2Speed()); } catch (Exception ignored) {}
        }
        stats.put("chamber_fan_speed", chamberFan);

        stats.put("speed_mode", print.spdLvl() != null ? String.valueOf(print.spdLvl()) : "Standard");

        // 4. HMS Hardware Errors
        List<Map<String, Object>> hmsErrors = new ArrayList<>();
        if (print.hms() != null) {
            for (Object hmsItem : print.hms()) {
                if (hmsItem instanceof Map<?, ?> hmsMap) {
                    hmsErrors.add(decodeHmsError(hmsMap));
                }
            }
        }
        // Merge simulated alerts if any
        List<Map<String, Object>> simAlerts = simulatedHmsAlerts.get(ip);
        if (simAlerts != null) {
            hmsErrors.addAll(simAlerts);
        }
        stats.put("hms_errors", hmsErrors);

        return stats;
    }

    // =========================================================================
    // HMS Error Alert Dispatching & AI Processing Pipeline
    // =========================================================================

    /**
     * Decodes raw MQTT HMS payload attributes and error codes into a standardized Bambu Lab HMS error identifier
     * (such as {@code HMS_0300_3100_0001_0001}) and a human-readable diagnostic description.
     * <p>
     * Bambu Lab MQTT telemetry reports active hardware health alerts using numerical {@code attr} and {@code code}
     * integer pairs. When formatted as 16-character hexadecimal strings (four 4-digit groups), they map directly to
     * official Bambu Lab HMS diagnostics.
     * </p>
     *
     * @param hmsMap raw HMS alert map containing {@code attr} and {@code code}
     * @return map containing formatted {@code code}, {@code description}, {@code severity}, and optional {@code raw_code}
     */
    @Override
    public Map<String, Object> decodeHmsError(Map<?, ?> hmsMap) {
        if (hmsMap == null) {
            return Map.of("code", "HMS_UNKNOWN", "description", "Unknown hardware alert", "severity", "WARNING");
        }

        long attr = 0L;
        long codeVal = 0L;
        if (hmsMap.get("attr") instanceof Number n) {
            attr = n.longValue();
        } else if (hmsMap.get("attr") != null) {
            try { attr = Long.parseLong(String.valueOf(hmsMap.get("attr")).trim()); } catch (Exception ignored) {}
        }

        if (hmsMap.get("code") instanceof Number n) {
            codeVal = n.longValue();
        } else if (hmsMap.get("code") != null) {
            try { codeVal = Long.parseLong(String.valueOf(hmsMap.get("code")).trim()); } catch (Exception ignored) {}
        }

        String rawCodeStr = String.valueOf(hmsMap.get("code"));
        String formattedCode;
        // Pack 32-bit attr and 32-bit code into four 16-bit hex segments matching Bambu's HMS_XXXX_XXXX_XXXX_XXXX format
        if (attr > 0) {
            formattedCode = String.format("HMS_%04X_%04X_%04X_%04X",
                    (attr >> 16) & 0xFFFF,
                    attr & 0xFFFF,
                    (codeVal >> 16) & 0xFFFF,
                    codeVal & 0xFFFF);
        } else if (rawCodeStr.startsWith("HMS_")) {
            formattedCode = rawCodeStr;
        } else if (codeVal > 0) {
            formattedCode = String.format("HMS_%08X", codeVal);
        } else {
            formattedCode = rawCodeStr;
        }

        String description = getKnownHmsDescription(formattedCode, rawCodeStr);
        String severity = hmsMap.get("severity") != null ? String.valueOf(hmsMap.get("severity")) : "WARNING";

        Map<String, Object> err = new HashMap<>();
        err.put("code", formattedCode);
        err.put("raw_code", rawCodeStr);
        err.put("description", description);
        err.put("severity", severity);
        return err;
    }

    /**
     * Resolves human-readable descriptions for known Bambu Lab HMS error codes and subsystems.
     *
     * @param hmsCode    the normalized 16-character HMS code (e.g. {@code HMS_0300_3100_0001_0001})
     * @param rawCodeStr fallback raw code string
     * @return descriptive summary of the error
     */
    private String getKnownHmsDescription(String hmsCode, String rawCodeStr) {
        if (hmsCode == null) return "Hardware error event " + rawCodeStr;

        return switch (hmsCode) {
            case "HMS_0300_1200_0002_0001" -> "The front cover of the toolhead fell off.";
            case "HMS_0300_0300_0001_0001" -> "The hotend cooling fan speed is too slow or stopped.";
            case "HMS_0300_3100_0001_0001" -> "The speed of the part cooling fan is too slow or stopped.";
            case "HMS_0500_0500_0001_0007" -> "MQTT command verification failed (authentication/cloud mode mismatch).";
            case "HMS_0300_0100_0001_0001" -> "Filament runout detected in AMS.";
            case "HMS_0300_0100_0001_0002" -> "AMS slot motor overload.";
            case "HMS_0300_0200_0001_0001" -> "AMS slot motor overload.";
            case "HMS_0300_0200_0001_0007" -> "The nozzle temperature is abnormal; the sensor may have an open circuit.";
            case "HMS_0300_0D00_0001_0001" -> "Heatbed temperature anomaly.";
            case "HMS_0300_0D00_0001_000B" -> "Heatbed heating sensor communication failure.";
            case "HMS_0500_0300_0001_0002" -> "Chamber camera stream timeout.";
            case "HMS_0700_6100_0001_0001" -> "The assist motor of AMS 1 Slot 1 is overloaded.";
            case "HMS_0700_6100_0002_0001" -> "The assist motor of AMS 1 Slot 2 is overloaded.";
            case "HMS_0700_6100_0003_0001" -> "The assist motor of AMS 1 Slot 3 is overloaded.";
            case "HMS_0700_6100_0004_0001" -> "The assist motor of AMS 1 Slot 4 is overloaded.";
            case "HMS_0700_2000_0002_0004" -> "AMS Slot 1 feeder motor overload or filament stuck in extruder.";
            case "HMS_0700_2100_0002_0001" -> "AMS Slot 2 feeder motor overload.";
            case "HMS_0700_2100_0002_0004" -> "AMS Slot 2 feeder motor overload.";
            case "HMS_0700_2200_0002_0004" -> "AMS Slot 3 feeder motor overload.";
            case "HMS_0700_5000_0002_0001" -> "AMS communication is abnormal.";
            case "HMS_0700_7000_0002_0001" -> "Failed to pull out filament from the extruder.";
            case "HMS_0700_7000_0002_0005" -> "Failed to feed the filament outside the AMS.";
            case "HMS_07FF_2000_0002_0004" -> "AMS Slot 2 feeder motor anomaly or retraction overload.";
            default -> {
                if (hmsCode.startsWith("HMS_0300_1200")) yield "Toolhead front cover detached or Hall sensor anomaly.";
                if (hmsCode.startsWith("HMS_0300_0300")) yield "Hotend cooling fan speed anomaly.";
                if (hmsCode.startsWith("HMS_0300_3100")) yield "Toolhead part cooling fan speed anomaly.";
                if (hmsCode.startsWith("HMS_0300_0100")) yield "AMS filament feed/runout anomaly.";
                if (hmsCode.startsWith("HMS_0300_0200")) yield "Nozzle temperature sensor or heater anomaly.";
                if (hmsCode.startsWith("HMS_0500_0500")) yield "Printer communication/authentication fault.";
                if (hmsCode.startsWith("HMS_0500_0300")) yield "Chamber camera stream anomaly.";
                if (hmsCode.startsWith("HMS_0500")) yield "AP board / peripheral communication anomaly.";
                if (hmsCode.startsWith("HMS_0300_0D00")) yield "Heatbed thermal sensor anomaly.";
                if (hmsCode.startsWith("HMS_0700_6100")) yield "AMS slot assist motor overload.";
                if (hmsCode.startsWith("HMS_0700_2000")) yield "AMS slot feeder motor anomaly.";
                if (hmsCode.startsWith("HMS_0700_2100")) yield "AMS slot feeder motor anomaly.";
                if (hmsCode.startsWith("HMS_0700_2200")) yield "AMS slot feeder motor anomaly.";
                if (hmsCode.startsWith("HMS_0700_5000")) yield "AMS communication is abnormal.";
                if (hmsCode.startsWith("HMS_0700_7000")) yield "Failed to pull out filament from the extruder.";
                if (hmsCode.startsWith("HMS_0700")) yield "AMS subsystem hardware anomaly.";
                if (hmsCode.startsWith("HMS_07FF_2000")) yield "AMS slot feeder motor anomaly.";
                if (hmsCode.startsWith("HMS_07FF")) yield "AMS subsystem hardware anomaly.";
                yield "Hardware error event " + rawCodeStr;
            }
        };
    }

    /**
     * Converts a raw MQTT {@link Report} into stats and delegates to {@link #checkAndDispatchHmsAlerts(String, Map)}
     * to persist and publish any newly detected HMS errors.
     *
     * @param ip     the printer IP address or hostname
     * @param report the incoming MQTT telemetry report
     */
    private void checkAndDispatchHmsAlerts(String ip, Report report) {
        if (report == null || report.print() == null) return;
        Optional<com.nadia.plugin.bambu.model.BambuPrinterEntity> printerOpt = getPrinter(ip);
        String model = printerOpt.map(com.nadia.plugin.bambu.model.BambuPrinterEntity::getModel).orElse("Bambu 3D Printer");

        Map<String, Object> stats = parseReportToStats(ip, model, report);
        checkAndDispatchHmsAlerts(ip, stats);
    }

    /**
     * Inspects stats for HMS errors and publishes {@link BambuHmsAlertEvent} and {@link StaffArrayEvent}
     * for any newly detected error conditions.
     *
     * @param ip    the printer IP address
     * @param stats the printer statistics map containing {@code hms_errors}
     */
    @Override
    @SuppressWarnings("unchecked")
    public void checkAndDispatchHmsAlerts(String ip, Map<String, Object> stats) {
        if (stats == null) return;
        Object hmsObj = stats.get("hms_errors");
        if (hmsObj instanceof List<?> hmsList && !hmsList.isEmpty()) {
            String model = (String) stats.getOrDefault("model", "3D Printer");
            Optional<BambuPrinterEntity> printerOpt = getPrinter(ip);
            String serial = printerOpt.map(BambuPrinterEntity::getSerial).orElse(null);

            for (Object errObj : hmsList) {
                if (errObj instanceof Map<?, ?> errMap) {
                    String code = errMap.get("code") != null ? String.valueOf(errMap.get("code")) : null;
                    String desc = errMap.get("description") != null ? String.valueOf(errMap.get("description")) : "";
                    String severity = errMap.get("severity") != null ? String.valueOf(errMap.get("severity")) : "WARNING";

                    if (code != null) {
                        if (errorAnalysisService != null) {
                            // Persist both the formatted HMS code and distinct raw code for diagnostic lookup
                            errorAnalysisService.recordOrUpdateError(ip, model, serial, code, desc, severity);
                            String rawCode = errMap.get("raw_code") != null ? String.valueOf(errMap.get("raw_code")) : null;
                            if (rawCode != null && !rawCode.equals(code)) {
                                errorAnalysisService.recordOrUpdateError(ip, model, serial, rawCode, desc, severity);
                            }
                        }

                        // Deduplicate per printer+code so continuous telemetry pushes do not re-fire the same alert
                        String alertKey = ip + ":" + code;
                        if (reportedHmsErrors.add(alertKey)) {
                            logger.warn("[BambuService] Detected NEW HMS Error Alert on {} ({}): {} - {}", model, ip, code, desc);
                            if (pluginContext != null) {
                                
                                if (pluginContext != null) { String[] _e = new String[]{"printer", "hms_error", ip, code + " - " + desc}; pluginContext.publishEvent(_e[0], _e[1], _e[2], _e[3]); }
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Inspects incoming MQTT telemetry for state transitions, job start/completion, filament runouts,
     * and thermal anomalies, dispatching real-time {@link StaffArrayEvent} items.
     *
     * @param ip     the printer IP address
     * @param report the live MQTT telemetry report
     */
    @Override
    public void checkAndDispatchTelemetryEvents(String ip, Report report) {
        if (report == null || report.print() == null || pluginContext == null) return;

        Report.Print print = report.print();
        String gcodeState = print.gcodeState() != null ? print.gcodeState().toUpperCase() : "IDLE";
        String prevState = lastKnownStates.put(ip, gcodeState);
        String filename = print.subtaskName() != null ? print.subtaskName() : (print.gcodeFile() != null ? print.gcodeFile() : "model.gcode");

        // State transition checks
        if (prevState != null && !prevState.equalsIgnoreCase(gcodeState)) {
            logger.info("[BambuService] Printer {} state transitioned from {} to {}", ip, prevState, gcodeState);

            if ("RUNNING".equalsIgnoreCase(gcodeState) && ("IDLE".equalsIgnoreCase(prevState) || "PREPARE".equalsIgnoreCase(prevState))) {
                logger.info("[BambuService] Dispatched event: 3D Print Job Started on {} ({})", ip, filename);
                if (pluginContext != null) { String[] _e = new String[]{"printer", "job_started", ip, filename}; pluginContext.publishEvent(_e[0], _e[1], _e[2], _e[3]); }
            } else if ("FINISH".equalsIgnoreCase(gcodeState) && "RUNNING".equalsIgnoreCase(prevState)) {
                logger.info("[BambuService] Dispatched event: 3D Print Job Completed on {} ({})", ip, filename);
                if (pluginContext != null) { String[] _e = new String[]{"printer", "print_completed", ip, filename + " finished successfully"}; pluginContext.publishEvent(_e[0], _e[1], _e[2], _e[3]); }
            } else if (("FAILED".equalsIgnoreCase(gcodeState) || "PAUSE".equalsIgnoreCase(gcodeState)) && "RUNNING".equalsIgnoreCase(prevState)) {
                logger.warn("[BambuService] Dispatched event: 3D Print Job Failed/Halted on {} ({})", ip, filename);
                if (pluginContext != null) { String[] _e = new String[]{"printer", "print_failed", ip, filename + " halted with state: " + gcodeState}; pluginContext.publishEvent(_e[0], _e[1], _e[2], _e[3]); }
            }
        }

        // Thermal safety anomaly check (flag nozzle >310C or bed >120C once per temperature step)
        Double nozzleTemp = print.nozzleTemper();
        Double bedTemp = print.bedTemper();
        if ((nozzleTemp != null && nozzleTemp > 310.0) || (bedTemp != null && bedTemp > 120.0)) {
            String alertKey = ip + ":thermal:" + (int)(nozzleTemp != null ? nozzleTemp : 0);
            if (reportedHmsErrors.add(alertKey)) {
                logger.warn("[BambuService] Thermal anomaly detected on {}: Nozzle={}C, Bed={}C", ip, nozzleTemp, bedTemp);
                if (pluginContext != null) { String[] _e = new String[]{"printer", "thermal_anomaly", ip, "High temperature warning: Nozzle " + nozzleTemp + "C, Bed " + bedTemp + "C"}; pluginContext.publishEvent(_e[0], _e[1], _e[2], _e[3]); }
            }
        }
    }

    /**
     * Sets a simulated HMS error alert on the printer for testing and diagnosis.
     *
     * @param ip          the printer IP address
     * @param code        the HMS error code
     * @param description human-readable error description
     * @param severity    the error severity level
     * @return map with the updated alert configuration
     */
    @Override
    public Map<String, Object> setHmsAlert(String ip, String code, String description, String severity) {
        List<Map<String, Object>> alerts = simulatedHmsAlerts.computeIfAbsent(ip, k -> new ArrayList<>());
        // Avoid duplicating an already-injected alert code for the same printer
        boolean exists = alerts.stream().anyMatch(a -> Objects.equals(a.get("code"), code));
        if (!exists) {
            Map<String, Object> alert = new HashMap<>();
            alert.put("code", code != null ? code : "HMS_0300_0100_0001_0001");
            alert.put("description", description != null ? description : "Filament runout detected in AMS slot 4.");
            alert.put("severity", severity != null ? severity : "WARNING");
            alerts.add(alert);
        }

        // Immediately evaluate stats to persist and publish the simulated alert event
        Map<String, Object> stats = getPrinterStats(ip);
        checkAndDispatchHmsAlerts(ip, stats);

        return Map.of(
                "success", true,
                "message", "Set HMS error alert on printer " + ip,
                "ip", ip,
                "hms_errors", alerts
        );
    }

    /**
     * Clears all simulated HMS error alerts for the given printer.
     *
     * @param ip the printer IP address
     * @return map indicating clearing status
     */
    @Override
    public Map<String, Object> clearHmsAlert(String ip) {
        simulatedHmsAlerts.remove(ip);
        // Reset per-printer deduplication keys so future occurrences can re-alert
        reportedHmsErrors.removeIf(key -> key.startsWith(ip + ":"));
        if (errorAnalysisService != null) {
            errorAnalysisService.markAllResolvedForPrinter(ip);
        }
        return Map.of(
                "success", true,
                "message", "Cleared HMS error alerts on printer " + ip,
                "ip", ip
        );
    }

    // =========================================================================
    // Print Job Controls
    // =========================================================================

    /**
     * Checks whether the specified Bambu 3D printer is currently actively printing.
     *
     * @param ip the printer IPv4 address or hostname
     * @return {@code true} if the printer is in the {@code RUNNING} / {@code Printing} state
     */
    @Override
    public boolean isPrinterPrinting(String ip) {
        if (ip == null || ip.isBlank() || isPrinterIgnored(ip) || !isNetworkApprovedFor(ip)) {
            return false;
        }
        String cleanIp = ip.trim();
        // Prefer cached state and latest MQTT report to avoid blocking on network I/O when possible
        String knownState = lastKnownStates.get(cleanIp);
        if ("RUNNING".equalsIgnoreCase(knownState) || "Printing".equalsIgnoreCase(knownState)) {
            return true;
        }
        Report report = latestReports.get(cleanIp);
        if (report != null && report.print() != null && report.print().gcodeState() != null) {
            return "RUNNING".equalsIgnoreCase(report.print().gcodeState());
        }
        // Fall back to full stats lookup (which may initiate a connection if none is cached)
        Map<String, Object> stats = getPrinterStats(cleanIp);
        if (stats != null) {
            Object stateObj = stats.get("current_state");
            if (stateObj != null) {
                String stateStr = stateObj.toString();
                return "Printing".equalsIgnoreCase(stateStr) || "RUNNING".equalsIgnoreCase(stateStr);
            }
        }
        return false;
    }

    /**
     * Returns the list of IP addresses/hostnames for all configured, non-ignored Bambu 3D printers
     * that are currently actively printing.
     *
     * @return list of actively printing printer IP addresses
     */
    @Override
    public List<String> getActivePrintingPrinterIps() {
        List<String> printingIps = new ArrayList<>();
        List<BambuPrinterEntity> configured = getAllConfiguredPrinters();
        if (configured != null) {
            for (BambuPrinterEntity printer : configured) {
                if (printer != null && !printer.isIgnored()
                        && printer.getHostname() != null && !printer.getHostname().isBlank()) {
                    String ip = printer.getHostname().trim();
                    if (isPrinterPrinting(ip)) {
                        printingIps.add(ip);
                    }
                }
            }
        }
        return printingIps;
    }

    /**
     * Sends a command to start printing a specified G-code file on the printer.
     *
     * @param ip       the printer IP address
     * @param filename the G-code filename on the printer's SD card
     * @return map with execution status
     */
    @Override
    public Map<String, Object> startPrintJob(String ip, String filename) {
        if (!isNetworkApprovedFor(ip)) {
            return Map.of("error", "Cannot connect to printer " + ip + ": network is unapproved", "ip", ip, "status", "unapproved_network");
        }
        PrinterClient client = getOrConnectClient(ip);
        if (client == null || !client.isConnected()) {
            return Map.of("error", "Cannot connect to printer " + ip + " to start job", "ip", ip);
        }
        try {
            String fileToPrint = filename != null && !filename.isBlank() ? filename.trim() : "model.gcode";
            client.getChannel().sendCommand(new PrinterClient.Channel.GCodeFileCommand(fileToPrint));
            lastKnownStates.put(ip.trim(), "RUNNING");
            logger.info("[BambuService] Sent Start Print command for '{}' to {}", fileToPrint, ip);
            return Map.of("success", true, "message", "Started print job '" + fileToPrint + "' on " + ip, "ip", ip, "filename", fileToPrint);
        } catch (Exception e) {
            logger.error("[BambuService] Failed to start print job on {}: {}", ip, e.getMessage());
            return Map.of("error", "Failed to start print job: " + e.getMessage(), "ip", ip);
        }
    }

    /**
     * Sends a command to pause the active print job on the printer.
     *
     * @param ip the printer IP address
     * @return map with execution status
     */
    @Override
    public Map<String, Object> pausePrintJob(String ip) {
        if (!isNetworkApprovedFor(ip)) {
            return Map.of("error", "Cannot connect to printer " + ip + ": network is unapproved", "ip", ip, "status", "unapproved_network");
        }
        PrinterClient client = getOrConnectClient(ip);
        if (client == null || !client.isConnected()) {
            return Map.of("error", "Cannot connect to printer " + ip + " to pause", "ip", ip);
        }
        try {
            client.getChannel().sendCommand(PrinterClient.Channel.PrintCommand.PAUSE);
            lastKnownStates.put(ip.trim(), "PAUSE");
            logger.info("[BambuService] Sent Pause command to {}", ip);
            return Map.of("success", true, "message", "Paused print job on " + ip, "ip", ip);
        } catch (Exception e) {
            logger.error("[BambuService] Failed to pause print job on {}: {}", ip, e.getMessage());
            return Map.of("error", "Failed to pause print job: " + e.getMessage(), "ip", ip);
        }
    }

    /**
     * Sends a command to resume a paused print job on the printer.
     *
     * @param ip the printer IP address
     * @return map with execution status
     */
    @Override
    public Map<String, Object> resumePrintJob(String ip) {
        if (!isNetworkApprovedFor(ip)) {
            return Map.of("error", "Cannot connect to printer " + ip + ": network is unapproved", "ip", ip, "status", "unapproved_network");
        }
        PrinterClient client = getOrConnectClient(ip);
        if (client == null || !client.isConnected()) {
            return Map.of("error", "Cannot connect to printer " + ip + " to resume", "ip", ip);
        }
        try {
            client.getChannel().sendCommand(PrinterClient.Channel.PrintCommand.RESUME);
            lastKnownStates.put(ip.trim(), "RUNNING");
            logger.info("[BambuService] Sent Resume command to {}", ip);
            return Map.of("success", true, "message", "Resumed print job on " + ip, "ip", ip);
        } catch (Exception e) {
            logger.error("[BambuService] Failed to resume print job on {}: {}", ip, e.getMessage());
            return Map.of("error", "Failed to resume print job: " + e.getMessage(), "ip", ip);
        }
    }

    /**
     * Sends a command to stop and cancel the active print job on the printer.
     *
     * @param ip the printer IP address
     * @return map with execution status
     */
    @Override
    public Map<String, Object> stopPrintJob(String ip) {
        if (!isNetworkApprovedFor(ip)) {
            return Map.of("error", "Cannot connect to printer " + ip + ": network is unapproved", "ip", ip, "status", "unapproved_network");
        }
        PrinterClient client = getOrConnectClient(ip);
        if (client == null || !client.isConnected()) {
            return Map.of("error", "Cannot connect to printer " + ip + " to stop", "ip", ip);
        }
        try {
            client.getChannel().sendCommand(PrinterClient.Channel.PrintCommand.STOP);
            lastKnownStates.put(ip.trim(), "IDLE");
            logger.info("[BambuService] Sent Stop command to {}", ip);
            return Map.of("success", true, "message", "Stopped print job on " + ip, "ip", ip);
        } catch (Exception e) {
            logger.error("[BambuService] Failed to stop print job on {}: {}", ip, e.getMessage());
            return Map.of("error", "Failed to stop print job: " + e.getMessage(), "ip", ip);
        }
    }

    // =========================================================================
    // JBambuAPI Camera System & Controls
    // =========================================================================

    /**
     * Creates a TLS video stream camera instance for the printer using default port 6000.
     *
     * @param ip the printer IP address
     * @return configured {@link TlsCamera} instance, or null if configuration is missing
     */
    @Override
    public TlsCamera createCamera(String ip) {
        return createCamera(ip, CameraConfig.DEFAULT_PORT);
    }

    /**
     * Creates a TLS video stream camera instance for the printer on the specified port.
     *
     * @param ip   the printer IP address
     * @param port the camera TLS port
     * @return configured {@link TlsCamera} (ASeries or PSeries), or null if configuration is missing
     */
    @Override
    public TlsCamera createCamera(String ip, int port) {
        if (ip == null || ip.isBlank()) {
            return null;
        }
        String cleanIp = ip.trim();
        if (!isNetworkApprovedFor(cleanIp)) {
            logger.warn("[BambuService] Zero-trust network security: Refusing to create camera for printer {} because current network is unapproved", cleanIp);
            return null;
        }
        Optional<com.nadia.plugin.bambu.model.BambuPrinterEntity> printerOpt = getPrinter(cleanIp);
        if (printerOpt.isEmpty()) {
            logger.warn("[BambuService] No printer configuration found for camera at {}", cleanIp);
            return null;
        }

        com.nadia.plugin.bambu.model.BambuPrinterEntity info = printerOpt.get();
        String accessCode = info.getAccessCode();
        String model = info.getModel() != null ? info.getModel() : "";

        if (accessCode == null || accessCode.isBlank()) {
            logger.warn("[BambuService] No access code configured for printer camera at {}", cleanIp);
            return null;
        }

        byte[] accessCodeBytes = accessCode.trim().getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        CameraConfig cameraConfig = new CameraConfig(
                cleanIp,
                port > 0 ? port : CameraConfig.DEFAULT_PORT,
                CameraConfig.LOCAL_USERNAME,
                accessCodeBytes,
                CameraConfig.BAMBU_CERTIFICATE
        );

        // A-series printers use a different TLS camera stream framing than P/X-series models
        String lowerModel = model.toLowerCase();
        if (lowerModel.contains("a1") || lowerModel.contains("a-series") || lowerModel.startsWith("a")) {
            logger.info("[BambuService] Created ASeriesCamera for {} ({}:{})", model, cleanIp, (port > 0 ? port : CameraConfig.DEFAULT_PORT));
            return new ASeriesCamera(cameraConfig);
        } else {
            logger.info("[BambuService] Created PSeriesCamera for {} ({}:{})", model, cleanIp, (port > 0 ? port : CameraConfig.DEFAULT_PORT));
            return new PSeriesCamera(cameraConfig);
        }
    }

    /**
     * Controls the printer chamber light state.
     *
     * @param ip the printer IP address
     * @param on true to turn on, false to turn off
     * @return map with execution status
     */
    @Override
    public Map<String, Object> setChamberLight(String ip, boolean on) {
        if (!isNetworkApprovedFor(ip)) {
            return Map.of("error", "Cannot connect to printer " + ip + " to toggle chamber light: network is unapproved", "ip", ip, "success", false, "status", "unapproved_network");
        }
        PrinterClient client = getOrConnectClient(ip);
        if (client == null || !client.isConnected()) {
            return Map.of("error", "Cannot connect to printer " + ip + " to toggle chamber light", "ip", ip, "success", false);
        }
        try {
            var cmd = on
                    ? PrinterClient.Channel.LedControlCommand.on(PrinterClient.Channel.LedControlCommand.LedNode.CHAMBER_LIGHT)
                    : PrinterClient.Channel.LedControlCommand.off(PrinterClient.Channel.LedControlCommand.LedNode.CHAMBER_LIGHT);
            client.getChannel().sendCommand(cmd);
            logger.info("[BambuService] Chamber light turned {} for {}", (on ? "ON" : "OFF"), ip);
            return Map.of("success", true, "message", "Chamber light turned " + (on ? "ON" : "OFF"), "ip", ip, "light_on", on);
        } catch (Exception e) {
            logger.error("[BambuService] Failed to toggle chamber light on {}: {}", ip, e.getMessage());
            return Map.of("error", "Failed to toggle chamber light: " + e.getMessage(), "ip", ip, "success", false);
        }
    }
}

