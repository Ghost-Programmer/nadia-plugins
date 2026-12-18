package com.nadia.plugin.camera.service;

import com.nadia.app.plugin.api.NadiaPluginContext;

import com.nadia.plugin.camera.CameraEvent;
import com.nadia.plugin.camera.model.*;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * High-level orchestration service for interfacing with the EMEET Pixy dual-camera AI PTZ webcam.
 * <p>
 * Manages cross-platform USB HID protocol communications, Pan-Tilt-Zoom (PTZ) gimbal movements,
 * photo and video capture execution, hardware AI auto-tracking, and host-side computer vision room occupancy tracking.
 * Coordinates with {@link CameraService} for frame streaming and publishes {@link CameraEvent} updates.
 * </p>
 * <p>
 * Lifecycle &amp; Threading: auto-discovers and binds to an available Pixy camera on construction,
 * synchronizes mutating hardware/state operations, and releases frame listeners and HID handles in
 * {@link #close()} ({@code @PreDestroy}).
 * </p>
 */
public class EmeetPixyServiceImpl implements EmeetPixyService {

    /** SLF4J logger for EMEET Pixy binding, tracking, and PTZ control diagnostics. */
    private static final Logger logger = LoggerFactory.getLogger(EmeetPixyService.class);

    /** Underlying camera service managing device discovery, frame streaming, and media capture. */
    private final CameraService cameraService;

    /** Optional Spring application event publisher for broadcasting camera status updates. */
    private final NadiaPluginContext pluginContext;

    /** USB HID client handling vendor-specific tracking, audio, gesture, and privacy commands. */
    private final EmeetPixyHidClient hidClient;

    /** Cross-platform UVC/PTZ controller managing pan, tilt, zoom, and anti-flicker settings. */
    private final CrossPlatformPtzController ptzController;

    /** Host-side computer vision tracker estimating room occupancy and centering subjects in software CV mode. */
    private final RoomPersonTracker roomTracker;

    /** Identifier of the currently bound camera device, or {@code null} when unbound. */
    private final AtomicReference<String> boundCameraId = new AtomicReference<>(null);

    /** Currently active camera tracking mode (hardware AI, software CV, privacy, or off). */
    private final AtomicReference<EmeetPixyTrackingMode> activeTrackingMode = new AtomicReference<>(EmeetPixyTrackingMode.OFF);

    /** Currently configured microphone audio noise-cancellation profile. */
    private final AtomicReference<EmeetPixyAudioMode> activeAudioMode = new AtomicReference<>(EmeetPixyAudioMode.NOISE_CANCELLATION);

    /** Whether hardware hand-gesture recognition is currently enabled on the device. */
    private final AtomicBoolean gestureControlActive = new AtomicBoolean(true);

    /** Configured idle auto-privacy timeout in seconds ({@code 0} means disabled). */
    private int autoPrivacyTimeout = 0;

    /** Human-readable status summary of the most recent command or lifecycle transition. */
    private String lastCommandMessage = "Initialized";

    /** Reusable frame callback registered on {@link CameraService} to feed frames into {@link #roomTracker}. */
    private final Consumer<CameraFrame> frameListener = this::onCameraFrameReceived;

    /**
     * Constructs the EMEET Pixy camera service with core dependencies.
     *
     * @param cameraService  underlying camera service managing video streams and frame distribution
     * @param eventPublisher publisher for application-wide camera events
     */
    public EmeetPixyServiceImpl(CameraService cameraService, NadiaPluginContext pluginContext) {
        this.cameraService = cameraService;
        this.pluginContext = pluginContext;

                this.hidClient = new EmeetPixyHidClient();
        this.ptzController = new CrossPlatformPtzController("/dev/video0");
        this.roomTracker = new RoomPersonTracker(this.ptzController);

        autoDetectAndBindPixy();
    }

    /**
     * Automatically searches registered camera devices and initiates connection to an EMEET Pixy camera.
     *
     * @return {@code true} if an EMEET Pixy camera was discovered and bound
     */
    @Override
    public synchronized boolean autoDetectAndBindPixy() {
        if (cameraService == null) return false;

        List<CameraDevice> cameras = cameraService.getAllCameras();
        for (CameraDevice cam : cameras) {
            if (isPixyDevice(cam)) {
                return bindToCamera(cam.getId());
            }
        }
        return false;
    }

    /**
     * Inspects a camera device descriptor to determine if it is an EMEET Pixy camera.
     *
     * @param device the camera device model
     * @return {@code true} if device name or URI corresponds to an EMEET Pixy
     */
    public static boolean isPixyDevice(CameraDevice device) {
        if (device == null) return false;
        String name = device.getName() != null ? device.getName().toUpperCase() : "";
        String uri = device.getSourceUri() != null ? device.getSourceUri().toUpperCase() : "";
        // Match either friendly device names or EMEET Pixy USB VID/PID identifiers (328F / 00C0)
        return name.contains("EMEET") || name.contains("PIXY") || uri.contains("328F") || uri.contains("00C0");
    }

    /**
     * Binds this service to a specific camera device ID, subscribing to its video frames and establishing HID control.
     *
     * @param cameraId unique identifier of the target camera
     * @return {@code true} if successfully bound; {@code false} if {@code cameraId} is {@code null}
     */
    @Override
    public synchronized boolean bindToCamera(String cameraId) {
        if (cameraId == null) return false;

        // Unbind existing camera first so we do not leak stale frame listeners
        if (boundCameraId.get() != null && !boundCameraId.get().equals(cameraId)) {
            unbindCamera();
        }

        this.boundCameraId.set(cameraId);
        CameraDevice device = cameraService.getCamera(cameraId).orElse(null);
        if (device != null) {
            this.ptzController.setDevicePath(device.getSourceUri());
        }

        // Connect HID (falls back gracefully when USB HID is unavailable on the host)
        boolean hidConnected = this.hidClient.connect();
        logger.info("[EmeetPixyService] Bound to camera ID '{}'. HID status: {}", cameraId, hidConnected ? "CONNECTED" : "FALLBACK");

        // Subscribe to live video frames for room person tracking
        this.cameraService.addFrameListener(cameraId, frameListener);

        this.lastCommandMessage = "Bound to camera: " + cameraId;
        publishEvent(CameraEvent.ActionType.STATUS_CHANGED, device, null, "Bound to EMEET Pixy camera.");
        return true;
    }

    /**
     * Unbinds from the active camera device, releasing frame listeners.
     */
    @Override
    public synchronized void unbindCamera() {
        String oldId = boundCameraId.getAndSet(null);
        if (oldId != null && cameraService != null) {
            cameraService.removeFrameListener(oldId, frameListener);
            logger.info("[EmeetPixyService] Unbound from camera ID '{}'", oldId);
        }
    }

    /**
     * Configures the tracking mode (OFF, HARDWARE_AI, SOFTWARE_CV, or PRIVACY).
     * Ensures hardware AI tracking and host-side software CV centering are mutually exclusive.
     *
     * @param mode target tracking operational mode
     * @return {@code true} if command was applied
     */
    @Override
    public synchronized boolean setTrackingMode(EmeetPixyTrackingMode mode) {
        if (mode == null) return false;
        this.activeTrackingMode.set(mode);

        boolean hidSuccess = false;
        if (mode == EmeetPixyTrackingMode.HARDWARE_AI) {
            // Disable host-side PTZ centering so it does not fight the onboard hardware tracker
            this.roomTracker.setSoftwareCenteringEnabled(false);
            hidSuccess = this.hidClient.sendTrackingMode(EmeetPixyTrackingMode.HARDWARE_AI);
            this.lastCommandMessage = "Hardware AI tracking enabled";
        } else if (mode == EmeetPixyTrackingMode.SOFTWARE_CV) {
            // Put hardware gimbal in idle mode so host software can control pan/tilt without conflict
            this.hidClient.sendTrackingMode(EmeetPixyTrackingMode.OFF);
            this.roomTracker.setSoftwareCenteringEnabled(true);
            hidSuccess = true;
            this.lastCommandMessage = "Software CV tracking enabled";
        } else if (mode == EmeetPixyTrackingMode.PRIVACY) {
            this.roomTracker.setSoftwareCenteringEnabled(false);
            hidSuccess = this.hidClient.sendTrackingMode(EmeetPixyTrackingMode.PRIVACY);
            this.lastCommandMessage = "Privacy mode engaged";
        } else {
            this.roomTracker.setSoftwareCenteringEnabled(false);
            hidSuccess = this.hidClient.sendTrackingMode(EmeetPixyTrackingMode.OFF);
            this.lastCommandMessage = "Tracking disabled (Idle)";
        }

        logger.info("[EmeetPixyService] Configured tracking mode to: {}", mode.getDescription());
        return hidSuccess;
    }

    /**
     * Configures the microphone audio noise profile.
     *
     * @param mode audio noise cancellation mode
     * @return {@code true} if applied successfully
     */
    @Override
    public synchronized boolean setAudioMode(EmeetPixyAudioMode mode) {
        if (mode == null) return false;
        this.activeAudioMode.set(mode);
        boolean success = this.hidClient.sendAudioMode(mode);
        this.lastCommandMessage = "Audio mode: " + mode.getDescription();
        return success;
    }

    /**
     * Enables or disables hardware gesture control recognition.
     *
     * @param enabled {@code true} to enable gesture controls
     * @return {@code true} if applied successfully
     */
    @Override
    public synchronized boolean setGestureControl(boolean enabled) {
        this.gestureControlActive.set(enabled);
        boolean success = this.hidClient.sendGestureControl(enabled);
        this.lastCommandMessage = "Gesture control: " + (enabled ? "ON" : "OFF");
        return success;
    }

    /**
     * Configures auto-privacy idle timeout.
     *
     * @param seconds timeout in seconds (0 = disabled)
     * @return {@code true} if applied successfully
     */
    @Override
    public synchronized boolean setAutoPrivacyTimeout(int seconds) {
        this.autoPrivacyTimeout = seconds;
        boolean success = this.hidClient.sendAutoPrivacyTimeout(seconds);
        this.lastCommandMessage = "Auto-privacy timeout: " + seconds + "s";
        return success;
    }

    /**
     * Centers the camera gimbal to neutral position (0° pan, 0° tilt, 1.0x zoom).
     *
     * @return {@code true} if centering succeeded
     */
    @Override
    public synchronized boolean centerCamera() {
        boolean success = this.ptzController.center();
        this.lastCommandMessage = "Camera gimbal centered";
        return success;
    }

    /**
     * Sets absolute pan angle in degrees.
     *
     * @param degrees angle between -150° and +150°
     * @return {@code true} if command succeeded
     */
    @Override
    public synchronized boolean setPan(double degrees) {
        return this.ptzController.setPanDegrees(degrees);
    }

    /**
     * Adjusts pan angle by relative degrees.
     *
     * @param deltaDegrees relative degrees to step (positive = right, negative = left)
     * @return {@code true} if command succeeded
     */
    @Override
    public synchronized boolean stepPan(double deltaDegrees) {
        return this.ptzController.stepPanDegrees(deltaDegrees);
    }

    /**
     * Sets absolute tilt angle in degrees.
     *
     * @param degrees angle between -90° and +90°
     * @return {@code true} if command succeeded
     */
    @Override
    public synchronized boolean setTilt(double degrees) {
        return this.ptzController.setTiltDegrees(degrees);
    }

    /**
     * Adjusts tilt angle by relative degrees.
     *
     * @param deltaDegrees relative degrees to step (positive = up, negative = down)
     * @return {@code true} if command succeeded
     */
    @Override
    public synchronized boolean stepTilt(double deltaDegrees) {
        return this.ptzController.stepTiltDegrees(deltaDegrees);
    }

    /**
     * Sets optical/digital zoom factor.
     *
     * @param zoomFactor multiplier between 1.0 and 1.5
     * @return {@code true} if command succeeded
     */
    @Override
    public synchronized boolean setZoom(double zoomFactor) {
        return this.ptzController.setZoom(zoomFactor);
    }

    /**
     * Configures power-line frequency anti-flicker filter.
     *
     * @param hz 0 (off), 50 (50 Hz), or 60 (60 Hz)
     * @return {@code true} if command succeeded
     */
    @Override
    public synchronized boolean setAntiFlicker(int hz) {
        return this.ptzController.setAntiFlicker(hz);
    }

    /**
     * Captures a still photograph from the EMEET Pixy camera.
     *
     * @param customPath optional custom destination path (or null for default {@code ~/.nadia/captures/photos/})
     * @return absolute path of the saved photograph
     * @throws IllegalStateException if no EMEET Pixy camera is currently bound
     * @throws IOException           if photo capture or file writing fails
     */
    @Override
    public synchronized String capturePhoto(String customPath) throws IOException {
        String camId = getActiveCameraId();
        if (camId == null) {
            throw new IllegalStateException("No EMEET Pixy camera is currently bound.");
        }
        return cameraService.capturePhoto(camId, customPath);
    }

    /**
     * Starts video recording on the EMEET Pixy camera.
     *
     * @param customPath optional custom destination path
     * @return absolute path of the recording file
     * @throws IllegalStateException if no EMEET Pixy camera is currently bound
     * @throws IOException           if video file cannot be initiated
     */
    @Override
    public synchronized String startVideoRecording(String customPath) throws IOException {
        String camId = getActiveCameraId();
        if (camId == null) {
            throw new IllegalStateException("No EMEET Pixy camera is currently bound.");
        }
        return cameraService.startVideoRecording(camId, customPath);
    }

    /**
     * Stops live video recording and finalizes the video file.
     *
     * @return JSON summary of the finalized video recording, or a JSON error object if no camera is bound
     */
    @Override
    public synchronized String stopVideoRecording() {
        String camId = getActiveCameraId();
        if (camId == null) {
            return "{\"error\": \"No EMEET Pixy camera is currently bound\"}";
        }
        return cameraService.stopVideoRecording(camId);
    }

    /**
     * Returns an immutable state snapshot of the EMEET Pixy camera.
     *
     * @return state snapshot
     */
    @Override
    public synchronized EmeetPixyState getStateSnapshot() {
        String camId = getActiveCameraId();
        boolean connected = false;
        if (camId != null) {
            CameraDevice dev = cameraService.getCamera(camId).orElse(null);
            // Consider the camera actively connected only while streaming or recording frames
            connected = (dev != null && (dev.getStatus() == CameraStatus.STREAMING || dev.getStatus() == CameraStatus.RECORDING));
        }

        return new EmeetPixyState(
                camId != null ? camId : "cam-pixy-unbound",
                connected,
                hidClient.isConnected(),
                activeTrackingMode.get(),
                activeAudioMode.get(),
                gestureControlActive.get(),
                autoPrivacyTimeout,
                ptzController.getCurrentPanDeg(),
                ptzController.getCurrentTiltDeg(),
                ptzController.getCurrentZoom(),
                ptzController.getCurrentAntiFlickerHz(),
                roomTracker.getActiveDetections(),
                lastCommandMessage,
                System.currentTimeMillis()
        );
    }

    /**
     * Returns the list of persons currently detected in the room.
     *
     * @return detected persons
     */
    @Override
    public List<PersonDetection> getDetectedPeople() {
        return roomTracker.getActiveDetections();
    }

    /**
     * Returns the real-time room occupancy headcount.
     *
     * @return number of people in room
     */
    @Override
    public int getRoomOccupancy() {
        return roomTracker.getRoomOccupancy();
    }

    /**
     * Returns current pan angle in degrees.
     *
     * @return pan angle in degrees (-150 to +150)
     */
    @Override
    public double getPanDegrees() {
        return ptzController.getCurrentPanDeg();
    }

    /**
     * Returns current tilt angle in degrees.
     *
     * @return tilt angle in degrees (-90 to +90)
     */
    @Override
    public double getTiltDegrees() {
        return ptzController.getCurrentTiltDeg();
    }

    /**
     * Returns current zoom level factor.
     *
     * @return zoom multiplier (1.0 to 1.5)
     */
    @Override
    public double getZoomFactor() {
        return ptzController.getCurrentZoom();
    }

    /**
     * Returns the currently active tracking mode.
     *
     * @return active tracking operational mode
     */
    @Override
    public EmeetPixyTrackingMode getActiveTrackingMode() {
        return activeTrackingMode.get();
    }

    /**
     * Returns the currently active microphone audio mode.
     *
     * @return active audio noise profile
     */
    @Override
    public EmeetPixyAudioMode getActiveAudioMode() {
        return activeAudioMode.get();
    }

    /**
     * Returns the real-time room occupancy headcount.
     *
     * @return number of people detected in room
     */
    @Override
    public int getRoomOccupancyCount() {
        return roomTracker.getRoomOccupancy();
    }

    /**
     * Returns latest detected persons in the room.
     *
     * @return list of detected persons
     */
    @Override
    public List<PersonDetection> getLatestDetections() {
        return roomTracker.getActiveDetections();
    }

    /**
     * Returns the bound camera device ID, attempting lazy auto-discovery if currently unset.
     *
     * @return camera ID or {@code null} if no EMEET Pixy camera is available
     */
    @Override
    public String getActiveCameraId() {
        // Lazily attempt re-detection in case the device was plugged in after service construction
        if (boundCameraId.get() == null) {
            autoDetectAndBindPixy();
        }
        return boundCameraId.get();
    }

    /**
     * Processes each incoming video frame from {@link CameraService} through the room person tracker.
     *
     * @param frame the newly captured camera frame
     */
    private void onCameraFrameReceived(CameraFrame frame) {
        roomTracker.processFrame(frame);
    }

    /**
     * Publishes a {@link CameraEvent} to the Spring application event bus when an event publisher is available.
     *
     * @param actionType the type of camera action or state transition
     * @param device     the associated camera device descriptor, if known
     * @param filePath   optional captured media file path
     * @param message    human-readable event summary message
     */
    private void publishEvent(CameraEvent.ActionType actionType, CameraDevice device, String filePath, String message) {
        
    }

    /**
     * Pre-destroy cleanup hook that unbinds frame listeners and closes USB HID resources.
     */
    @Override
        public synchronized void close() {
        unbindCamera();
        hidClient.close();
        logger.info("[EmeetPixyService] Closed EMEET Pixy service resources.");
    }
}
