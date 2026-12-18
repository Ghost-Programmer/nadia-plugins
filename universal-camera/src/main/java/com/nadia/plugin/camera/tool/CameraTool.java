package com.nadia.plugin.camera.tool;

import com.nadia.app.annotation.NadiaTool;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaToolExtension;

import com.nadia.plugin.camera.CameraEvent;
import com.nadia.plugin.camera.UniversalCameraRuntime;
import com.nadia.plugin.camera.model.*;
import com.nadia.plugin.camera.service.CameraService;
import org.pf4j.Extension;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.*;

/**
 * Cognitive agent tool for discovering, inspecting, controlling, photographing, and recording
 * local USB/integrated webcams, LAN IP cameras, and remote WAN IP cameras.
 * <p>
 * Exposes methods for listing connected cameras, querying hardware capabilities, starting/stopping live streams,
 * taking high-resolution snapshot photos, and recording live video files to disk.
 * </p>
 */
@Extension
public class CameraTool implements NadiaToolExtension {

    /** Logger instance for camera tool operations. */
    private static final Logger logger = LoggerFactory.getLogger(CameraTool.class);

    /** Core camera service managing discovery, connections, snapshots, and recordings. */
    private final CameraService cameraService;
    /** Optional Spring event publisher used to notify the desktop UI to open the camera viewer. */
    private final NadiaPluginContext pluginContext;
    /** Jackson object mapper for serializing camera telemetry and responses to JSON. */
    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * Constructs the camera tool with service dependencies.
     *
     * @param cameraService  the camera service managing stream and capture lifecycles
     * @param eventPublisher application event publisher for UI and event dispatch
     */
    public CameraTool() { this((NadiaPluginContext) null); }
    public CameraTool(NadiaPluginContext context) { this.pluginContext = context; this.cameraService = UniversalCameraRuntime.getOrCreate(context).getCameraService(); }
    public CameraTool(CameraService cameraService) { this.pluginContext = null; this.cameraService = cameraService; }

