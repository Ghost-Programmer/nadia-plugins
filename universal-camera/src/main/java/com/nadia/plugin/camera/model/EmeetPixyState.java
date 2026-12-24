package com.nadia.plugin.camera.model;


import lombok.Getter;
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
@Getter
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
        this.detectedPeople = detectedPeople != null ? new ArrayList<>(detectedPeople) : List.of();
        this.lastCommandMessage = lastCommandMessage != null ? lastCommandMessage : "Ready";
        this.lastUpdatedTimestamp = lastUpdatedTimestamp;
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

}
