package com.nadia.plugin.camera.tool;

import com.nadia.app.annotation.NadiaTool;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaToolExtension;

import com.nadia.plugin.camera.UniversalCameraRuntime;
import com.nadia.plugin.camera.model.*;
import com.nadia.plugin.camera.service.EmeetPixyService;
import org.pf4j.Extension;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.*;

/**
 * Cognitive agent tool for controlling and inspecting the EMEET Pixy AI camera.
 * <p>
 * Exposes methods to autonomous LLM agents for querying room occupancy, toggling hardware AI and software tracking,
 * adjusting motorized pan/tilt/zoom gimbal framing, capturing still photos, and recording live video streams.
 * </p>
 */
@Extension
public class EmeetPixyTool implements NadiaToolExtension {

    /** SLF4J logger for EMEET Pixy tool invocations and error reporting. */
    private static final Logger logger = LoggerFactory.getLogger(EmeetPixyTool.class);

    /** Service managing hardware/CV state, PTZ commands, and media capture for the EMEET Pixy camera. */
    private final EmeetPixyService pixyService;

    /** Jackson mapper used to serialize device telemetry and command confirmations to JSON. */
    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * Constructs the EMEET Pixy cognitive tool with service dependency.
     *
     * @param pixyService service managing EMEET Pixy device operations
     */
    public EmeetPixyTool() { this((NadiaPluginContext) null); }
    public EmeetPixyTool(NadiaPluginContext context) { this.pixyService = UniversalCameraRuntime.getOrCreate(context).getEmeetPixyService(); }
    public EmeetPixyTool(EmeetPixyService pixyService) { this.pixyService = pixyService; }

