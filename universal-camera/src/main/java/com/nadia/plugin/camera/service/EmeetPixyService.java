package com.nadia.plugin.camera.service;

import com.nadia.plugin.camera.CameraEvent;
import com.nadia.plugin.camera.model.CameraDevice;
import com.nadia.plugin.camera.model.CameraFrame;
import com.nadia.plugin.camera.model.CameraStatus;
import com.nadia.plugin.camera.model.EmeetPixyAudioMode;
import com.nadia.plugin.camera.model.EmeetPixyState;
import com.nadia.plugin.camera.model.EmeetPixyTrackingMode;
import com.nadia.plugin.camera.model.PersonDetection;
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
 * Thread-safe.
 * </p>
 */
public interface EmeetPixyService extends AutoCloseable {

    /**
     * Inspects a camera device descriptor to determine if it is an EMEET Pixy camera.
     *
     * @param device the camera device model
     * @return {@code true} if device name or URI corresponds to an EMEET Pixy
     */
    static boolean isPixyDevice(CameraDevice device) {
        return EmeetPixyServiceImpl.isPixyDevice(device);
    }

    /**
     * Automatically searches registered camera devices and initiates connection to an EMEET Pixy camera.
     *
     * @return {@code true} if an EMEET Pixy camera was discovered and bound
     */
    boolean autoDetectAndBindPixy();

    /**
     * Binds this service to a specific camera device ID, subscribing to its video frames and establishing HID control.
     *
     * @param cameraId unique identifier of the target camera
     * @return {@code true} if successfully bound
     */
    boolean bindToCamera(String cameraId);

    /**
     * Unbinds from the active camera device, releasing frame listeners.
     */
    void unbindCamera();

    /**
     * Configures the tracking mode (OFF, HARDWARE_AI, SOFTWARE_CV, or PRIVACY).
     *
     * @param mode target tracking operational mode
     * @return {@code true} if command was applied
     */
    boolean setTrackingMode(EmeetPixyTrackingMode mode);

    /**
     * Configures the microphone audio noise profile.
     *
     * @param mode audio noise cancellation mode
     * @return {@code true} if applied successfully
     */
    boolean setAudioMode(EmeetPixyAudioMode mode);

    /**
     * Enables or disables hardware gesture control recognition.
     *
     * @param enabled {@code true} to enable gesture controls
     * @return {@code true} if applied successfully
     */
    boolean setGestureControl(boolean enabled);

    /**
     * Configures auto-privacy idle timeout.
     *
     * @param seconds timeout in seconds (0 = disabled)
     * @return {@code true} if applied successfully
     */
    boolean setAutoPrivacyTimeout(int seconds);

    /**
     * Centers the camera gimbal to neutral position (0° pan, 0° tilt, 1.0x zoom).
     *
     * @return {@code true} if centering succeeded
     */
    boolean centerCamera();

    /**
     * Sets absolute pan angle in degrees.
     *
     * @param degrees angle between -150° and +150°
     * @return {@code true} if command succeeded
     */
    boolean setPan(double degrees);

    /**
     * Adjusts pan angle by relative degrees.
     *
     * @param deltaDegrees relative degrees to step (positive = right, negative = left)
     * @return {@code true} if command succeeded
     */
    boolean stepPan(double deltaDegrees);

    /**
     * Sets absolute tilt angle in degrees.
     *
     * @param degrees angle between -90° and +90°
     * @return {@code true} if command succeeded
     */
    boolean setTilt(double degrees);

    /**
     * Adjusts tilt angle by relative degrees.
     *
     * @param deltaDegrees relative degrees to step (positive = up, negative = down)
     * @return {@code true} if command succeeded
     */
    boolean stepTilt(double deltaDegrees);

    /**
     * Sets optical/digital zoom factor.
     *
     * @param zoomFactor multiplier between 1.0 and 1.5
     * @return {@code true} if command succeeded
     */
    boolean setZoom(double zoomFactor);

    /**
     * Configures power-line frequency anti-flicker filter.
     *
     * @param hz 0 (off), 50 (50 Hz), or 60 (60 Hz)
     * @return {@code true} if command succeeded
     */
    boolean setAntiFlicker(int hz);

    /**
     * Captures a still photograph from the EMEET Pixy camera.
     *
     * @param customPath optional custom destination path (or null for default {@code ~/.nadia/captures/photos/})
     * @return absolute path of the saved photograph
     * @throws IOException if photo capture or file writing fails
     */
    String capturePhoto(String customPath) throws IOException;

    /**
     * Starts video recording on the EMEET Pixy camera.
     *
     * @param customPath optional custom destination path
     * @return absolute path of the recording file
     * @throws IOException if video file cannot be initiated
     */
    String startVideoRecording(String customPath) throws IOException;

    /**
     * Stops live video recording and finalizes the video file.
     *
     * @return JSON summary of the finalized video recording
     */
    String stopVideoRecording();

    /**
     * Returns an immutable state snapshot of the EMEET Pixy camera.
     *
     * @return state snapshot
     */
    EmeetPixyState getStateSnapshot();

    /**
     * Returns the list of persons currently detected in the room.
     *
     * @return detected persons
     */
    List<PersonDetection> getDetectedPeople();

    /**
     * Returns the real-time room occupancy headcount.
     *
     * @return number of people in room
     */
    int getRoomOccupancy();

    /**
     * Returns current pan angle in degrees.
     *
     * @return pan angle in degrees (-150 to +150)
     */
    double getPanDegrees();

    /**
     * Returns current tilt angle in degrees.
     *
     * @return tilt angle in degrees (-90 to +90)
     */
    double getTiltDegrees();

    /**
     * Returns current zoom level factor.
     *
     * @return zoom multiplier (1.0 to 1.5)
     */
    double getZoomFactor();

    /**
     * Returns the currently active tracking mode.
     *
     * @return active tracking operational mode
     */
    EmeetPixyTrackingMode getActiveTrackingMode();

    /**
     * Returns the currently active microphone audio mode.
     *
     * @return active audio noise profile
     */
    EmeetPixyAudioMode getActiveAudioMode();

    /**
     * Returns the real-time room occupancy headcount.
     *
     * @return number of people detected in room
     */
    int getRoomOccupancyCount();

    /**
     * Returns latest detected persons in the room.
     *
     * @return list of detected persons
     */
    List<PersonDetection> getLatestDetections();

    /**
     * Returns the bound camera device ID, attempting auto-discovery if currently unset.
     *
     * @return camera ID or null
     */
    String getActiveCameraId();

    /**
     * Releases bound camera frame listeners, stops active tracking or recording, and closes HID resources.
     */
    void close();
}
