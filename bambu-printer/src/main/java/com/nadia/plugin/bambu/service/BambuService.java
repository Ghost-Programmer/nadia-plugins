package com.nadia.plugin.bambu.service;

import com.nadia.plugin.bambu.model.BambuPrinterEntity;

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
 * </p>
 */
public interface BambuService {

    /** Default TLS MQTT port for Bambu Lab 3D printers. */
    public static final int DEFAULT_MQTT_PORT = 8883;

    /** Default TLS camera streaming port for Bambu Lab 3D printers. */
    public static final int DEFAULT_CAMERA_PORT = 6000;

    /** Fast TCP socket pre-check timeout in milliseconds before attempting TLS/MQTT handshakes. */
    public static final int DEFAULT_REACHABILITY_TIMEOUT_MS = 800;

    /** MQTT connection timeout in seconds when establishing a JBambuAPI client connection. */
    public static final int DEFAULT_MQTT_CONNECT_TIMEOUT_SECONDS = 3;

    /** Cooldown duration in milliseconds after a failed connection attempt to avoid repeated spinning on offline printers. */
    public static final long OFFLINE_RETRY_COOLDOWN_MS = 30_000L;

    /**
     * Performs a fast TCP socket connection check to verify whether a printer port is reachable
     * before initiating blocking TLS/MQTT or TLS camera handshakes.
     *
     * @param ip        the target printer IPv4 address or hostname
     * @param port      the TCP port to probe (e.g. {@code 8883} for MQTT or {@code 6000} for TLS camera)
     * @param timeoutMs connection timeout in milliseconds
     * @return {@code true} if the TCP port accepted a connection within {@code timeoutMs}, {@code false} otherwise
     */
    static boolean isTcpPortReachable(String ip, int port, int timeoutMs) {
        return BambuServiceImpl.isTcpPortReachable(ip, port, timeoutMs);
    }

    /**
     * Returns the error analysis and diagnostic cache service.
     *
     * @return the error analysis service, or {@code null} if uninitialized
     */
    BambuErrorAnalysisService getErrorAnalysisService();

    /**
     * Sets the network scanner service for network authorization checks.
     *
     * @param networkScannerService the network scanner service
     */
    /**
     * Returns the configured network scanner service.
     *
     * @return the network scanner service, or {@code null} if unconfigured
     */
    /**
     * Checks whether the current network environment is approved for Bambu printer discovery and MQTT connections.
     *
     * @param ip the target printer IP or hostname
     * @return {@code true} if connections are permitted, {@code false} if the network is unapproved
     */
    boolean isNetworkApprovedFor(String ip);

    /**
     * Loads the legacy JSON configuration file if present.
     *
     * @return map of hostnames to configuration property maps
     */
    Map<String, Map<String, String>> loadConfig();

    /**
     * Persists the given configuration map into the legacy JSON configuration file.
     *
     * @param config the configuration map to persist
     */
    void saveConfig(Map<String, Map<String, String>> config);

    /**
     * Retrieves all configured printers sorted alphabetically by name.
     *
     * @return list of configured printer entities
     */
    List<BambuPrinterEntity> getAllConfiguredPrinters();

    /**
     * Finds a printer entity matching the given hostname, IP, or serial number.
     *
     * @param hostOrIp the hostname, IP address, or serial number
     * @return optional containing the printer entity if found
     */
    Optional<BambuPrinterEntity> getPrinter(String hostOrIp);

    /**
     * Checks if a printer identified by host or IP is marked as ignored.
     *
     * @param hostOrIp the hostname or IP address
     * @return true if ignored, false otherwise
     */
    boolean isPrinterIgnored(String hostOrIp);

    /**
     * Sets the ignored status for a printer identified by host or IP.
     *
     * @param hostOrIp the hostname or IP address
     * @param ignored  whether the printer should be ignored
     * @return map with execution result status
     */
    Map<String, Object> setPrinterIgnored(String hostOrIp, boolean ignored);

    /**
     * Marks a printer as ignored.
     *
     * @param hostOrIp the hostname or IP address
     * @return map with execution result status
     */
    Map<String, Object> ignorePrinter(String hostOrIp);