    /**
     * Queries the comprehensive operational status, PTZ position, tracking mode, and detected people for the EMEET Pixy camera.
     *
     * @return JSON string representing device state and telemetry
     */
    @NadiaTool(name = "getPixyStatus", description = "Retrieves the current status, PTZ coordinates, tracking mode, audio profile, and room occupancy of the EMEET Pixy camera.")
    public String getPixyStatus() {
        logger.info("[EmeetPixyTool] getPixyStatus called");
        try {
            EmeetPixyState state = pixyService.getStateSnapshot();
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("success", true);
            result.put("cameraId", state.getCameraId());
            result.put("connected", state.isConnected());
            result.put("hidAvailable", state.isHidAvailable());
            result.put("trackingMode", state.getTrackingMode().name());
            result.put("trackingDescription", state.getTrackingMode().getDescription());
            result.put("audioMode", state.getAudioMode().name());
            result.put("gestureControlEnabled", state.isGestureControlEnabled());
            result.put("autoPrivacyTimeoutSeconds", state.getAutoPrivacyTimeoutSeconds());
            // Round PTZ telemetry (1 decimal place for angles, 2 for zoom) for clean JSON output
            result.put("panDegrees", Math.round(state.getPanDegrees() * 10.0) / 10.0);
            result.put("tiltDegrees", Math.round(state.getTiltDegrees() * 10.0) / 10.0);
            result.put("zoomLevel", Math.round(state.getZoomLevel() * 100.0) / 100.0);
            result.put("antiFlickerHz", state.getAntiFlickerHz());
            result.put("roomOccupancyCount", state.getRoomOccupancyCount());

            // Project detected people into normalized centroid and confidence entries
            List<Map<String, Object>> people = new ArrayList<>();
            for (PersonDetection p : state.getDetectedPeople()) {
                people.add(Map.of(
                        "id", p.getId(),
                        "centroidX", Math.round(p.getCentroidX() * 100.0) / 100.0,
                        "centroidY", Math.round(p.getCentroidY() * 100.0) / 100.0,
                        "confidence", Math.round(p.getConfidence() * 100.0) / 100.0
                ));
            }
            result.put("detectedPeople", people);
            result.put("lastMessage", state.getLastCommandMessage());

            return objectMapper.writeValueAsString(result);
        } catch (Exception e) {
            logger.error("[EmeetPixyTool] Error fetching Pixy status", e);
            return "{\"error\": \"Failed to retrieve Pixy status: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Configures the tracking mode of the EMEET Pixy camera.
     *
     * @param mode one of "HARDWARE_AI", "SOFTWARE_CV", "OFF", or "PRIVACY"
     * @return JSON string with execution confirmation
     */
    @NadiaTool(name = "setPixyTrackingMode", description = "Sets the tracking mode of the EMEET Pixy camera: HARDWARE_AI (onboard motor tracking), SOFTWARE_CV (host computer vision tracking), OFF (idle), or PRIVACY (lens down).")
    public String setPixyTrackingMode(String mode) {
        logger.info("[EmeetPixyTool] setPixyTrackingMode called: mode={}", mode);
        try {
            if (mode == null || mode.isBlank()) {
                return "{\"error\": \"Tracking mode parameter is required (HARDWARE_AI, SOFTWARE_CV, OFF, PRIVACY)\"}";
            }
            EmeetPixyTrackingMode targetMode;
            // Parse mode string case-insensitively and return a clear error for unsupported values
            try {
                targetMode = EmeetPixyTrackingMode.valueOf(mode.trim().toUpperCase());
            } catch (IllegalArgumentException e) {
                return "{\"error\": \"Invalid tracking mode '" + mode + "'. Valid options: HARDWARE_AI, SOFTWARE_CV, OFF, PRIVACY\"}";
            }

            boolean ok = pixyService.setTrackingMode(targetMode);
            return objectMapper.writeValueAsString(Map.of(
                    "success", ok,
                    "trackingMode", targetMode.name(),
                    "description", targetMode.getDescription()
            ));
        } catch (Exception e) {
            logger.error("[EmeetPixyTool] Error setting tracking mode", e);
            return "{\"error\": \"Failed to set tracking mode: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Queries the number and coordinates of people currently detected in the room.
     *
     * @return JSON string with room occupancy details
     */
    @NadiaTool(name = "getRoomOccupancy", description = "Detects and returns the number of people in the room with their spatial coordinates in the camera field of view.")
    public String getRoomOccupancy() {
        logger.info("[EmeetPixyTool] getRoomOccupancy called");
        try {
            List<PersonDetection> people = pixyService.getDetectedPeople();
            List<Map<String, Object>> occupants = new ArrayList<>();
            for (PersonDetection p : people) {
                occupants.add(Map.of(
                        "id", p.getId(),
                        "box", Map.of("x", p.getX(), "y", p.getY(), "width", p.getWidth(), "height", p.getHeight()),
                        "centroid", Map.of("x", p.getCentroidX(), "y", p.getCentroidY()),
                        "confidence", p.getConfidence()
                ));
            }

            return objectMapper.writeValueAsString(Map.of(
                    "success", true,
                    "occupantCount", occupants.size(),
                    "occupants", occupants
            ));
        } catch (Exception e) {
            logger.error("[EmeetPixyTool] Error getting room occupancy", e);
            return "{\"error\": \"Failed to get room occupancy: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Controls the Pan-Tilt-Zoom (PTZ) positioning of the EMEET Pixy gimbal.
     *
     * @param panDegrees  target pan angle in degrees (-150° to +150°) or null to leave unchanged
     * @param tiltDegrees target tilt angle in degrees (-90° to +90°) or null to leave unchanged
     * @param zoomLevel   target zoom factor (1.0 to 1.5) or null to leave unchanged
     * @return JSON string confirming PTZ command execution
     */
    @NadiaTool(name = "controlPixyPtz", description = "Controls the motorized pan (-150 to +150 deg), tilt (-90 to +90 deg), and zoom (1.0 to 1.5x) of the EMEET Pixy camera.")
    public String controlPixyPtz(Double panDegrees, Double tiltDegrees, Double zoomLevel) {
        logger.info("[EmeetPixyTool] controlPixyPtz called: pan={}, tilt={}, zoom={}", panDegrees, tiltDegrees, zoomLevel);
        try {
            // Apply only the specified PTZ axes so omitted parameters preserve their current positions
            if (panDegrees != null) {
                pixyService.setPan(panDegrees);
            }
            if (tiltDegrees != null) {
                pixyService.setTilt(tiltDegrees);
            }
            if (zoomLevel != null) {
                pixyService.setZoom(zoomLevel);
            }

            // Re-read device snapshot to report actual clamped/applied PTZ coordinates
            EmeetPixyState state = pixyService.getStateSnapshot();
            return objectMapper.writeValueAsString(Map.of(
                    "success", true,
                    "currentPan", state.getPanDegrees(),
                    "currentTilt", state.getTiltDegrees(),
                    "currentZoom", state.getZoomLevel()
            ));
        } catch (Exception e) {
            logger.error("[EmeetPixyTool] Error controlling PTZ", e);
            return "{\"error\": \"Failed to control PTZ: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Centers the camera gimbal to neutral 0° pan, 0° tilt, and 1.0x zoom.
     *
     * @return JSON string confirmation
     */
    @NadiaTool(name = "centerPixyCamera", description = "Centers the EMEET Pixy camera gimbal to its forward home position (0 deg pan, 0 deg tilt, 1.0x zoom).")
    public String centerPixyCamera() {
        logger.info("[EmeetPixyTool] centerPixyCamera called");
        try {
            boolean ok = pixyService.centerCamera();
            return objectMapper.writeValueAsString(Map.of(
                    "success", ok,
                    "message", "Camera gimbal centered successfully"
            ));
        } catch (Exception e) {
            logger.error("[EmeetPixyTool] Error centering camera", e);
            return "{\"error\": \"Failed to center camera: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Configures the microphone audio profile (NOISE_CANCELLATION, LIVE, or ORIGINAL).
     *
     * @param audioMode audio profile name
     * @return JSON confirmation
     */
    @NadiaTool(name = "setPixyAudioMode", description = "Sets the audio pickup mode for the EMEET Pixy microphone array: NOISE_CANCELLATION, LIVE, or ORIGINAL.")
    public String setPixyAudioMode(String audioMode) {
        logger.info("[EmeetPixyTool] setPixyAudioMode called: mode={}", audioMode);
        try {
            if (audioMode == null || audioMode.isBlank()) {
                return "{\"error\": \"Audio mode parameter required (NOISE_CANCELLATION, LIVE, ORIGINAL)\"}";
            }
            // Normalize casing/whitespace before resolving the enum constant
            EmeetPixyAudioMode mode = EmeetPixyAudioMode.valueOf(audioMode.trim().toUpperCase());
            boolean ok = pixyService.setAudioMode(mode);
            return objectMapper.writeValueAsString(Map.of(
                    "success", ok,
                    "audioMode", mode.name(),
                    "description", mode.getDescription()
            ));
        } catch (Exception e) {
            logger.error("[EmeetPixyTool] Error setting audio mode", e);
            return "{\"error\": \"Failed to set audio mode: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Captures a high-resolution still photograph using the EMEET Pixy camera.
     *
     * @param savePath optional custom file destination path (or null for default {@code ~/.nadia/captures/photos/})
     * @return JSON string with saved photo file path
     */
    @NadiaTool(name = "capturePixyPhoto", description = "Captures a still photo snapshot using the EMEET Pixy camera and saves it to disk.")
    public String capturePixyPhoto(String savePath) {
        logger.info("[EmeetPixyTool] capturePixyPhoto called: savePath={}", savePath);
        try {
            String path = pixyService.capturePhoto(savePath);
            return objectMapper.writeValueAsString(Map.of(
                    "success", true,
                    "filePath", path
            ));
        } catch (Exception e) {
            logger.error("[EmeetPixyTool] Error capturing photo", e);
            return "{\"error\": \"Failed to capture photo: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Starts video stream recording on the EMEET Pixy camera.
     *
     * @param savePath optional custom file destination path
     * @return JSON string with recording file destination
     */
    @NadiaTool(name = "startPixyVideo", description = "Starts recording the live video stream from the EMEET Pixy camera to disk.")
    public String startPixyVideo(String savePath) {
        logger.info("[EmeetPixyTool] startPixyVideo called: savePath={}", savePath);
        try {
            String path = pixyService.startVideoRecording(savePath);
            return objectMapper.writeValueAsString(Map.of(
                    "success", true,
                    "recordingFile", path
            ));
        } catch (Exception e) {
            logger.error("[EmeetPixyTool] Error starting video recording", e);
            return "{\"error\": \"Failed to start video recording: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Finalizes and stops active video stream recording on the EMEET Pixy camera.
     *
     * @return JSON string with recording file metrics
     */
    @NadiaTool(name = "stopPixyVideo", description = "Finalizes and stops active video stream recording from the EMEET Pixy camera.")
    public String stopPixyVideo() {
        logger.info("[EmeetPixyTool] stopPixyVideo called");
        try {
            return pixyService.stopVideoRecording();
        } catch (Exception e) {
            logger.error("[EmeetPixyTool] Error stopping video recording", e);
            return "{\"error\": \"Failed to stop video recording: " + e.getMessage() + "\"}";
        }
    }
}
