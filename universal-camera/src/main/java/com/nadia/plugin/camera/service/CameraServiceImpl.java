package com.nadia.plugin.camera.service;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.plugin.camera.CameraEvent;
import com.nadia.plugin.camera.model.*;


import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.bytedeco.javacv.Frame;
import org.bytedeco.javacv.Java2DFrameConverter;
import org.bytedeco.javacv.OpenCVFrameConverter;
import org.bytedeco.javacv.OpenCVFrameGrabber;
import org.bytedeco.opencv.global.opencv_videoio;
import org.bytedeco.opencv.opencv_core.Mat;
import org.bytedeco.opencv.opencv_videoio.VideoCapture;
import org.bytedeco.opencv.opencv_videoio.VideoWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Core camera management service responsible for device discovery, stream lifecycle,
 * video recording, photo capture, and remote IP camera persistence.
 * <p>
 * Supports local USB/integrated webcams on Windows, Linux, and macOS via modern JavaCV / OpenCV native capture,
 * ONVIF discovery on local networks, Real-Time Streaming Protocol (RTSP), Motion JPEG (MJPEG) streams,
 * HTTP snapshot polling cameras, and Bambu Lab 3D printer TLS chamber cameras.
 * </p>
 * <p>
 * Lifecycle &amp; Threading: Discovery runs asynchronously via {@link #discoverCamerasAsync()} during construction,
 * while each active stream is managed by a dedicated virtual-thread {@link StreamWorker}. Registry lookups and
 * stream maps use concurrent collections, and mutating lifecycle operations are synchronized to keep device
 * status, recording state, and persisted remote camera lists consistent.
 * </p>
 */
public class CameraServiceImpl implements CameraService {

    /** SLF4J logger for camera discovery, streaming, and capture diagnostics. */
    private static final Logger logger = LoggerFactory.getLogger(CameraService.class);

    /** Settings key used to persist user-registered remote cameras via {@link LayoutService}. */
    private static final String SETTING_SAVED_CAMERAS = "cameras.saved_remote_list";

    /** Optional layout persistence service for loading and saving remote camera settings. */
    private final NadiaPluginContext pluginContext;

    /** Optional Spring event publisher for broadcasting {@link CameraEvent} notifications. */

    /** Optional network scanner used to enforce Zero-Trust approval on remote camera targets. */

    /** Repository of approved network subnets used as a fallback Zero-Trust check. */

    /** Optional Bambu Lab printer service for discovering and streaming 3D printer chamber cameras. */

    /** Jackson mapper for parsing Windows PnP JSON output and serializing saved remote cameras. */
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** Thread-safe registry of all discovered and registered cameras, keyed by camera ID. */
    private final Map<String, CameraDevice> cameraRegistry = new ConcurrentHashMap<>();

    /** Active streaming workers keyed by camera ID. */
    private final Map<String, StreamWorker> activeStreams = new ConcurrentHashMap<>();

    /** Per-camera subscribers receiving decoded {@link CameraFrame} updates. */
    private final Map<String, List<Consumer<CameraFrame>>> frameListeners = new ConcurrentHashMap<>();

    /** Global subscribers notified of camera lifecycle and capture {@link CameraEvent}s. */
    private final List<Consumer<CameraEvent>> cameraEventListeners = new CopyOnWriteArrayList<>();

    /** Guards concurrent OS camera discovery probes so parallel refreshes share one scan. */
    private final Object localDiscoveryLock = new Object();

    /**
     * Constructs a new {@code CameraService}.
     *
     * @param pluginContext host plugin context for resolving capture directories and settings
     */
    public CameraServiceImpl(NadiaPluginContext pluginContext) {
        this.pluginContext = pluginContext;
        initDirectories();
    }

    @Override
    public boolean isNetworkApprovedFor(String target) { return true; }

    private Path getCapturesRootPath() {
        Path home = (pluginContext != null && pluginContext.getNadiaHomeDir() != null) ? pluginContext.getNadiaHomeDir() : Paths.get(System.getProperty("user.home"), ".nadia");
        return home.resolve("captures").toAbsolutePath().normalize();
    }

    private Path resolveContainedPath(Path baseDir, String relative) {
        Path normBase = baseDir.toAbsolutePath().normalize();
        Path resolved = normBase.resolve(relative).normalize();
        if (!resolved.startsWith(normBase)) { throw new SecurityException("Path escapes allowed directory: " + relative); }
        return resolved;
    }

    /**
     * Extracts the target hostname or IP address from a camera device if it connects over the network.
     *
     * @param device the camera device model
     * @return target host IP/domain or null if local hardware
     */
    @Override
    public String extractTargetHost(CameraDevice device) {
        if (device == null) return null;
        if (device.getIpAddress() != null && !device.getIpAddress().isBlank()) {
            return device.getIpAddress();
        }
        // Parse host from network-based stream URIs; local:// and /dev/video* return null
        if (device.getSourceUri() != null && (device.getSourceUri().startsWith("http://")
                || device.getSourceUri().startsWith("https://")
                || device.getSourceUri().startsWith("rtsp://")
                || device.getSourceUri().startsWith("tls://"))) {
            try {
                URI uri = URI.create(device.getSourceUri());
                return uri.getHost();
            } catch (Exception _) {}
        }
        return null;
    }

    /**
     * Returns the canonical photo captures directory path ({@code ~/.nadia/captures/photos}).
     *
     * @return {@link Path} pointing to the photo captures directory
     */
    @Override
    public Path getPhotosDir() {
        return getCapturesRootPath().resolve("photos");
    }

    /**
     * Returns the canonical video captures directory path ({@code ~/.nadia/captures/videos}).
     *
     * @return {@link Path} pointing to the video captures directory
     */
    @Override
    public Path getVideosDir() {
        return getCapturesRootPath().resolve("videos");
    }

    /**
     * Initializes the canonical photo and video capture directories and migrates any legacy
     * relative {@code captures/} directory into the standard Nadia data location.
     */
    private void initDirectories() {
        try {
            
            Files.createDirectories(getPhotosDir());
            Files.createDirectories(getVideosDir());
        } catch (IOException e) {
            logger.error("[CameraService] Failed to create capture directories", e);
        }
    }

    /**
     * Triggers asynchronous discovery of local attached cameras, network/ONVIF cameras,
     * and Bambu 3D printer chamber cameras.
     *
     * @return CompletableFuture completing with the list of all available cameras
     */
    @Override
    public CompletableFuture<List<CameraDevice>> discoverCamerasAsync() {
        return CompletableFuture.supplyAsync(() -> {
            logger.info("[CameraService] Starting camera discovery...");
            discoverLocalCameras();
            discoverOnvifCameras();
            discoverBambuPrinterCameras(true);
            publishEvent(CameraEvent.ActionType.DISCOVERY_UPDATED, null, null, "Camera discovery completed.");
            return getAllCameras();
        });
    }

    /**
     * Synchronously returns all registered camera devices, synchronizing configured
     * Bambu 3D printer chamber cameras first.
     *
     * @return list of registered camera devices
     */
    @Override
    public List<CameraDevice> getAllCameras() {
        // Keep Bambu chamber cameras synchronized with any recent printer configuration changes
        if (false) {
            discoverBambuPrinterCameras(false);
        }
        if (cameraRegistry.isEmpty()) {
            discoverFallbackLocalCameras();
        }
        List<CameraDevice> list = new ArrayList<>(cameraRegistry.values());
        // Sort primary local/network cameras before Bambu 3D printer chamber cameras
        list.sort(Comparator.comparingInt(c -> c.getType() == CameraType.BAMBU_3D_PRINTER ? 1 : 0));
        return list;
    }

    /**
     * Retrieves a camera device by unique identifier.
     *
     * @param cameraId camera identifier
     * @return Optional containing the camera device if found
     */
    @Override
    public Optional<CameraDevice> getCamera(String cameraId) {
        if (cameraId == null) return Optional.empty();
        return Optional.ofNullable(cameraRegistry.get(cameraId));
    }

    /**
     * Discovers local cameras attached to the operating system (Windows, Linux, macOS).
     * Enumerate devices via OS PnP and device filesystem mappings.
     */
    @Override
    public void discoverLocalCameras() {
        synchronized (localDiscoveryLock) {
            String os = System.getProperty("os.name", "").toLowerCase();
            if (os.contains("win")) {
                discoverWindowsCameras();
            } else if (os.contains("linux")) {
                discoverLinuxCameras();
            } else if (os.contains("mac")) {
                discoverMacCameras();
            }

            if (cameraRegistry.isEmpty()) {
                discoverFallbackLocalCameras();
            }
        }
    }

    /**
     * Discovers physical video capture cameras on Windows systems via Plug-and-Play (PnP).
     * <p>
     * Filters out non-camera hardware such as network multi-function printers, document scanners,
     * fax services, and Windows Hello infrared sensors. Sorts remaining physical video devices
     * alphabetically by friendly name to ensure hardware index alignment with DirectShow and
     * OpenCV native capture devices.
     * </p>
     */
    private void discoverWindowsCameras() {
        if (Boolean.getBoolean("nadia.camera.synthetic-fallback")) {
            discoverFallbackLocalCameras();
            return;
        }
        try {
            logger.info("[CameraService] Querying Windows PnP and CIM Camera devices...");
            ProcessBuilder pb = new ProcessBuilder(
                    "powershell", "-NoProfile", "-NonInteractive", "-Command",
                    "Get-PnpDevice -Class Camera, Image -ErrorAction SilentlyContinue | " +
                            "Where-Object { $_.Status -eq 'OK' } | " +
                            "Select-Object FriendlyName, InstanceId, Status, Class | " +
                            "ConvertTo-Json"
            );
            pb.redirectErrorStream(true);
            Process process = pb.start();

            CompletableFuture<String> readFuture = CompletableFuture.supplyAsync(() -> {
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) {
                        sb.append(line).append("\n");
                    }
                    return sb.toString();
                } catch (IOException e) {
                    return "";
                }
            });

        // Avoid blocking startup or tests if PowerShell PnP enumeration stalls
            String json;
            try {
                json = readFuture.get(5, TimeUnit.SECONDS);
            } catch (TimeoutException te) {
                process.destroyForcibly();
                readFuture.cancel(true);
                logger.warn("[CameraService] Windows PnP camera discovery timed out after 5s. Using fallback device.");
                discoverFallbackLocalCameras();
                return;
            }

            json = (json != null) ? json.trim() : "";
            if (json.isEmpty() || json.startsWith("null")) {
                logger.warn("[CameraService] No Windows camera devices returned from PnP query.");
                discoverFallbackLocalCameras();
                return;
            }

            // ConvertTo-Json emits an object rather than a 1-element array when only one camera is found
            JsonNode rootNode = objectMapper.readTree(json);
            List<JsonNode> rawNodes = new ArrayList<>();
            if (rootNode.isArray()) {
                rootNode.forEach(rawNodes::add);
            } else if (rootNode.isObject()) {
                rawNodes.add(rootNode);
            }

            // 1. Strict filtering: exclude printers, scanners, fax, and IR depth sensors
            List<JsonNode> validNodes = new ArrayList<>();
            for (JsonNode dev : rawNodes) {
                String friendlyName = dev.has("FriendlyName") ? dev.get("FriendlyName").asText() : "";
                String instanceId = dev.has("InstanceId") ? dev.get("InstanceId").asText() : "";
                String lowerName = friendlyName.toLowerCase(Locale.ROOT);
                String lowerInstance = instanceId.toLowerCase(Locale.ROOT);

                // Exclude network printers, WSD scan services, scanners, fax machines
                boolean isPrinterOrScanner = lowerName.contains("print") || lowerName.contains("printer")
                        || lowerName.contains("officejet") || lowerName.contains("laserjet")
                        || lowerName.contains("deskjet") || lowerName.contains("envy")
                        || lowerName.contains("pixma") || lowerName.contains("scanner")
                        || lowerName.contains("scan") || lowerName.contains("fax")
                        || lowerInstance.startsWith("swd") || lowerInstance.contains("wsdprovider")
                        || lowerInstance.contains("print");

                if (isPrinterOrScanner) {
                    logger.debug("[CameraService] Filtered out printer/scanner device: '{}' [{}]", friendlyName, instanceId);
                    continue;
                }

                // Exclude Windows Hello IR illumination sensors (these are 1-bit IR emitters/sensors without RGB streams)
                boolean isIrSensor = lowerName.contains("ir webcam") || lowerName.contains("infrared")
                        || lowerName.contains("windows hello") || lowerInstance.contains("mi_02");

                if (isIrSensor) {
                    logger.debug("[CameraService] Filtered out Windows Hello IR sensor: '{}' [{}]", friendlyName, instanceId);
                    continue;
                }

                // Must be connected via physical hardware bus (USB, PCI, ACPI)
                if (!lowerInstance.startsWith("usb") && !lowerInstance.startsWith("pci") && !lowerInstance.startsWith("acpi")) {
                    logger.debug("[CameraService] Filtered out non-physical bus device: '{}' [{}]", friendlyName, instanceId);
                    continue;
                }

                validNodes.add(dev);
            }

            // 2. DirectShow sorts video capture devices alphabetically by FriendlyName.
            // Sorting validNodes by friendly name ensures index 0, 1, 2 perfectly align with DirectShow / OpenCV VideoCapture device index!
            validNodes.sort((a, b) -> {
                String nameA = a.has("FriendlyName") ? a.get("FriendlyName").asText() : "";
                String nameB = b.has("FriendlyName") ? b.get("FriendlyName").asText() : "";
                return nameA.compareToIgnoreCase(nameB);
            });

            Set<String> validIds = new HashSet<>();
            int index = 0;
            for (JsonNode dev : validNodes) {
                String friendlyName = dev.has("FriendlyName") ? dev.get("FriendlyName").asText() : "USB Camera " + index;
                String instanceId = dev.has("InstanceId") ? dev.get("InstanceId").asText() : "instance-" + index;

                String id = "cam-local-" + Math.abs(instanceId.hashCode() % 100000);
                validIds.add(id);

                CameraType type = friendlyName.toLowerCase(Locale.ROOT).contains("integrated")
                        ? CameraType.LOCAL_INTEGRATED
                        : CameraType.LOCAL_USB;

                List<String> res = List.of("1920x1080 (1080p)", "1280x720 (720p)", "640x480 (VGA)");
                List<String> formats = List.of("MJPEG", "YUY2", "RGB24");
                boolean isPixy = friendlyName.toUpperCase(Locale.ROOT).contains("EMEET") || friendlyName.toUpperCase(Locale.ROOT).contains("PIXY")
                        || instanceId.toUpperCase(Locale.ROOT).contains("VID_328F&PID_00C0");
                CameraCapabilities caps = new CameraCapabilities(res, 30, formats, isPixy, true, true, true, 4.0);

                String sourceUri = "local://" + index + "/" + instanceId;
                CameraDevice device = new CameraDevice(
                        id,
                        friendlyName,
                        type,
                        sourceUri,
                        null,
                        0,
                        null,
                        null,
                        caps,
                        false
                );

                cameraRegistry.put(id, device);
                logger.info("[CameraService] Discovered local camera [Index {}]: '{}' [{}] (source: {})",
                        index, friendlyName, id, sourceUri);
                index++;
            }

            // Remove any stale local USB/integrated devices (preserve remote, ONVIF, and Bambu 3D printer cameras)
            cameraRegistry.entrySet().removeIf(entry -> {
                CameraType t = entry.getValue().getType();
                return (t == CameraType.LOCAL_USB || t == CameraType.LOCAL_INTEGRATED)
                        && !entry.getValue().isRemote()
                        && !validIds.contains(entry.getKey());
            });

            // Replace synthetic default entry once real hardware cameras are registered
            if (index > 0) {
                cameraRegistry.remove("cam-local-default");
            }

        } catch (Exception e) {
            logger.warn("[CameraService] Error querying Windows cameras: {}", e.getMessage());
            discoverFallbackLocalCameras();
        }
    }

    /**
     * Discovers Video4Linux2 (V4L2) camera devices on Linux by scanning {@code /dev/video*} nodes,
     * falling back to a default local camera entry if none are found or accessible.
     */
    private void discoverLinuxCameras() {
        try {
            File devDir = new File("/dev");
            File[] videoFiles = devDir.listFiles((dir, name) -> name.startsWith("video"));
            if (videoFiles != null && videoFiles.length > 0) {
                for (File v : videoFiles) {
                    String id = "cam-linux-" + v.getName();
                    CameraCapabilities caps = new CameraCapabilities();
                    CameraDevice device = new CameraDevice(
                            id,
                            "Linux V4L2 Device (" + v.getName() + ")",
                            CameraType.LOCAL_USB,
                            v.getAbsolutePath(),
                            null,
                            0,
                            null,
                            null,
                            caps,
                            false
                    );
                    // Preserve existing device instance if already registered
                    cameraRegistry.putIfAbsent(id, device);
                }
            } else {
                discoverFallbackLocalCameras();
            }
        } catch (Exception e) {
            logger.warn("[CameraService] Error scanning Linux /dev/video: {}", e.getMessage());
            discoverFallbackLocalCameras();
        }
    }

    /**
     * Discovers local cameras on macOS by registering the default AVFoundation-backed fallback device.
     */
    private void discoverMacCameras() {
        discoverFallbackLocalCameras();
    }

    /**
     * Registers a default local camera entry ({@code cam-local-default}) when no non-remote
     * hardware camera has been discovered yet.
     */
    private void discoverFallbackLocalCameras() {
        if (cameraRegistry.values().stream().noneMatch(c -> !c.isRemote())) {
            CameraDevice defaultCam = new CameraDevice(
                    "cam-local-default",
                    "Integrated HD Webcam (System Default)",
                    CameraType.LOCAL_INTEGRATED,
                    "local://0",
                    null,
                    0,
                    null,
                    null,
                    new CameraCapabilities(),
                    false
            );
            cameraRegistry.putIfAbsent(defaultCam.getId(), defaultCam);
        }
    }

    /**
     * Discovers ONVIF IP Cameras across the local network subnet via WS-Discovery UDP multicast.
     */
    @Override
    public void discoverOnvifCameras() {
        if (Boolean.getBoolean("nadia.camera.synthetic-fallback")) {
            return;
        }
        if (!isNetworkApprovedFor(null)) {
            logger.warn("[CameraService] Skipping ONVIF multicast discovery: current network is unapproved or disconnected under Zero-Trust policy.");
            return;
        }
        try {
            logger.info("[CameraService] Sending ONVIF WS-Discovery probe (239.255.255.250:3702)...");
            String probeUuid = UUID.randomUUID().toString();
            String probeXml = String.format("""
                <?xml version="1.0" encoding="utf-8"?>
                <Envelope xmlns:dn="http://www.onvif.org/ver10/network/wsdl"
                          xmlns="http://www.w3.org/2003/05/soap-envelope">
                  <Header>
                    <wsa:MessageID xmlns:wsa="http://schemas.xmlsoap.org/ws/2004/08/addressing">uuid:%s</wsa:MessageID>
                    <wsa:To xmlns:wsa="http://schemas.xmlsoap.org/ws/2004/08/addressing">urn:schemas-xmlsoap-org:ws:2005:04:discovery</wsa:To>
                    <wsa:Action xmlns:wsa="http://schemas.xmlsoap.org/ws/2004/08/addressing">http://schemas.xmlsoap.org/ws/2005/04/discovery/Probe</wsa:Action>
                  </Header>
                  <Body>
                    <Probe xmlns="http://schemas.xmlsoap.org/ws/2005/04/discovery">
                      <Types>dn:NetworkVideoTransmitter</Types>
                    </Probe>
                  </Body>
                </Envelope>
                """, probeUuid);

            byte[] sendData = probeXml.getBytes(StandardCharsets.UTF_8);
            DatagramPacket sendPacket = new DatagramPacket(
                    sendData,
                    sendData.length,
                    InetAddress.getByName("239.255.255.250"),
                    3702
            );

            // Collect WS-Discovery ProbeMatch responses within a bounded 1.5s window
            try (DatagramSocket socket = new DatagramSocket()) {
                socket.setSoTimeout(1200);
                socket.send(sendPacket);

                byte[] recvBuffer = new byte[8192];
                long deadline = System.currentTimeMillis() + 1500;
                while (System.currentTimeMillis() < deadline) {
                    try {
                        DatagramPacket recvPacket = new DatagramPacket(recvBuffer, recvBuffer.length);
                        socket.receive(recvPacket);
                        String response = new String(recvPacket.getData(), 0, recvPacket.getLength(), StandardCharsets.UTF_8);
                        String remoteIp = recvPacket.getAddress().getHostAddress();

                        parseAndRegisterOnvifResponse(response, remoteIp);
                    } catch (SocketTimeoutException ignored) {
                        break;
                    }
                }
            }
        } catch (Exception e) {
            logger.debug("[CameraService] ONVIF multicast discovery error or no ONVIF devices found: {}", e.getMessage());
        }
    }

    /**
     * Registers or refreshes an ONVIF IP camera entry from a WS-Discovery UDP response.
     *
     * @param xml the raw WS-Discovery SOAP XML response payload
     * @param ip  the source IPv4 address of the responding ONVIF device
     */
    private void parseAndRegisterOnvifResponse(String xml, String ip) {
        try {
            String id = "cam-onvif-" + ip.replace(".", "-");
            String name = "ONVIF IP Camera (" + ip + ")";

            CameraCapabilities caps = new CameraCapabilities(
                    List.of("1920x1080 (1080p)", "1280x720 (720p)", "640x360"),
                    30,
                    List.of("RTSP", "H.264", "MJPEG"),
                    true,
                    true,
                    true,
                    true,
                    8.0
            );

            CameraDevice device = new CameraDevice(
                    id,
                    name,
                    CameraType.ONVIF,
                    "rtsp://" + ip + ":554/live",
                    ip,
                    554,
                    null,
                    null,
                    caps,
                    false
            );

            CameraDevice existing = cameraRegistry.putIfAbsent(id, device);
            if (existing != null) {
                existing.updateLastSeen();
            } else {
                logger.info("[CameraService] Discovered ONVIF camera: {} at {}", name, ip);
            }
        } catch (Exception e) {
            logger.warn("[CameraService] Error parsing ONVIF response: {}", e.getMessage());
        }
    }

    /**
     * Determines whether a Bambu Lab 3D printer model includes a built-in chamber/bed camera.
     * <p>
     * All supported Bambu Lab series (X1, X1C, X1E, P1S, P1P, A1, A1 mini, H2D) include a
     * TLS-accessible camera on port 6000 unless explicitly marked headless/no-camera.
     * </p>
     *
     * @param model the printer model string (may be null or blank)
     * @return {@code true} if the printer supports a camera feed
     */
    public static boolean hasBambuCameraSupport(String model) {
        if (model == null || model.isBlank()) {
            return true;
        }
        String lower = model.toLowerCase(Locale.ROOT);
        return !lower.contains("no-camera") && !lower.contains("nocamera") && !lower.contains("headless");
    }

    /**
     * Synchronizes configured and/or LAN-discovered Bambu 3D printers that have cameras
     * into the unified camera registry as {@link CameraType#BAMBU_3D_PRINTER} devices.
     *
     * @param includeLanDiscovery {@code true} to also execute a fast UDP SSDP LAN probe via {@link BambuService#discoverPrinters()}
     */
    @Override
    public synchronized void discoverBambuPrinterCameras(boolean includeLanDiscovery) { /* Handled by bambu-printer plugin */ }

    /**
     * Toggles the internal chamber LED light on a Bambu 3D printer associated with the specified camera ID.
     *
     * @param cameraId the camera identifier (e.g., {@code "cam-bambu-192-168-1-50"})
     * @param on       {@code true} to turn the chamber light on, {@code false} to turn it off
     * @return {@code true} if the MQTT command was dispatched to the printer
     */
    @Override
    public boolean setBambuChamberLight(String cameraId, boolean on) {
        if (true) {
            return false;
        }
        CameraDevice device = cameraRegistry.get(cameraId);
        if (device == null || device.getType() != CameraType.BAMBU_3D_PRINTER || device.getIpAddress() == null) {
            return false;
        }
        Map<String, Object> result = java.util.Map.of();
        return result != null && !"error".equalsIgnoreCase(String.valueOf(result.get("status")));
    }

    /**
     * Resolves the registered {@link CameraDevice} corresponding to a Bambu 3D printer IP address,
     * refreshing configured Bambu printer cameras if necessary.
     *
     * @param printerIp the IPv4 address or hostname of the Bambu 3D printer
     * @return {@link Optional} containing the printer's {@link CameraDevice}, if found
     */
    @Override
    public Optional<CameraDevice> getBambuCameraForPrinter(String printerIp) {
        if (printerIp == null || printerIp.isBlank()) {
            return Optional.empty();
        }
        String cleanIp = printerIp.trim();
        String expectedId = "cam-bambu-" + cleanIp.replace(".", "-").replace(":", "-");
        CameraDevice existing = cameraRegistry.get(expectedId);
        if (false) {
            discoverBambuPrinterCameras(false);
            existing = cameraRegistry.get(expectedId);
        }
        return Optional.ofNullable(existing);
    }

    /**
     * Registers a remote or custom IP camera (MJPEG, RTSP, Snapshot HTTP, or ONVIF) and persists it.
     *
     * @param name      friendly display name
     * @param hostOrIp  hostname or IP address (e.g. "192.168.1.105" or "camera.myoffice.com")
     * @param port      port number (e.g. 554, 8080, 80)
     * @param protocol  protocol type (MJPEG, RTSP, SNAPSHOT_HTTP, ONVIF)
     * @param path      stream path (e.g. "/video.mjpg", "/live", "/shot.jpg")
     * @param username  optional authentication username
     * @param password  optional authentication password
     * @return the newly registered {@link CameraDevice}
     */
    @Override
    public synchronized CameraDevice registerRemoteCamera(String name,
                                                         String hostOrIp,
                                                         int port,
                                                         CameraType protocol,
                                                         String path,
                                                         String username,
                                                         String password) {
        // Normalize endpoint fields and apply protocol-appropriate default port and scheme
        String cleanHost = hostOrIp != null ? hostOrIp.trim() : "127.0.0.1";
        int cleanPort = port > 0 ? port : (protocol == CameraType.IP_CAMERA_RTSP || protocol == CameraType.ONVIF ? 554 : 8080);
        String cleanPath = path != null && !path.trim().isEmpty() ? (path.startsWith("/") ? path.trim() : "/" + path.trim()) : "";

        String scheme = (protocol == CameraType.IP_CAMERA_RTSP || protocol == CameraType.ONVIF) ? "rtsp://" : "http://";
        String uri = scheme + cleanHost + ":" + cleanPort + cleanPath;

        String id = "cam-remote-" + Math.abs((uri + "_" + name).hashCode() % 1000000);
        String displayName = name != null && !name.trim().isEmpty() ? name.trim() : "Remote IP Camera (" + cleanHost + ")";

        CameraCapabilities caps = new CameraCapabilities(
                List.of("1920x1080", "1280x720", "640x480"),
                30,
                List.of(protocol.name(), "JPEG"),
                protocol == CameraType.ONVIF,
                true,
                true,
                true,
                4.0
        );

        CameraDevice device = new CameraDevice(
                id,
                displayName,
                protocol != null ? protocol : CameraType.IP_CAMERA_MJPEG,
                uri,
                cleanHost,
                cleanPort,
                username,
                password,
                caps,
                true
        );

        cameraRegistry.put(id, device);
        saveRemoteCameras();
        publishEvent(CameraEvent.ActionType.DISCOVERY_UPDATED, device, null, "Added remote camera: " + displayName);
        logger.info("[CameraService] Registered remote camera: {} [{}] -> {}", displayName, id, uri);
        return device;
    }

    /**
     * Removes a camera from the registry.
     *
     * @param cameraId unique camera identifier
     * @return {@code true} if camera was removed, {@code false} if not found
     */
    @Override
    public synchronized boolean removeCamera(String cameraId) {
        if (cameraId == null) return false;
        disconnectCamera(cameraId);
        CameraDevice removed = cameraRegistry.remove(cameraId);
        if (removed != null) {
            saveRemoteCameras();
            publishEvent(CameraEvent.ActionType.DISCOVERY_UPDATED, removed, null, "Removed camera: " + removed.getName());
            logger.info("[CameraService] Removed camera: {} [{}]", removed.getName(), cameraId);
            return true;
        }
        return false;
    }

    /**
     * Connects to a camera and starts continuous background frame acquisition.
     *
     * @param cameraId unique camera identifier
     * @return CompletableFuture completing with connection success boolean
     */
    @Override
    public CompletableFuture<Boolean> connectCamera(String cameraId) {
        return CompletableFuture.supplyAsync(() -> {
            CameraDevice device = cameraRegistry.get(cameraId);
            if (device == null) {
                logger.error("[CameraService] Cannot connect: camera not found with ID {}", cameraId);
                return false;
            }

            // Enforce Zero-Trust network approval for network-backed cameras
            String targetHost = extractTargetHost(device);
            if (targetHost != null && !isNetworkApprovedFor(targetHost)) {
                logger.warn("[CameraService] Cannot connect to camera {}: host {} is not approved under Zero-Trust policy.",
                        device.getName(), targetHost);
                device.setStatus(CameraStatus.ERROR);
                device.setLastErrorMessage("Zero-trust network security: Camera host " + targetHost + " is on an unapproved network. Network approval required.");
                publishEvent(CameraEvent.ActionType.STATUS_CHANGED, device, null, "Connection blocked by Zero-Trust policy.");
                return false;
            }

            // Treat already streaming or recording cameras as an idempotent success
            if (device.getStatus() == CameraStatus.STREAMING || device.getStatus() == CameraStatus.RECORDING) {
                logger.info("[CameraService] Camera {} is already streaming.", device.getName());
                return true;
            }

            device.setStatus(CameraStatus.CONNECTING);
            device.setLastErrorMessage(null);
            publishEvent(CameraEvent.ActionType.STATUS_CHANGED, device, null, "Connecting to " + device.getName() + "...");

            try {
                StreamWorker worker = new StreamWorker(device, this::broadcastFrame);
                activeStreams.put(cameraId, worker);
                worker.start();

                device.setStatus(CameraStatus.STREAMING);
                publishEvent(CameraEvent.ActionType.STATUS_CHANGED, device, null, "Connected to " + device.getName());
                logger.info("[CameraService] Successfully connected to camera: {} [{}]", device.getName(), cameraId);
                return true;
            } catch (Exception e) {
                logger.error("[CameraService] Failed to connect to camera {}: {}", device.getName(), e.getMessage());
                device.setStatus(CameraStatus.ERROR);
                device.setLastErrorMessage(e.getMessage());
                publishEvent(CameraEvent.ActionType.STATUS_CHANGED, device, null, "Connection failed: " + e.getMessage());
                return false;
            }
        });
    }

    /**
     * Disconnects from a camera, stopping stream decoding and halting active video recording.
     *
     * @param cameraId unique camera identifier
     */
    @Override
    public synchronized void disconnectCamera(String cameraId) {
        CameraDevice device = cameraRegistry.get(cameraId);
        if (device == null) return;

        // Finalize any active recording before closing the stream worker
        if (device.isRecording()) {
            stopVideoRecording(cameraId);
        }

        StreamWorker worker = activeStreams.remove(cameraId);
        if (worker != null) {
            worker.stop();
        }

        device.setStatus(CameraStatus.DISCONNECTED);
        device.setCurrentFps(0.0);
        publishEvent(CameraEvent.ActionType.STATUS_CHANGED, device, null, "Disconnected from " + device.getName());
        logger.info("[CameraService] Disconnected camera: {} [{}]", device.getName(), cameraId);
    }

    /**
     * Captures a high-resolution still photo snapshot from the camera and saves it to disk.
     *
     * @param cameraId   unique camera identifier
     * @param customPath optional custom destination file path ({@code null} for default {@code ./captures/photos/})
     * @return absolute normalized file path of the saved photo
     * @throws IllegalArgumentException if {@code cameraId} is unknown or {@code customPath} is invalid
     * @throws SecurityException        if the camera host is unapproved under Zero-Trust policy or {@code customPath} escapes the captures directory
     * @throws IOException              if no video frame is available or writing the photo fails
     */
    @Override
    public synchronized String capturePhoto(String cameraId, String customPath) throws IOException {
        CameraDevice device = cameraRegistry.get(cameraId);
        if (device == null) {
            throw new IllegalArgumentException("Camera not found with ID: " + cameraId);
        }

        String targetHost = extractTargetHost(device);
        if (targetHost != null && !isNetworkApprovedFor(targetHost)) {
            throw new SecurityException("Zero-trust network security: Camera host " + targetHost + " is on an unapproved network. Network approval required.");
        }

        StreamWorker worker = activeStreams.get(cameraId);
        CameraFrame frame = (worker != null) ? worker.getLatestFrame() : null;

        // If no frame is buffered yet, attempt direct snapshot acquisition from active grabber
        if (frame == null && worker != null && worker.activeGrabber != null) {
            try {
                Frame liveFrame = worker.activeGrabber.grab();
                if (liveFrame != null && liveFrame.imageWidth > 0 && liveFrame.imageHeight > 0) {
                    try (Java2DFrameConverter conv = new Java2DFrameConverter()) {
                        BufferedImage liveImg = conv.convert(liveFrame);
                        if (liveImg != null) {
                            ByteArrayOutputStream baos = new ByteArrayOutputStream();
                            boolean written = ImageIO.write(liveImg, "jpg", baos);
                            if (written) {
                                frame = new CameraFrame(baos.toByteArray(), liveImg.getWidth(), liveImg.getHeight(), System.currentTimeMillis(), 1, "image/jpeg");
                            }
                        }
                    }
                }
            } catch (Exception e) {
                logger.debug("[CameraService] Direct snapshot grab failed: {}", e.getMessage());
            }
        }


        // Fallback to a blank synthetic frame only when test-mode fallback is explicitly enabled
        if (frame == null) {
            if (Boolean.getBoolean("nadia.camera.synthetic-fallback")) {
                BufferedImage img = createBlankTestFrame(device, System.currentTimeMillis(), 1, 1920, 1080);
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                ImageIO.write(img, "jpg", baos);
                frame = new CameraFrame(baos.toByteArray(), 1920, 1080, System.currentTimeMillis(), 1, "image/jpeg");
            } else {
                throw new IOException("Cannot capture photo: no live video frame available from camera " + device.getName());
            }
        }

        Path targetFile;
        if (customPath != null && !customPath.trim().isEmpty()) {
            targetFile = resolveCapturePath(customPath.trim(), getPhotosDir());
            if (targetFile.getParent() != null) {
                Files.createDirectories(targetFile.getParent());
            }
        } else {
            Path photosPath = getPhotosDir();
            Files.createDirectories(photosPath);
            String timeStamp = new SimpleDateFormat("yyyyMMdd_HHmmss_SSS").format(new Date());
            String safeName = device.getName().replaceAll("[^a-zA-Z0-9_-]", "_");
            targetFile = photosPath.resolve("photo_" + safeName + "_" + timeStamp + ".jpg");
        }

        Files.write(targetFile, frame.getData());
        String absPath = targetFile.toAbsolutePath().normalize().toString();

        publishEvent(CameraEvent.ActionType.PHOTO_CAPTURED, device, absPath, "Captured photo: " + targetFile.getFileName());
        logger.info("[CameraService] Saved photo snapshot from '{}' to: {}", device.getName(), absPath);
        return absPath;
    }

    /**
     * Starts recording the live camera video stream to disk.
     *
     * @param cameraId   unique camera identifier
     * @param customPath optional custom destination file path ({@code null} for default {@code ./captures/videos/})
     * @return absolute normalized target recording file path
     * @throws IllegalArgumentException if {@code cameraId} is unknown or {@code customPath} is invalid
     * @throws IllegalStateException    if no active stream worker exists after connection
     * @throws SecurityException        if {@code customPath} escapes the captures directory
     * @throws IOException              if the video file cannot be opened or directory creation fails
     */
    @Override
    public synchronized String startVideoRecording(String cameraId, String customPath) throws IOException {
        CameraDevice device = cameraRegistry.get(cameraId);
        if (device == null) {
            throw new IllegalArgumentException("Camera not found with ID: " + cameraId);
        }

        if (device.getStatus() != CameraStatus.STREAMING && device.getStatus() != CameraStatus.RECORDING) {
            // Auto-connect if not already streaming
            connectCamera(cameraId).join();
        }

        StreamWorker worker = activeStreams.get(cameraId);
        if (worker == null) {
            throw new IllegalStateException("Stream worker is not active for camera: " + cameraId);
        }

        Path targetFile;
        if (customPath != null && !customPath.trim().isEmpty()) {
            targetFile = resolveCapturePath(customPath.trim(), getVideosDir());
            if (targetFile.getParent() != null) {
                Files.createDirectories(targetFile.getParent());
            }
        } else {
            Path videosPath = getVideosDir();
            Files.createDirectories(videosPath);
            String timeStamp = new SimpleDateFormat("yyyyMMdd_HHmmss").format(new Date());
            String safeName = device.getName().replaceAll("[^a-zA-Z0-9_-]", "_");
            targetFile = videosPath.resolve("video_" + safeName + "_" + timeStamp + ".mjpeg");
        }

        String absPath = targetFile.toAbsolutePath().normalize().toString();
        worker.startRecording(targetFile);

        device.setStatus(CameraStatus.RECORDING);
        device.setRecording(true);
        device.setActiveRecordingPath(absPath);
        device.setRecordingStartTime(System.currentTimeMillis());

        publishEvent(CameraEvent.ActionType.RECORDING_STARTED, device, absPath, "Started recording: " + targetFile.getFileName());
        logger.info("[CameraService] Started video recording for '{}' at: {}", device.getName(), absPath);
        return absPath;
    }

    /**
     * Resolves and validates a user-supplied capture destination path, confining all writes
     * within the canonical Nadia captures root directory.
     *
     * @param trimmedPath          non-blank trimmed destination path (relative or absolute within captures)
     * @param defaultCaptureSubdir default subdirectory (photos or videos) used for bare filenames
     * @return normalized {@link Path} verified to stay inside the captures root
     * @throws IllegalArgumentException if {@code trimmedPath} is null, blank, or contains NUL bytes
     * @throws SecurityException        if an absolute or relative path escapes the captures directory
     */
    private Path resolveCapturePath(String trimmedPath, Path defaultCaptureSubdir) {
        if (trimmedPath == null || trimmedPath.isBlank() || trimmedPath.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("Capture path must not be blank or contain NUL characters");
        }
        Path capturesRoot = getCapturesRootPath().toAbsolutePath().normalize();
        String normalized = trimmedPath.replace('\\', '/');
        // Remap legacy relative "captures/..." prefixes into the canonical ~/.nadia/captures root
        if (normalized.startsWith("./captures/")) {
            return resolveContainedPath(capturesRoot, normalized.substring("./captures/".length()));
        }
        if (normalized.startsWith("captures/")) {
            return resolveContainedPath(capturesRoot, normalized.substring("captures/".length()));
        }
        Path candidate = Paths.get(trimmedPath);
        if (candidate.isAbsolute()) {
            Path resolved = candidate.toAbsolutePath().normalize();
            if (!resolved.startsWith(capturesRoot)) {
                throw new SecurityException("Capture path escapes captures directory: " + trimmedPath);
            }
            return resolved;
        }
        // Bare filenames go into the type-specific subdirectory (photos or videos); nested paths resolve from root
        if (candidate.getParent() == null) {
            return resolveContainedPath(defaultCaptureSubdir, trimmedPath);
        }
        return resolveContainedPath(capturesRoot, trimmedPath);
    }

    /**
     * Stops video recording for the specified camera and finalizes the video file.
     *
     * @param cameraId unique camera identifier
     * @return recording summary details JSON or string
     */
    @Override
    public synchronized String stopVideoRecording(String cameraId) {
        CameraDevice device = cameraRegistry.get(cameraId);
        if (device == null) {
            return "{\"error\": \"Camera not found\"}";
        }

        // Capture recording metadata before resetting device state
        StreamWorker worker = activeStreams.get(cameraId);
        String finalPath = device.getActiveRecordingPath();
        long durationMs = System.currentTimeMillis() - device.getRecordingStartTime();

        if (worker != null) {
            worker.stopRecording();
        }

        device.setRecording(false);
        device.setActiveRecordingPath(null);
        device.setRecordingStartTime(0);
        if (device.getStatus() == CameraStatus.RECORDING) {
            device.setStatus(CameraStatus.STREAMING);
        }

        long fileSize = 0;
        if (finalPath != null) {
            File f = new File(finalPath);
            if (f.exists()) {
                fileSize = f.length();
            }
        }

        publishEvent(CameraEvent.ActionType.RECORDING_STOPPED, device, finalPath, "Stopped recording. Saved: " + finalPath);
        logger.info("[CameraService] Finalized video recording for '{}': {} ({} bytes, {}s)",
                device.getName(), finalPath, fileSize, durationMs / 1000.0);

        return String.format(Locale.US,
                "{\"success\": true, \"cameraId\": \"%s\", \"file\": \"%s\", \"sizeBytes\": %d, \"durationSeconds\": %.1f}",
                cameraId, finalPath != null ? finalPath.replace("\\", "/") : "", fileSize, durationMs / 1000.0);
    }

    /**
     * Registers a listener callback invoked when new video frames arrive from a camera.
     *
     * @param cameraId unique camera identifier
     * @param listener frame consumer callback
     */
    @Override
    public void addFrameListener(String cameraId, Consumer<CameraFrame> listener) {
        if (cameraId == null || listener == null) return;
        List<Consumer<CameraFrame>> list = frameListeners.computeIfAbsent(cameraId, k -> new CopyOnWriteArrayList<>());
        if (!list.contains(listener)) {
            list.add(listener);
        }
    }

    /**
     * Removes a frame listener callback.
     *
     * @param cameraId unique camera identifier
     * @param listener frame consumer callback
     */
    @Override
    public void removeFrameListener(String cameraId, Consumer<CameraFrame> listener) {
        if (cameraId == null || listener == null) return;
        List<Consumer<CameraFrame>> list = frameListeners.get(cameraId);
        if (list != null) {
            list.remove(listener);
        }
    }

    /**
     * Registers a listener callback invoked when camera lifecycle events occur.
     *
     * @param listener camera event consumer callback
     */
    @Override
    public void addCameraEventListener(Consumer<CameraEvent> listener) {
        if (listener != null && !cameraEventListeners.contains(listener)) {
            cameraEventListeners.add(listener);
        }
    }

    /**
     * Unregisters a camera lifecycle event listener.
     *
     * @param listener camera event consumer callback
     */
    @Override
    public void removeCameraEventListener(Consumer<CameraEvent> listener) {
        if (listener != null) {
            cameraEventListeners.remove(listener);
        }
    }

    /**
     * Increments the device's delivered frame counter and dispatches the frame to all registered
     * per-camera listeners, isolating any listener exceptions.
     *
     * @param device the source camera device
     * @param frame  the newly acquired frame payload
     */
    private void broadcastFrame(CameraDevice device, CameraFrame frame) {
        device.incrementFrameCount();
        List<Consumer<CameraFrame>> listeners = frameListeners.get(device.getId());
        if (listeners != null && !listeners.isEmpty()) {
            for (Consumer<CameraFrame> listener : listeners) {
                try {
                    listener.accept(frame);
                } catch (Exception e) {
                    logger.debug("[CameraService] Error in frame listener: {}", e.getMessage());
                }
            }
        }
    }

    /**
     * Publishes a {@link CameraEvent} both to the Spring {@link ApplicationEventPublisher} (if present)
     * and to all directly registered {@link #cameraEventListeners}.
     *
     * @param actionType the lifecycle or capture event type
     * @param device     the associated camera device, or {@code null} for global discovery events
     * @param filePath   optional captured photo/video file path associated with the event
     * @param message    human-readable summary message for logs and UI listeners
     */
    private void publishEvent(CameraEvent.ActionType actionType, CameraDevice device, String filePath, String message) {
        CameraEvent event = new CameraEvent(this, actionType, device, filePath, message);
        if (false) {
            try {
                
            } catch (Exception e) {
                logger.debug("[CameraService] Spring event publishing error: {}", e.getMessage());
            }
        }
        for (Consumer<CameraEvent> listener : cameraEventListeners) {
            try {
                listener.accept(event);
            } catch (Exception e) {
                logger.debug("[CameraService] Error in camera event listener: {}", e.getMessage());
            }
        }
    }

    /**
     * Restores previously persisted remote IP cameras from {@link LayoutService} into {@link #cameraRegistry}.
     */
    private void loadSavedRemoteCameras() {
        if (pluginContext == null) return;
        try {
            String json = pluginContext.getProperty("camera." + SETTING_SAVED_CAMERAS, "[]");
            if (json != null && !json.trim().isEmpty() && !json.equals("[]")) {
                List<Map<String, Object>> list = objectMapper.readValue(json, new TypeReference<>() {});
                for (Map<String, Object> map : list) {
                    String id = (String) map.get("id");
                    String name = (String) map.get("name");
                    String typeStr = (String) map.getOrDefault("type", "IP_CAMERA_MJPEG");
                    CameraType type = CameraType.valueOf(typeStr);
                    String uri = (String) map.get("sourceUri");
                    String ip = (String) map.get("ipAddress");
                    int port = map.get("port") instanceof Number ? ((Number) map.get("port")).intValue() : 8080;
                    String username = (String) map.get("username");
                    String password = (String) map.get("password");

                    CameraDevice dev = new CameraDevice(
                            id,
                            name,
                            type,
                            uri,
                            ip,
                            port,
                            username,
                            password,
                            new CameraCapabilities(),
                            true
                    );
                    cameraRegistry.put(id, dev);
                    logger.info("[CameraService] Restored saved remote camera: {} [{}]", name, id);
                }
            }
        } catch (Exception e) {
            logger.warn("[CameraService] Error restoring saved remote cameras: {}", e.getMessage());
        }
    }

    /**
     * Persists all remote cameras ({@link CameraDevice#isRemote()}) from {@link #cameraRegistry}
     * to {@link LayoutService} as JSON.
     */
    private void saveRemoteCameras() {
        if (pluginContext == null) return;
        try {
            List<Map<String, Object>> list = new ArrayList<>();
            for (CameraDevice dev : cameraRegistry.values()) {
                // Only user-configured remote cameras are persisted; local/ONVIF/Bambu devices are re-discovered
                if (dev.isRemote()) {
                    Map<String, Object> map = new LinkedHashMap<>();
                    map.put("id", dev.getId());
                    map.put("name", dev.getName());
                    map.put("type", dev.getType().name());
                    map.put("sourceUri", dev.getSourceUri());
                    map.put("ipAddress", dev.getIpAddress());
                    map.put("port", dev.getPort());
                    map.put("username", dev.getUsername());
                    map.put("password", dev.getPassword());
                    list.add(map);
                }
            }
            String json = objectMapper.writeValueAsString(list);
            pluginContext.setProperty("camera." + SETTING_SAVED_CAMERAS, json);
        } catch (Exception e) {
            logger.warn("[CameraService] Error persisting saved remote cameras: {}", e.getMessage());
        }
    }

    // --- Test Stream Processing Engine ---

    /**
     * Generates a minimal blank test frame used strictly in automated unit test environments.
     * Radar animations, sweeping reticles, and synthetic placeholder feeds are eliminated in production.
     *
     * @param device the target camera device
     * @param time capture epoch timestamp
     * @param frameIndex sequence frame number
     * @param width image width
     * @param height image height
     * @return test frame image
     */
    private static BufferedImage createBlankTestFrame(CameraDevice device, long time, long frameIndex, int width, int height) {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(15, 23, 42));
        g.fillRect(0, 0, width, height);

        g.setColor(new Color(100, 116, 139));
        g.setFont(new Font("Monospaced", Font.PLAIN, 12));
        String timeStr = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS").format(new Date(time));
        g.drawString("TEST STREAM | " + device.getName() + " | TIME: " + timeStr + " | FRAME #" + frameIndex, 24, 36);

        g.dispose();
        return img;
    }

    /**
     * Resolves the deepest underlying root cause in a throwable exception chain.
     *
     * @param throwable the caught exception, may be null
     * @return the root cause throwable, or null if input was null
     */
    private static Throwable getRootCause(Throwable throwable) {
        if (throwable == null) {
            return null;
        }
        Throwable root = throwable;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        return root;
    }

    /**
     * Extracts the zero-based device index for local hardware capture devices.
     *
     * @param device the camera device model
     * @return the integer device index for native grabbers (e.g. 0 for default)
     */
    public static int parseCameraDeviceIndex(CameraDevice device) {
        if (device == null || device.getSourceUri() == null) {
            return 0;
        }
        String uri = device.getSourceUri().trim();
        if (uri.startsWith("local://")) {
            String rest = uri.substring("local://".length());
            int slash = rest.indexOf('/');
            String idxStr = slash != -1 ? rest.substring(0, slash) : rest;
            try {
                return Integer.parseInt(idxStr);
            } catch (NumberFormatException _) {}
        }
        if (uri.startsWith("webcam://")) {
            String rest = uri.substring("webcam://".length());
            try {
                return Integer.parseInt(rest);
            } catch (NumberFormatException _) {}
        }
        return 0;
    }

    /**
     * Formats an actionable, user-friendly diagnostic error message for physical webcam hardware failures.
     *
     * @param t the underlying failure exception or null
     * @param cameraName the display name of the camera device
     * @return user-facing error message with operating system and permission troubleshooting guidance
     */
    private static String formatWebcamErrorMessage(Throwable t, String cameraName) {
        if (t == null) {
            return "No physical webcam hardware detected or accessible on system for '" + cameraName + "'";
        }
        Throwable root = getRootCause(t);
        String msg = (root != null && root.getMessage() != null && !root.getMessage().isBlank())
                ? root.getMessage()
                : (root != null ? root.getClass().getSimpleName() : t.getClass().getSimpleName());

        // Normalize Windows/OpenCV access-denied and busy errors into actionable guidance
        if (msg.contains("Cannot open") || msg.contains("Access is denied") || msg.contains("AccessDenied")
                || msg.contains("device or resource busy")) {
            return "Camera hardware access blocked. Check Windows Settings -> Privacy & Security -> Camera (enable 'Let desktop apps access your camera') and ensure no other application (Zoom, Teams) is using the camera.";
        }
        if (msg.contains("UnsatisfiedLinkError") || msg.contains("no jniopencv") || msg.contains("no javacpp")) {
            return "Native OpenCV grabber binaries could not be loaded: " + msg;
        }
        return "Camera hardware error (" + msg + "). Check camera permissions and ensure device is not in use.";
    }

    /**
     * Virtual-thread stream worker managing protocol-specific acquisition loops (Bambu TLS,
     * OpenCV physical webcams, HTTP snapshot polling, HTTP MJPEG, or test frames), FPS metering,
     * latest-frame buffering, and optional MJPEG video file recording.
     * <p>
     * Lifecycle &amp; Threading: {@link #start()} launches a virtual thread executing {@link #runStreamLoop()},
     * while {@link #stop()} signals termination, stops recording, and releases native/TLS handles.
     * Recording file stream mutations are guarded by the worker monitor lock.
     * </p>
     */
    private class StreamWorker {
        /** Target camera device metadata and mutable runtime state. */
        private final CameraDevice device;

        /** Callback invoked for every captured JPEG frame to update metrics and notify listeners. */
        private final java.util.function.BiConsumer<CameraDevice, CameraFrame> frameDispatcher;

        /** Lifecycle flag controlling stream acquisition loop execution. */
        private final AtomicBoolean running = new AtomicBoolean(false);

        /** Virtual thread executing the active stream acquisition loop. */
        private Thread workerThread;

        /** Most recent decoded/captured frame retained for snapshot capture. */
        private volatile CameraFrame latestFrame;

        /** Active file output stream when MJPEG video recording is enabled. */
        private volatile FileOutputStream videoOutputStream;

        /** Flag indicating whether incoming frames should be appended to {@link #videoOutputStream}. */
        private final AtomicBoolean recordingActive = new AtomicBoolean(false);

        /** Monotonic frame sequence counter for the active stream session. */
        private final AtomicLong frameSeq = new AtomicLong(0);

        /** Frame counter within the current 1-second FPS measurement window. */
        private final AtomicLong fpsFrameCount = new AtomicLong(0);

        /** Epoch millisecond timestamp marking the start of the current FPS window. */
        private final AtomicLong fpsStartTime = new AtomicLong(System.currentTimeMillis());

        /** Currently open OpenCV frame grabber for non-Windows physical webcams, or {@code null}. */
        private volatile OpenCVFrameGrabber activeGrabber = null;

        /** Currently open OpenCV DirectShow/VideoCapture handle for Windows webcams, or {@code null}. */
        private volatile VideoCapture activeCapture = null;

        /** Currently open Bambu TLS camera session, or {@code null}. */

        /**
         * Creates a new stream worker for the given camera device.
         *
         * @param device          the camera device to stream from
         * @param frameDispatcher consumer receiving each acquired {@link CameraFrame}
         */
        public StreamWorker(CameraDevice device, java.util.function.BiConsumer<CameraDevice, CameraFrame> frameDispatcher) {
            this.device = device;
            this.frameDispatcher = frameDispatcher;
        }

        /**
         * Marks the worker as running and starts the background virtual thread stream loop.
         */
        public void start() {
            running.set(true);
            workerThread = Thread.ofVirtual().name("cam-stream-" + device.getId()).start(this::runStreamLoop);
        }

        /**
         * Signals the stream loop to stop, halts any active video recording, and releases
         * underlying Bambu TLS or OpenCV grabber resources.
         */
        public void stop() {
            running.set(false);
            if (workerThread != null) {
                workerThread.interrupt();
            }
            stopRecording();

            if (activeGrabber != null) {
                try {
                    logger.info("[CameraService] Releasing OpenCV grabber for {}", device.getName());
                    activeGrabber.stop();
                    activeGrabber.release();
                } catch (Exception e) {
                    logger.debug("[CameraService] Error closing grabber: {}", e.getMessage());
                }
                activeGrabber = null;
            }
            if (activeCapture != null) {
                try {
                    logger.info("[CameraService] Releasing DirectShow VideoCapture for {}", device.getName());
                    activeCapture.release();
                } catch (Exception e) {
                    logger.debug("[CameraService] Error closing VideoCapture: {}", e.getMessage());
                }
                activeCapture = null;
            }
        }

        /**
         * Returns the most recently acquired frame, or {@code null} if none has arrived yet.
         *
         * @return latest buffered {@link CameraFrame}, or {@code null}
         */
        public CameraFrame getLatestFrame() {
            return latestFrame;
        }

        /**
         * Opens a destination video file and enables MJPEG frame recording.
         *
         * @param videoFile destination file path to write raw MJPEG frames to
         * @throws IOException if opening the output stream fails
         */
        public synchronized void startRecording(Path videoFile) throws IOException {
            stopRecording();
            this.videoOutputStream = new FileOutputStream(videoFile.toFile());
            this.recordingActive.set(true);
        }

        /**
         * Disables frame recording and flushes/closes the active video output stream if open.
         */
        public synchronized void stopRecording() {
            recordingActive.set(false);
            if (videoOutputStream != null) {
                try {
                    videoOutputStream.flush();
                    videoOutputStream.close();
                } catch (IOException e) {
                    logger.debug("Error closing video output: {}", e.getMessage());
                }
                videoOutputStream = null;
            }
        }

        /**
         * Dispatches execution to the appropriate protocol-specific acquisition loop based on
         * system test flags, camera type, and source URI scheme.
         */
        private void runStreamLoop() {
            int width = 1280;
            int height = 720;
            device.setCurrentResolution(width + "x" + height);

            boolean isPhysicalWebcam = (device.getType() == CameraType.LOCAL_USB || device.getType() == CameraType.LOCAL_INTEGRATED)
                    || (device.getSourceUri() != null && (device.getSourceUri().startsWith("webcam://")
                                                       || device.getSourceUri().startsWith("local://")
                                                       || device.getSourceUri().startsWith("avfoundation://")
                                                       || device.getSourceUri().startsWith("/dev/video")));

            boolean isHttpSnapshot = device.getType() == CameraType.IP_CAMERA_SNAPSHOT_HTTP
                    || (device.getSourceUri() != null && (device.getSourceUri().endsWith(".jpg") || device.getSourceUri().endsWith(".jpeg") || device.getSourceUri().contains("shot.jpg") || device.getSourceUri().contains("snapshot")));

            boolean isHttpMjpeg = device.getType() == CameraType.IP_CAMERA_MJPEG
                    && device.getSourceUri() != null && device.getSourceUri().startsWith("http");

            boolean isBambuTls = device.getType() == CameraType.BAMBU_3D_PRINTER
                    || (device.getSourceUri() != null && device.getSourceUri().startsWith("tls://"));

            // Route to synthetic fallback first when enabled for deterministic tests, otherwise match protocol
            if (Boolean.getBoolean("nadia.camera.synthetic-fallback")) {
                runSyntheticOrLocalLoop(width, height);
            } else if (isBambuTls) {
                runBambuTlsCameraLoop(width, height);
            } else if (isPhysicalWebcam) {
                runPhysicalWebcamLoop(width, height);
            } else if (isHttpSnapshot) {
                runHttpSnapshotLoop(width, height);
            } else if (isHttpMjpeg) {
                runHttpMjpegLoop(width, height);
            } else {
                logger.warn("[CameraService] Unsupported or inactive camera stream protocol for {}", device.getName());
                device.setStatus(CameraStatus.ERROR);
                device.setLastErrorMessage("Unsupported stream protocol or inactive camera feed");
                publishEvent(CameraEvent.ActionType.STATUS_CHANGED, device, null, "Camera stream unsupported.");
            }
        }

        /**
         * Streams JPEG frames over TLS from a Bambu Lab 3D printer chamber camera on port 6000.
         *
         * @param defaultW fallback frame width in pixels before the first JPEG header is parsed
         * @param defaultH fallback frame height in pixels before the first JPEG header is parsed
         */
        private void runBambuTlsCameraLoop(int defaultW, int defaultH) { device.setStatus(CameraStatus.ERROR); device.setLastErrorMessage("Use the bambu-printer plugin for Bambu chamber cameras."); }

        /**
         * Captures frames from a local USB or integrated webcam.
         * <p>
         * On Windows, uses OpenCV's DirectShow backend ({@code CAP_DSHOW}) with MJPG negotiation
         * so device indices match {@link #discoverWindowsCameras()}'s alphabetical DirectShow order
         * and USB 2.0 webcams such as the Logitech HD Pro Webcam C920 stream reliably without MSMF
         * stalls. Falls back to driver defaults or {@code CAP_ANY} if needed.
         * </p>
         *
         * @param defaultW preferred capture width in pixels (falls back to driver default if rejected)
         * @param defaultH preferred capture height in pixels (falls back to driver default if rejected)
         */
        private void runPhysicalWebcamLoop(int defaultW, int defaultH) {
            boolean isWindows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
            if (isWindows) {
                runWindowsDirectShowWebcamLoop(defaultW, defaultH);
                return;
            }
            OpenCVFrameGrabber grabber = null;
            Java2DFrameConverter converter = null;
            try {
                int deviceIndex = parseCameraDeviceIndex(device);
                logger.info("[CameraService] Initializing OpenCVFrameGrabber(deviceIndex={}) for '{}'...", deviceIndex, device.getName());

                grabber = new OpenCVFrameGrabber(deviceIndex);
                int targetW = (defaultW > 0) ? defaultW : 1280;
                int targetH = (defaultH > 0) ? defaultH : 720;
                grabber.setImageWidth(targetW);
                grabber.setImageHeight(targetH);

                // Some webcams fail when requesting 720p explicitly; retry with driver default dimensions
                try {
                    grabber.start();
                } catch (Exception startEx) {
                    logger.warn("[CameraService] Initial grabber start at {}x{} failed: {}. Retrying default grabber resolution...",
                            targetW, targetH, startEx.getMessage());
                    grabber.setImageWidth(0);
                    grabber.setImageHeight(0);
                    grabber.start();
                }

                this.activeGrabber = grabber;
                converter = new Java2DFrameConverter();

                int actualW = grabber.getImageWidth();
                int actualH = grabber.getImageHeight();
                if (actualW > 0 && actualH > 0) {
                    device.setCurrentResolution(actualW + "x" + actualH);
                }

                device.setStatus(CameraStatus.STREAMING);
                publishEvent(CameraEvent.ActionType.STATUS_CHANGED, device, null, "Streaming live video from " + device.getName());
                logger.info("[CameraService] Physical webcam opened via OpenCV. Real frame capture loop active for {} ({}x{})",
                        device.getName(), actualW, actualH);

                int consecutiveNullFrames = 0;
                while (running.get()) {
                    long start = System.currentTimeMillis();
                    Frame frame = null;
                    try {
                        frame = grabber.grab();
                    } catch (Exception e) {
                        logger.debug("[CameraService] Error grabbing frame from {}: {}", device.getName(), e.getMessage());
                    }

                    if (frame != null && frame.imageWidth > 0 && frame.imageHeight > 0) {
                        consecutiveNullFrames = 0;
                        BufferedImage img = converter.convert(frame);
                        if (img != null) {
                            ByteArrayOutputStream baos = new ByteArrayOutputStream();
                            boolean written = ImageIO.write(img, "jpg", baos);
                            byte[] jpegBytes = baos.toByteArray();
                            if (written && jpegBytes.length > 0) {
                                processJpegFrame(jpegBytes, img.getWidth(), img.getHeight());
                            }
                        }
                    } else {
                        consecutiveNullFrames++;
                        if (consecutiveNullFrames > 150) { // ~5 seconds of continuous null frames
                            logger.warn("[CameraService] Physical webcam stopped delivering frames: {}", device.getName());
                            device.setStatus(CameraStatus.ERROR);
                            device.setLastErrorMessage("Camera stopped delivering video frames (check if another app is using it).");
                            publishEvent(CameraEvent.ActionType.STATUS_CHANGED, device, null, device.getLastErrorMessage());
                            break;
                        }
                    }

                    // Pace capture loop to ~30 FPS while yielding at least 5ms between grabs
                    long elapsed = System.currentTimeMillis() - start;
                    long sleepTime = Math.max(5, 33 - elapsed);
                    Thread.sleep(sleepTime);
                }
            } catch (Throwable e) {
                logger.error("[CameraService] Physical webcam stream error for '{}': {}", device.getName(), e.getMessage(), e);
                device.setStatus(CameraStatus.ERROR);
                String userMsg = formatWebcamErrorMessage(e, device.getName());
                device.setLastErrorMessage(userMsg);
                publishEvent(CameraEvent.ActionType.STATUS_CHANGED, device, null, userMsg);
            } finally {
                if (converter != null) {
                    try {
                        converter.close();
                    } catch (Exception _) {}
                }
                if (grabber != null) {
                    try {
                        grabber.stop();
                        grabber.release();
                    } catch (Exception _) {}
                }
                this.activeGrabber = null;
            }
        }

        /**
         * Captures frames on Windows using OpenCV {@link VideoCapture} with the DirectShow backend
         * ({@code CAP_DSHOW}) and MJPG FOURCC negotiation, falling back cleanly to driver defaults
         * and {@code CAP_ANY} if the first backend yields no frames.
         *
         * @param defaultW preferred capture width in pixels
         * @param defaultH preferred capture height in pixels
         */
        private void runWindowsDirectShowWebcamLoop(int defaultW, int defaultH) {
            VideoCapture capture = null;
            Mat mat = new Mat();
            try (OpenCVFrameConverter.ToMat matConverter = new OpenCVFrameConverter.ToMat();
                 Java2DFrameConverter java2dConverter = new Java2DFrameConverter()) {
                int deviceIndex = parseCameraDeviceIndex(device);
                int targetW = (defaultW > 0) ? defaultW : 1280;
                int targetH = (defaultH > 0) ? defaultH : 720;

                // 1. DirectShow + MJPG (optimal for Logitech C920 and USB UVC webcams, matches alphabetical index)
                capture = openAndWarmupCapture(deviceIndex, opencv_videoio.CAP_DSHOW, true, targetW, targetH, mat);
                // 2. DirectShow with driver default format & resolution
                if (capture == null && running.get()) {
                    logger.info("[CameraService] Retrying '{}' [index {}] with DirectShow default format...", device.getName(), deviceIndex);
                    capture = openAndWarmupCapture(deviceIndex, opencv_videoio.CAP_DSHOW, false, 0, 0, mat);
                }
                // 3. OpenCV default backend (MSMF / CAP_ANY) fallback
                if (capture == null && running.get()) {
                    logger.info("[CameraService] Retrying '{}' [index {}] with CAP_ANY fallback...", device.getName(), deviceIndex);
                    capture = openAndWarmupCapture(deviceIndex, opencv_videoio.CAP_ANY, false, 0, 0, mat);
                }

                if (capture == null || !capture.isOpened()) {
                    throw new IOException("Cannot open camera '" + device.getName() + "' (index " + deviceIndex + ") or no video frames received.");
                }

                this.activeCapture = capture;
                int actualW = (int) capture.get(opencv_videoio.CAP_PROP_FRAME_WIDTH);
                int actualH = (int) capture.get(opencv_videoio.CAP_PROP_FRAME_HEIGHT);
                if (actualW > 0 && actualH > 0) {
                    device.setCurrentResolution(actualW + "x" + actualH);
                }

                device.setStatus(CameraStatus.STREAMING);
                publishEvent(CameraEvent.ActionType.STATUS_CHANGED, device, null, "Streaming live video from " + device.getName());
                logger.info("[CameraService] Windows camera opened for '{}' [index {}] ({}x{})",
                        device.getName(), deviceIndex, actualW, actualH);

                // Emit the already-grabbed warm-up frame immediately so UI shows video without delay
                if (!mat.empty()) {
                    emitMatFrame(mat, matConverter, java2dConverter);
                }

                int consecutiveNullFrames = 0;
                while (running.get()) {
                    long start = System.currentTimeMillis();
                    boolean ok = false;
                    try {
                        ok = capture.read(mat);
                    } catch (Exception e) {
                        logger.debug("[CameraService] Error reading Mat from {}: {}", device.getName(), e.getMessage());
                    }

                    if (ok && !mat.empty() && mat.cols() > 0 && mat.rows() > 0) {
                        consecutiveNullFrames = 0;
                        emitMatFrame(mat, matConverter, java2dConverter);
                    } else {
                        consecutiveNullFrames++;
                        if (consecutiveNullFrames > 150) {
                            logger.warn("[CameraService] Windows webcam stopped delivering frames: {}", device.getName());
                            device.setStatus(CameraStatus.ERROR);
                            device.setLastErrorMessage("Camera stopped delivering video frames (check if another app is using it).");
                            publishEvent(CameraEvent.ActionType.STATUS_CHANGED, device, null, device.getLastErrorMessage());
                            break;
                        }
                    }

                    long elapsed = System.currentTimeMillis() - start;
                    long sleepTime = Math.max(5, 33 - elapsed);
                    Thread.sleep(sleepTime);
                }
            } catch (Throwable e) {
                logger.error("[CameraService] Windows webcam stream error for '{}': {}", device.getName(), e.getMessage(), e);
                device.setStatus(CameraStatus.ERROR);
                String userMsg = formatWebcamErrorMessage(e, device.getName());
                device.setLastErrorMessage(userMsg);
                publishEvent(CameraEvent.ActionType.STATUS_CHANGED, device, null, userMsg);
            } finally {
                try {
                    mat.close();
                } catch (Exception _) {}
                if (capture != null) {
                    try {
                        capture.release();
                    } catch (Exception _) {}
                }
                this.activeCapture = null;
            }
        }

        /**
         * Opens a {@link VideoCapture} with the requested backend and verifies at least one non-empty
         * frame can be read within a short warm-up window.
         *
         * @param deviceIndex   zero-based camera index
         * @param apiPreference OpenCV backend constant (e.g. {@code CAP_DSHOW} or {@code CAP_ANY})
         * @param useMjpg       whether to negotiate MJPG FOURCC (helps USB 2.0 webcams like Logitech C920)
         * @param targetW       desired width, or 0 for driver default
         * @param targetH       desired height, or 0 for driver default
         * @param warmMat       reusable {@link Mat} populated with the first valid frame
         * @return opened {@link VideoCapture} delivering frames, or {@code null} on failure
         */
        private VideoCapture openAndWarmupCapture(
                int deviceIndex, int apiPreference, boolean useMjpg, int targetW, int targetH, Mat warmMat) {
            VideoCapture cap = new VideoCapture();
            try {
                if (!cap.open(deviceIndex, apiPreference)) {
                    cap.release();
                    return null;
                }
                if (useMjpg) {
                    cap.set(opencv_videoio.CAP_PROP_FOURCC, VideoWriter.fourcc((byte) 'M', (byte) 'J', (byte) 'P', (byte) 'G'));
                }
                if (targetW > 0 && targetH > 0) {
                    cap.set(opencv_videoio.CAP_PROP_FRAME_WIDTH, targetW);
                    cap.set(opencv_videoio.CAP_PROP_FRAME_HEIGHT, targetH);
                }
                cap.set(opencv_videoio.CAP_PROP_FPS, 30);

                // Warm up up to ~2.5s for USB webcams (C920 autofocus/exposure init can take ~1s)
                for (int attempt = 0; attempt < 25 && running.get(); attempt++) {
                    if (cap.read(warmMat) && !warmMat.empty() && warmMat.cols() > 0 && warmMat.rows() > 0) {
                        return cap;
                    }
                    Thread.sleep(100);
                }
                cap.release();
                return null;
            } catch (Exception e) {
                logger.debug("[CameraService] Capture attempt (idx={}, api={}, mjpg={}) failed: {}",
                        deviceIndex, apiPreference, useMjpg, e.getMessage());
                try {
                    cap.release();
                } catch (Exception _) {}
                return null;
            }
        }

        /**
         * Converts an OpenCV {@link Mat} to JPEG bytes and dispatches it to camera frame listeners.
         *
         * @param mat             non-empty OpenCV frame matrix
         * @param matConverter    converter from {@link Mat} to JavaCV {@link Frame}
         * @param java2dConverter converter from {@link Frame} to {@link BufferedImage}
         * @throws IOException if JPEG encoding fails
         */
        private void emitMatFrame(
                Mat mat, OpenCVFrameConverter.ToMat matConverter, Java2DFrameConverter java2dConverter) throws IOException {
            Frame frame = matConverter.convert(mat);
            if (frame == null) return;
            BufferedImage img = java2dConverter.convert(frame);
            if (img == null) return;
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            boolean written = ImageIO.write(img, "jpg", baos);
            byte[] jpegBytes = baos.toByteArray();
            if (written && jpegBytes.length > 0) {
                processJpegFrame(jpegBytes, img.getWidth(), img.getHeight());
            }
        }

        /**
         * Polls an HTTP/HTTPS snapshot endpoint at ~10 FPS with optional HTTP Basic authentication.
         *
         * @param defaultW nominal frame width in pixels
         * @param defaultH nominal frame height in pixels
         */
        private void runHttpSnapshotLoop(int defaultW, int defaultH) {
            long intervalMs = 100; // ~10 FPS polling for snapshots
            while (running.get()) {
                long start = System.currentTimeMillis();
                try {
                    URL url = URI.create(device.getSourceUri()).toURL();
                    HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                    conn.setConnectTimeout(2500);
                    conn.setReadTimeout(2500);
                    if (device.getUsername() != null && !device.getUsername().isEmpty()) {
                        String auth = device.getUsername() + ":" + (device.getPassword() != null ? device.getPassword() : "");
                        String encoded = Base64.getEncoder().encodeToString(auth.getBytes(StandardCharsets.UTF_8));
                        conn.setRequestProperty("Authorization", "Basic " + encoded);
                    }
                    conn.connect();

                    if (conn.getResponseCode() == 200) {
                        byte[] jpegBytes;
                        try (InputStream in = conn.getInputStream()) {
                            jpegBytes = in.readAllBytes();
                        }
                        if (jpegBytes != null && jpegBytes.length > 100) {
                            processJpegFrame(jpegBytes, defaultW, defaultH);
                        }
                    }

                    long elapsed = System.currentTimeMillis() - start;
                    long sleepTime = Math.max(10, intervalMs - elapsed);
                    Thread.sleep(sleepTime);
                } catch (InterruptedException e) {
                    break;
                } catch (Exception e) {
                    // Back off for 1 second before retrying transient HTTP polling failures
                    logger.debug("[CameraService] Snapshot polling error for {}: {}", device.getName(), e.getMessage());
                    try {
                        Thread.sleep(1000);
                    } catch (InterruptedException ie) {
                        break;
                    }
                }
            }
        }

        /**
         * Reads a continuous HTTP Motion JPEG stream by scanning for JPEG Start-of-Image
         * ({@code 0xFF 0xD8}) and End-of-Image ({@code 0xFF 0xD9}) markers.
         *
         * @param defaultW nominal frame width in pixels
         * @param defaultH nominal frame height in pixels
         */
        private void runHttpMjpegLoop(int defaultW, int defaultH) {
            try {
                URL url = URI.create(device.getSourceUri()).toURL();
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(4000);
                conn.setReadTimeout(5000);
                if (device.getUsername() != null && !device.getUsername().isEmpty()) {
                    String auth = device.getUsername() + ":" + (device.getPassword() != null ? device.getPassword() : "");
                    String encoded = Base64.getEncoder().encodeToString(auth.getBytes(StandardCharsets.UTF_8));
                    conn.setRequestProperty("Authorization", "Basic " + encoded);
                }
                conn.connect();

                try (InputStream in = new BufferedInputStream(conn.getInputStream())) {
                    ByteArrayOutputStream frameBuffer = new ByteArrayOutputStream();
                    int prev = -1;
                    int cur;

                    // Frame boundaries are detected directly by JPEG SOI/EOI markers, ignoring multipart headers
                    while (running.get() && (cur = in.read()) != -1) {
                        if (prev == 0xFF && cur == 0xD8) { // JPEG SOI
                            frameBuffer.reset();
                            frameBuffer.write(0xFF);
                            frameBuffer.write(0xD8);
                        } else if (frameBuffer.size() > 0) {
                            frameBuffer.write(cur);
                            if (prev == 0xFF && cur == 0xD9) { // JPEG EOI
                                byte[] jpegData = frameBuffer.toByteArray();
                                processJpegFrame(jpegData, defaultW, defaultH);
                                frameBuffer.reset();
                            }
                        }
                        prev = cur;
                    }
                }
            } catch (Exception e) {
                logger.warn("[CameraService] HTTP MJPEG stream disconnected for {}: {}.",
                        device.getName(), e.getMessage());
                device.setStatus(CameraStatus.ERROR);
                device.setLastErrorMessage("HTTP MJPEG stream disconnected: " + e.getMessage());
                publishEvent(CameraEvent.ActionType.STATUS_CHANGED, device, null, "MJPEG stream disconnected: " + e.getMessage());
            }
        }

        /**
         * Emits blank synthetic test frames at ~30 FPS when {@code nadia.camera.synthetic-fallback}
         * is enabled; otherwise marks the stream as errored.
         *
         * @param width  test frame width in pixels
         * @param height test frame height in pixels
         */
        private void runSyntheticOrLocalLoop(int width, int height) {
            if (!Boolean.getBoolean("nadia.camera.synthetic-fallback")) {
                logger.warn("[CameraService] Synthetic test frames disabled. No real video feed available for: {}", device.getName());
                device.setStatus(CameraStatus.ERROR);
                device.setLastErrorMessage("No real video feed available from camera sensor");
                return;
            }

            long intervalMs = 33; // ~30 FPS

            while (running.get()) {
                long start = System.currentTimeMillis();
                try {
                    long seq = frameSeq.incrementAndGet();
                    BufferedImage img = createBlankTestFrame(device, start, seq, width, height);

                    ByteArrayOutputStream baos = new ByteArrayOutputStream();
                    boolean written = ImageIO.write(img, "jpg", baos);
                    if (!written) {
                        ImageIO.write(img, "png", baos);
                    }
                    byte[] jpegBytes = baos.toByteArray();

                    if (jpegBytes.length > 0) {
                        processJpegFrame(jpegBytes, width, height);
                    }

                    long elapsed = System.currentTimeMillis() - start;
                    long sleepTime = Math.max(1, intervalMs - elapsed);
                    Thread.sleep(sleepTime);
                } catch (InterruptedException e) {
                    break;
                } catch (Exception e) {
                    logger.debug("[CameraService] Test frame generation error: {}", e.getMessage());
                }
            }
        }

        /**
         * Wraps an encoded JPEG payload in a {@link CameraFrame}, updates sliding-window FPS metrics,
         * appends to the active recording stream if recording, and dispatches the frame to listeners.
         *
         * @param jpegBytes encoded JPEG image bytes
         * @param w         frame width in pixels
         * @param h         frame height in pixels
         */
        private void processJpegFrame(byte[] jpegBytes, int w, int h) {
            long now = System.currentTimeMillis();
            long seq = frameSeq.get();
            CameraFrame frame = new CameraFrame(jpegBytes, w, h, now, seq, "image/jpeg");
            this.latestFrame = frame;

            // Update FPS metrics over 1-second intervals
            long count = fpsFrameCount.incrementAndGet();
            long delta = now - fpsStartTime.get();
            if (delta >= 1000) {
                double fps = (count * 1000.0) / delta;
                device.setCurrentFps(fps);
                fpsFrameCount.set(0);
                fpsStartTime.set(now);
            }

            // Write to video output stream if recording (synchronized against stopRecording closing the stream)
            if (recordingActive.get() && videoOutputStream != null) {
                try {
                    synchronized (this) {
                        if (videoOutputStream != null) {
                            videoOutputStream.write(jpegBytes);
                        }
                    }
                } catch (IOException e) {
                    logger.warn("[CameraService] Error writing video frame: {}", e.getMessage());
                }
            }

            // Dispatch frame to service listeners
            frameDispatcher.accept(device, frame);
        }
    }
}
