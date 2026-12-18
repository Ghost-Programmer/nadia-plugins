package com.nadia.plugin.camera.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * State snapshot model representing the operational status, hardware PTZ position,
 * tracking mode, audio configuration, and real-time room occupancy of an EMEET Pixy camera.
 * <p>
 * Thread-safe read model used across REST services, JavaFX UI, and cognitive agent tools.
 * </p>
 */
public class EmeetPixyState {

    /** Unique identifier of the camera device this snapshot describes. */
    private final String cameraId;

    /** Whether the video stream is currently active and connected. */
    private final boolean connected;

    /** Whether the USB HID control endpoint is accessible for hardware commands. */
    private final boolean hidAvailable;

    /** Active tracking or privacy operational mode. */
    private final EmeetPixyTrackingMode trackingMode;

    /** Active microphone audio processing profile. */
    private final EmeetPixyAudioMode audioMode;

    /** Whether onboard palm/hand gesture recognition is enabled. */
    private final boolean gestureControlEnabled;

    /** Idle timeout in seconds before auto-engaging privacy mode ({@code 0} = disabled). */
    private final int autoPrivacyTimeoutSeconds;

    /** Current gimbal pan angle in degrees, typically within [-150.0, 150.0]. */
    private final double panDegrees;

    /** Current gimbal tilt angle in degrees, typically within [-90.0, 90.0]. */
    private final double tiltDegrees;

    /** Current zoom multiplier factor, typically within [1.0, 1.5]. */
    private final double zoomLevel;

    /** Power-line anti-flicker frequency in Hertz ({@code 0}, {@code 50}, or {@code 60}). */
    private final int antiFlickerHz;

    /** Defensive copy of people currently detected in the camera's field of view. */
    private final List<PersonDetection> detectedPeople;

    /** Human-readable status or outcome from the most recently executed command. */
    private final String lastCommandMessage;

    /** Epoch millisecond timestamp when this immutable state snapshot was captured. */
    private final long lastUpdatedTimestamp;

    /**
     * Constructs a comprehensive state snapshot of an EMEET Pixy device.
     *
     * @param cameraId                  the unique camera device identifier
     * @param connected                 whether the video stream is active
     * @param hidAvailable              whether the USB HID control interface is accessible
     * @param trackingMode              current active tracking mode (OFF, HARDWARE_AI, SOFTWARE_CV, PRIVACY)
     * @param audioMode                 current audio noise profile
     * @param gestureControlEnabled     whether gesture recognition is enabled
     * @param autoPrivacyTimeoutSeconds idle auto-privacy timeout in seconds (0 = disabled)
     * @param panDegrees                current pan angle in degrees (-150 to +150)
     * @param tiltDegrees               current tilt angle in degrees (-90 to +90)
     * @param zoomLevel                 current digital/optical zoom level (1.0 to 1.5)
     * @param antiFlickerHz             anti-flicker frequency setting (0, 50, or 60 Hz)
     * @param detectedPeople            list of currently detected persons in the room
     * @param lastCommandMessage        status or message from the last executed command
     * @param lastUpdatedTimestamp      epoch millisecond timestamp of this snapshot
     */
    public EmeetPixyState(String cameraId,
                          boolean connected,
                          boolean hidAvailable,
                          EmeetPixyTrackingMode trackingMode,
                          EmeetPixyAudioMode audioMode,
                          boolean gestureControlEnabled,
                          int autoPrivacyTimeoutSeconds,
                          double panDegrees,
                          double tiltDegrees,
                          double zoomLevel,
                          int antiFlickerHz,
                          List<PersonDetection> detectedPeople,
                          String lastCommandMessage,
                          long lastUpdatedTimestamp) {
        // Normalize nullable inputs and defensively copy detections to preserve snapshot immutability
        this.cameraId = cameraId != null ? cameraId : "unknown";
        this.connected = connected;
        this.hidAvailable = hidAvailable;
        this.trackingMode = trackingMode != null ? trackingMode : EmeetPixyTrackingMode.OFF;
        this.audioMode = audioMode != null ? audioMode : EmeetPixyAudioMode.NOISE_CANCELLATION;
        this.gestureControlEnabled = gestureControlEnabled;
        this.autoPrivacyTimeoutSeconds = autoPrivacyTimeoutSeconds;
        this.panDegrees = panDegrees;
        this.tiltDegrees = tiltDegrees;
        this.zoomLevel = zoomLevel;
        this.antiFlickerHz = antiFlickerHz;
        this.detectedPeople = detectedPeople != null ? new ArrayList<>(detectedPeople) : Collections.emptyList();
        this.lastCommandMessage = lastCommandMessage != null ? lastCommandMessage : "Ready";
        this.lastUpdatedTimestamp = lastUpdatedTimestamp;
    }

    /**
     * Returns the camera device identifier.
     *
     * @return camera ID
     */
    public String getCameraId() {
        return cameraId;
    }

    /**
     * Indicates whether the camera video stream is active.
     *
     * @return {@code true} if connected and streaming
     */
    public boolean isConnected() {
        return connected;
    }

    /**
     * Indicates whether the USB HID interface is open and accepting command reports.
     *
     * @return {@code true} if HID endpoint is available
     */
    public boolean isHidAvailable() {
        return hidAvailable;
    }

    /**
     * Returns the active tracking mode.
     *
     * @return tracking mode
     */
    public EmeetPixyTrackingMode getTrackingMode() {
        return trackingMode;
    }

    /**
     * Returns the active microphone audio mode.
     *
     * @return audio mode
     */
    public EmeetPixyAudioMode getAudioMode() {
        return audioMode;
    }

    /**
     * Indicates if gesture control is enabled.
     *
     * @return {@code true} if gesture control is active
     */
    public boolean isGestureControlEnabled() {
        return gestureControlEnabled;
    }

    /**
     * Returns the auto-privacy timeout in seconds (0 = disabled).
     *
     * @return timeout seconds
     */
    public int getAutoPrivacyTimeoutSeconds() {
        return autoPrivacyTimeoutSeconds;
    }

    /**
     * Returns the current gimbal pan angle in degrees.
     *
     * @return pan angle in range [-150.0, 150.0]
     */
    public double getPanDegrees() {
        return panDegrees;
    }

    /**
     * Returns the current gimbal tilt angle in degrees.
     *
     * @return tilt angle in range [-90.0, 90.0]
     */
    public double getTiltDegrees() {
        return tiltDegrees;
    }

    /**
     * Returns the current zoom multiplier level.
     *
     * @return zoom factor in range [1.0, 1.5]
     */
    public double getZoomLevel() {
        return zoomLevel;
    }

    /**
     * Returns the power-line anti-flicker setting in Hertz (0 = off, 50, or 60).
     *
     * @return frequency in Hz
     */
    public int getAntiFlickerHz() {
        return antiFlickerHz;
    }

    /**
     * Returns the unmodifiable list of persons currently detected in the camera frame.
     *
     * @return detected people
     */
    public List<PersonDetection> getDetectedPeople() {
        return Collections.unmodifiableList(detectedPeople);
    }

    /**
     * Returns the room occupancy count based on detected persons.
     *
     * @return number of people currently visible in room
     */
    public int getRoomOccupancyCount() {
        return detectedPeople.size();
    }

    /**
     * Returns the status message from the last executed command.
     *
     * @return command message
     */
    public String getLastCommandMessage() {
        return lastCommandMessage;
    }

    /**
     * Returns the timestamp when this state snapshot was recorded.
     *
     * @return epoch milliseconds
     */
    public long getLastUpdatedTimestamp() {
        return lastUpdatedTimestamp;
    }
}