    /**
     * Unmarks a printer from being ignored.
     *
     * @param hostOrIp the hostname or IP address
     * @return map with execution result status
     */
    Map<String, Object> unignorePrinter(String hostOrIp);

    /**
     * Registers a listener to be notified when printer configuration changes.
     *
     * @param listener the runnable callback
     */
    void addConfigChangeListener(Runnable listener);

    /**
     * Unregisters a configuration change listener.
     *
     * @param listener the runnable callback
     */
    void removeConfigChangeListener(Runnable listener);

    /**
     * Saves or updates a printer entity and clears any cached client connection.
     *
     * @param entity the printer entity to save
     */
    void savePrinter(BambuPrinterEntity entity);

    /**
     * Deletes a printer configuration by hostname or IP address.
     *
     * @param hostOrIp the hostname or IP address
     * @return map with deletion results
     */
    Map<String, Object> deletePrinter(String hostOrIp);

    /**
     * Tests TLS MQTT connectivity to a Bambu Lab printer without saving the configuration.
     *
     * @param hostname   the printer IP or hostname
     * @param serial     the printer serial number
     * @param accessCode the LAN access code
     * @return map indicating success or failure message
     */
    Map<String, Object> testConnection(String hostname, String serial, String accessCode);

    /**
     * Configures and persists printer settings.
     *
     * @param ip         the printer IP address
     * @param accessCode the LAN access code
     * @param serial     the serial number
     * @param model      the printer model name
     * @return map with configuration result
     */
    Map<String, Object> configurePrinter(String ip, String accessCode, String serial, String model);

    /**
     * Performs UDP multicast SSDP discovery across the local subnet to detect Bambu Lab printers,
     * merging discovered devices with existing configured printers.
     *
     * @return list of discovered/configured printer maps
     */
    List<Map<String, Object>> discoverPrinters();

    /**
     * Checks whether the specified printer IP and TCP port are reachable within the given timeout.
     *
     * @param ip        the printer IP address or hostname
     * @param port      the TCP port to probe
     * @param timeoutMs timeout in milliseconds
     * @return {@code true} if reachable, {@code false} if offline or unreachable
     */
    boolean isPrinterReachable(String ip, int port, int timeoutMs);

    /**
     * Checks whether the specified printer's MQTT service (port {@code 8883}) is reachable on the network.
     *
     * @param ip the printer IP address or hostname
     * @return {@code true} if port 8883 is reachable within {@link #DEFAULT_REACHABILITY_TIMEOUT_MS}
     */
    boolean isPrinterReachable(String ip);

    /**
     * Checks whether the specified printer's TLS camera service (default port {@code 6000}) is reachable.
     * Short-circuits immediately if the printer is currently in the offline retry cooldown window.
     *
     * @param ip   the printer IP address or hostname
     * @param port the camera TLS port (defaults to {@code 6000} if {@code <= 0})
     * @return {@code true} if the camera port is reachable within {@link #DEFAULT_REACHABILITY_TIMEOUT_MS}
     */
    boolean isPrinterCameraReachable(String ip, int port);

    /**
     * Checks whether a printer IP is currently in the offline retry cooldown window after a failed connection attempt.
     *
     * @param ip the printer IP address or hostname
     * @return {@code true} if a recent connection attempt failed within {@link #OFFLINE_RETRY_COOLDOWN_MS}
     */
    boolean isInOfflineCooldown(String ip);

    /**
     * Clears any cached offline retry backoff timestamp for the specified printer IP so the next query
     * immediately probes the printer.
     *
     * @param ip the printer IP address or hostname
     */
    void clearOfflineBackoff(String ip);

    /**
     * Disconnects and releases active MQTT clients and watchers for the specified printer IP.
     *
     * @param ip the printer IP address
     */
    void disconnectPrinter(String ip);

    /**
     * Closes all active printer MQTT connections and releases background watcher resources.
     */
    void closeAllConnections();

    /**
     * Clears any cached offline backoff for the printer and requests a fresh telemetry push over MQTT.
     * Intended for explicit user-initiated refresh actions.
     *
     * @param ip the printer IP address
     * @return map of printer telemetry and status statistics
     */
    Map<String, Object> forceRefreshPrinterStats(String ip);