    /**
     * Lists all discovered and registered cameras, their connection status, streaming parameters, and capabilities.
     *
     * @return JSON string array of camera information objects
     */
    @NadiaTool(name = "listCameras", description = "Lists all discovered local webcams and network IP cameras with their connection states, capabilities, and live telemetry.")
    public String listCameras() {
        logger.info("[CameraTool] listCameras called");
        try {
            List<CameraDevice> cameras = cameraService.getAllCameras();
            List<Map<String, Object>> result = new ArrayList<>();

            for (CameraDevice cam : cameras) {
                Map<String, Object> map = new LinkedHashMap<>();
                map.put("id", cam.getId());
                map.put("name", cam.getName());
                map.put("type", cam.getType().name());
                map.put("status", cam.getStatus().name());
                map.put("sourceUri", cam.getSourceUri());
                map.put("isRemote", cam.isRemote());
                // Round FPS to one decimal place for concise telemetry output
                map.put("currentFps", Math.round(cam.getCurrentFps() * 10.0) / 10.0);
                map.put("resolution", cam.getCurrentResolution());
                map.put("totalFrames", cam.getTotalFramesReceived());
                map.put("isRecording", cam.isRecording());
                // Include active file path and elapsed duration only while recording is in progress
                if (cam.isRecording()) {
                    map.put("recordingFile", cam.getActiveRecordingPath());
                    map.put("recordingElapsedSeconds", (System.currentTimeMillis() - cam.getRecordingStartTime()) / 1000.0);
                }
                map.put("capabilities", cam.getCapabilities());
                result.add(map);
            }

            return objectMapper.writeValueAsString(Map.of(
                    "success", true,
                    "count", result.size(),
                    "cameras", result
            ));
        } catch (Exception e) {
            logger.error("[CameraTool] Error listing cameras", e);
            return "{\"error\": \"Failed to list cameras: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Triggers active scanning for local system cameras and ONVIF/IP cameras on the network.
     *
     * @return JSON string with discovery results
     */
    @NadiaTool(name = "discoverCameras", description = "Scans the system for attached local USB/integrated cameras and probes the local network for ONVIF IP cameras.")
    public String discoverCameras() {
        logger.info("[CameraTool] discoverCameras called");
        try {
            // Block on asynchronous local and ONVIF discovery so the tool returns complete results
            List<CameraDevice> discovered = cameraService.discoverCamerasAsync().join();
            // Surface Zero-Trust warning if network probing was suppressed on an unapproved network
            String note = !cameraService.isNetworkApprovedFor(null)
                    ? " (Note: Network ONVIF discovery was skipped because the current network is unapproved under Zero-Trust policy.)"
                    : "";
            return objectMapper.writeValueAsString(Map.of(
                    "success", true,
                    "discoveredCount", discovered.size(),
                    "message", "Discovery completed successfully." + note,
                    "cameras", discovered.stream().filter(Objects::nonNull).map(c -> c.getName()).toList()
            ));
        } catch (Exception e) {
            logger.error("[CameraTool] Error during camera discovery", e);
            return "{\"error\": \"Discovery failed: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Registers a remote or local IP camera by host/IP, port, and streaming protocol.
     *
     * @param name     friendly display name (e.g. "Office Security Camera")
     * @param hostOrIp IP address or hostname (e.g. "192.168.1.50" or "camera.example.com")
     * @param port     port number (e.g. 554 for RTSP, 8080 for MJPEG/HTTP)
     * @param protocol streaming protocol: "IP_CAMERA_MJPEG", "IP_CAMERA_RTSP", "IP_CAMERA_SNAPSHOT_HTTP", or "ONVIF"
     * @param path     optional stream path (e.g. "/video.mjpg", "/live", "/shot.jpg")
     * @param username optional authentication username
     * @param password optional authentication password
     * @return JSON confirmation with newly assigned camera ID
     */
    @NadiaTool(name = "addRemoteIpCamera", description = "Adds and registers a new remote or local IP camera by IP address or hostname, port, protocol (MJPEG/RTSP/HTTP), and credentials.")
    public String addRemoteIpCamera(String name,
                                   String hostOrIp,
                                   int port,
                                   String protocol,
                                   String path,
                                   String username,
                                   String password) {
        logger.info("[CameraTool] addRemoteIpCamera called: name={}, host={}, port={}, protocol={}", name, hostOrIp, port, protocol);
        try {
            // Default to MJPEG and accept either exact enum names or informal protocol substrings
            CameraType type = CameraType.IP_CAMERA_MJPEG;
            if (protocol != null) {
                try {
                    type = CameraType.valueOf(protocol.trim().toUpperCase());
                } catch (IllegalArgumentException e) {
                    if (protocol.toLowerCase().contains("rtsp")) {
                        type = CameraType.IP_CAMERA_RTSP;
                    } else if (protocol.toLowerCase().contains("snap") || protocol.toLowerCase().contains("http")) {
                        type = CameraType.IP_CAMERA_SNAPSHOT_HTTP;
                    } else if (protocol.toLowerCase().contains("onvif")) {
                        type = CameraType.ONVIF;
                    }
                }
            }

            CameraDevice device = cameraService.registerRemoteCamera(name, hostOrIp, port, type, path, username, password);
            return objectMapper.writeValueAsString(Map.of(
                    "success", true,
                    "message", "Successfully added remote IP camera: " + device.getName(),
                    "cameraId", device.getId(),
                    "uri", device.getSourceUri(),
                    "type", device.getType().name()
            ));
        } catch (Exception e) {
            logger.error("[CameraTool] Error adding remote IP camera", e);
            return "{\"error\": \"Failed to add remote IP camera: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Removes a registered camera by its ID.
     *
     * @param cameraId unique camera identifier
     * @return JSON confirmation
     */
    @NadiaTool(name = "removeCamera", description = "Removes a camera from the system registry.")
    public String removeCamera(String cameraId) {
        logger.info("[CameraTool] removeCamera called: cameraId={}", cameraId);
        try {
            boolean removed = cameraService.removeCamera(cameraId);
            if (removed) {
                return "{\"success\": true, \"message\": \"Camera " + cameraId + " was removed successfully.\"}";
            } else {
                return "{\"error\": \"Camera not found with ID: " + cameraId + "\"}";
            }
        } catch (Exception e) {
            logger.error("[CameraTool] Error removing camera", e);
            return "{\"error\": \"Failed to remove camera: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Connects to a camera stream while the application is running.
     *
     * @param cameraId unique camera identifier
     * @return JSON confirmation
     */
    @NadiaTool(name = "connectCamera", description = "Connects to a camera's video stream while running, starting live frame acquisition.")
    public String connectCamera(String cameraId) {
        logger.info("[CameraTool] connectCamera called: cameraId={}", cameraId);
        try {
            boolean connected = cameraService.connectCamera(cameraId).join();
            if (connected) {
                return "{\"success\": true, \"message\": \"Successfully connected to camera " + cameraId + ".\"}";
            } else {
                // Surface device-level diagnostic error message if connection failed
                CameraDevice dev = cameraService.getCamera(cameraId).orElse(null);
                String err = (dev != null && dev.getLastErrorMessage() != null)
                        ? dev.getLastErrorMessage()
                        : "Failed to connect to camera " + cameraId;
                return "{\"error\": \"" + err + "\"}";
            }
        } catch (Exception e) {
            logger.error("[CameraTool] Error connecting to camera", e);
            return "{\"error\": \"Connection error: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Disconnects from a camera stream while running.
     *
     * @param cameraId unique camera identifier
     * @return JSON confirmation
     */
    @NadiaTool(name = "disconnectCamera", description = "Disconnects from a camera stream, halting live video transmission and closing connections.")
    public String disconnectCamera(String cameraId) {
        logger.info("[CameraTool] disconnectCamera called: cameraId={}", cameraId);
        try {
            cameraService.disconnectCamera(cameraId);
            return "{\"success\": true, \"message\": \"Successfully disconnected camera " + cameraId + ".\"}";
        } catch (Exception e) {
            logger.error("[CameraTool] Error disconnecting camera", e);
            return "{\"error\": \"Failed to disconnect camera: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Captures a high-resolution photo snapshot from a camera and saves it to disk.
     *
     * @param cameraId unique camera identifier
     * @param savePath optional custom file path to save the photo (defaults to {@code ~/.nadia/captures/photos/})
     * @return JSON object with the saved photo file path
     */
    @NadiaTool(name = "takePhoto", description = "Takes a high-resolution still photograph snapshot from a camera and saves it to disk.")
    public String takePhoto(String cameraId, String savePath) {
        logger.info("[CameraTool] takePhoto called: cameraId={}, savePath={}", cameraId, savePath);
        try {
            String savedPath = cameraService.capturePhoto(cameraId, savePath);
            return objectMapper.writeValueAsString(Map.of(
                    "success", true,
                    "cameraId", cameraId,
                    "photoFile", savedPath,
                    "message", "Photo captured and saved successfully."
            ));
        } catch (Exception e) {
            logger.error("[CameraTool] Error taking photo", e);
            return "{\"error\": \"Failed to capture photo: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Starts recording the live camera video stream to a file on disk.
     *
     * @param cameraId unique camera identifier
     * @param savePath optional custom file path to save the video recording (defaults to {@code ~/.nadia/captures/videos/})
     * @return JSON confirmation with recording path
     */
    @NadiaTool(name = "startRecording", description = "Starts recording the live video feed from a camera to a video file on disk.")
    public String startRecording(String cameraId, String savePath) {
        logger.info("[CameraTool] startRecording called: cameraId={}, savePath={}", cameraId, savePath);
        try {
            String savedPath = cameraService.startVideoRecording(cameraId, savePath);
            return objectMapper.writeValueAsString(Map.of(
                    "success", true,
                    "cameraId", cameraId,
                    "videoFile", savedPath,
                    "message", "Started video recording."
            ));
        } catch (Exception e) {
            logger.error("[CameraTool] Error starting video recording", e);
            return "{\"error\": \"Failed to start video recording: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Stops video recording for the specified camera and finalizes the video file.
     *
     * @param cameraId unique camera identifier
     * @return JSON summary of the recorded video file and duration
     */
    @NadiaTool(name = "stopRecording", description = "Stops video recording on a camera and finalizes the saved video file.")
    public String stopRecording(String cameraId) {
        logger.info("[CameraTool] stopRecording called: cameraId={}", cameraId);
        try {
            return cameraService.stopVideoRecording(cameraId);
        } catch (Exception e) {
            logger.error("[CameraTool] Error stopping video recording", e);
            return "{\"error\": \"Failed to stop recording: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Retrieves detailed hardware capabilities and specs for a camera.
     *
     * @param cameraId unique camera identifier
     * @return JSON object with camera capabilities
     */
    @NadiaTool(name = "getCameraCapabilities", description = "Returns detailed capabilities of a camera, including supported resolutions, formats, max FPS, and PTZ features.")
    public String getCameraCapabilities(String cameraId) {
        logger.info("[CameraTool] getCameraCapabilities called: cameraId={}", cameraId);
        try {
            Optional<CameraDevice> opt = cameraService.getCamera(cameraId);
            if (opt.isPresent()) {
                CameraDevice cam = opt.get();
                return objectMapper.writeValueAsString(Map.of(
                        "success", true,
                        "cameraId", cam.getId(),
                        "name", cam.getName(),
                        "type", cam.getType().name(),
                        "capabilities", cam.getCapabilities()
                ));
            } else {
                return "{\"error\": \"Camera not found with ID: " + cameraId + "\"}";
            }
        } catch (Exception e) {
            logger.error("[CameraTool] Error fetching capabilities", e);
            return "{\"error\": \"Failed to get camera capabilities: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Opens or brings to focus the Camera Monitor Window in the desktop UI.
     *
     * @param cameraId optional camera ID to select upon opening
     * @return JSON confirmation
     */
    @NadiaTool(name = "openCameraViewer", description = "Opens or brings into focus the Camera Monitor Viewer in the desktop UI.")
    public String openCameraViewer(String cameraId) {
        logger.info("[CameraTool] openCameraViewer called: cameraId={}", cameraId);
        try {
            // Allow null cameraId to open the viewer without pre-selecting a specific feed
            CameraDevice cam = (cameraId != null) ? cameraService.getCamera(cameraId).orElse(null) : null;
            if (pluginContext != null) { pluginContext.openDockable(UniversalCameraRuntime.DOCKABLE_ID); }
            return "{\"success\": true, \"message\": \"Opened Camera Viewer in desktop interface.\"}";
        } catch (Exception e) {
            logger.error("[CameraTool] Error opening camera viewer", e);
            return "{\"error\": \"Failed to open camera viewer: " + e.getMessage() + "\"}";
        }
    }
}