    /**
     * Requests a fresh telemetry push from the printer over MQTT and returns updated statistics.
     *
     * @param ip the printer IP address
     * @return map of printer telemetry and status statistics
     */
    Map<String, Object> refreshPrinterStats(String ip);

    /**
     * Retrieves the latest cached or polled telemetry stats for the given printer.
     *
     * @param ip the printer IP address
     * @return map containing temperatures, speeds, print progress, AMS trays, and HMS alerts
     */
    Map<String, Object> getPrinterStats(String ip);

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
    Map<String, Object> decodeHmsError(Map<?, ?> hmsMap);

    /**
     * Inspects stats for HMS errors and publishes {@link BambuHmsAlertEvent} and {@link StaffArrayEvent}
     * for any newly detected error conditions.
     *
     * @param ip    the printer IP address
     * @param stats the printer statistics map containing {@code hms_errors}
     */
    void checkAndDispatchHmsAlerts(String ip, Map<String, Object> stats);

    /**
     * Inspects incoming MQTT telemetry for state transitions, job start/completion, filament runouts,
     * and thermal anomalies, dispatching real-time {@link StaffArrayEvent} items.
     *
     * @param ip     the printer IP address
     * @param report the live MQTT telemetry report
     */
    void checkAndDispatchTelemetryEvents(String ip, Report report);

    /**
     * Sets a simulated HMS error alert on the printer for testing and diagnosis.
     *
     * @param ip          the printer IP address
     * @param code        the HMS error code
     * @param description human-readable error description
     * @param severity    the error severity level
     * @return map with the updated alert configuration
     */
    Map<String, Object> setHmsAlert(String ip, String code, String description, String severity);

    /**
     * Clears all simulated HMS error alerts for the given printer.
     *
     * @param ip the printer IP address
     * @return map indicating clearing status
     */
    Map<String, Object> clearHmsAlert(String ip);

    /**
     * Checks whether the specified Bambu 3D printer is currently actively printing.
     *
     * @param ip the printer IPv4 address or hostname
     * @return {@code true} if the printer is in the {@code RUNNING} / {@code Printing} state
     */
    boolean isPrinterPrinting(String ip);

    /**
     * Returns the list of IP addresses/hostnames for all configured, non-ignored Bambu 3D printers
     * that are currently actively printing.
     *
     * @return list of actively printing printer IP addresses
     */
    List<String> getActivePrintingPrinterIps();

    /**
     * Sends a command to start printing a specified G-code file on the printer.
     *
     * @param ip       the printer IP address
     * @param filename the G-code filename on the printer's SD card
     * @return map with execution status
     */
    Map<String, Object> startPrintJob(String ip, String filename);

    /**
     * Sends a command to pause the active print job on the printer.
     *
     * @param ip the printer IP address
     * @return map with execution status
     */
    Map<String, Object> pausePrintJob(String ip);

    /**
     * Sends a command to resume a paused print job on the printer.
     *
     * @param ip the printer IP address
     * @return map with execution status
     */
    Map<String, Object> resumePrintJob(String ip);

    /**
     * Sends a command to stop and cancel the active print job on the printer.
     *
     * @param ip the printer IP address
     * @return map with execution status
     */
    Map<String, Object> stopPrintJob(String ip);

    /**
     * Creates a TLS video stream camera instance for the printer using default port 6000.
     *
     * @param ip the printer IP address
     * @return configured {@link TlsCamera} instance, or null if configuration is missing
     */
    TlsCamera createCamera(String ip);

    /**
     * Creates a TLS video stream camera instance for the printer on the specified port.
     *
     * @param ip   the printer IP address
     * @param port the camera TLS port
     * @return configured {@link TlsCamera} (ASeries or PSeries), or null if configuration is missing
     */
    TlsCamera createCamera(String ip, int port);

    /**
     * Controls the printer chamber light state.
     *
     * @param ip the printer IP address
     * @param on true to turn on, false to turn off
     * @return map with execution status
     */
    Map<String, Object> setChamberLight(String ip, boolean on);
}
