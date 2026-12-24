package com.nadia.plugin.camera.model;


import lombok.Getter;
import lombok.Setter;
import java.util.Objects;

/**
 * Domain entity representing a discovered or configured camera device (local webcam, LAN IP camera, or remote IP camera).
 * <p>
 * Maintains device identifiers, URI connection strings, authentication credentials, capabilities profile,
 * current streaming and recording status, and real-time operational telemetry.
 * </p>
 */
@Getter
@Setter
public class CameraDevice {

    /** Unique immutable identifier for this camera device (e.g., "cam-local-0"). */
    private final String id;

    /** Human-readable display name shown in UI lists and logs. */
    private String name;

    /** Hardware or streaming protocol classification for this camera. */
    private CameraType type;

    /** Connection URI, RTSP/HTTP URL, or local OS device path. */
    private String sourceUri;

    /** Network IP address or hostname; {@code null} for local USB webcams. */
    private String ipAddress;

    /** Network service port; {@code 0} when not applicable (e.g., local USB). */
    private int port;

    /** Optional authentication username for protected IP streams. */
    private String username;

    /** Optional authentication password for protected IP streams. */
    private String password;

    /** Hardware and stream feature capabilities supported by this device. */
    private CameraCapabilities capabilities;

    /** Current connection and streaming lifecycle status; volatile for cross-thread visibility. */
    private volatile CameraStatus status = CameraStatus.DISCONNECTED;

    /** Whether this device was manually registered as a remote network camera. */
    private boolean remote;

    /** Epoch millisecond timestamp when this camera was last discovered or seen active. */
    private long lastSeenTimestamp = System.currentTimeMillis();

    // Live Telemetry

    /** Most recently measured stream frame rate in frames per second. */
    private volatile double currentFps = 0.0;

    /** Cumulative count of frames received during the current streaming session. */
    private volatile long totalFramesReceived = 0;

    /** Active video stream resolution label (e.g., "1920x1080" or "Unknown"). */
    private volatile String currentResolution = "Unknown";

    /** Most recent connection or decoding error message, or {@code null} when healthy. */
    private volatile String lastErrorMessage = null;

    /** Whether video frames are currently being recorded to disk. */
    private volatile boolean recording = false;

    /** Destination file path of the active recording, or {@code null} when idle. */
    private volatile String activeRecordingPath = null;

    /** Epoch millisecond timestamp when the current recording session started, or {@code 0}. */
    private volatile long recordingStartTime = 0;

    /**
     * Constructs a new camera device model.
     *
     * @param id           unique camera identifier (e.g. "cam-local-0", "cam-ip-192-168-1-50")
     * @param name         friendly display name
     * @param type         camera hardware/protocol type
     * @param sourceUri    connection URI string or device path
     * @param ipAddress    IP address or host name (null for local webcams)
     * @param port         port number (0 for local webcams)
     * @param username     optional authentication username
     * @param password     optional authentication password
     * @param capabilities capabilities descriptor
     * @param remote       {@code true} if this camera was manually registered as a remote camera
     * @throws NullPointerException if {@code id} is {@code null}
     */
    public CameraDevice(String id,
                        String name,
                        CameraType type,
                        String sourceUri,
                        String ipAddress,
                        int port,
                        String username,
                        String password,
                        CameraCapabilities capabilities,
                        boolean remote) {
        // Enforce non-null ID and normalize optional fields to safe defaults
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.name = name != null ? name : id;
        this.type = type != null ? type : CameraType.LOCAL_USB;
        this.sourceUri = sourceUri != null ? sourceUri : "";
        this.ipAddress = ipAddress;
        this.port = port;
        this.username = username;
        this.password = password;
        this.capabilities = capabilities != null ? capabilities : new CameraCapabilities();
        this.remote = remote;
    }

    /**
     * Constructs a basic local or network camera device descriptor.
     *
     * @param id        unique camera identifier
     * @param name      friendly display name
     * @param type      camera type
     * @param sourceUri connection URI or device path
     * @throws NullPointerException if {@code id} is {@code null}
     */
    public CameraDevice(String id, String name, CameraType type, String sourceUri) {
        this(id, name, type, sourceUri, null, 0, null, null, new CameraCapabilities(), false);
    }

    /**
     * Returns the current operational status.
     *
     * @return camera status
     */
    public CameraStatus getStatus() {
        return status;
    }

    /**
     * Sets the operational status.
     *
     * @param status camera status
     */
    public void setStatus(CameraStatus status) {
        this.status = status;
    }

    /**
     * Updates the last seen timestamp to the current epoch time.
     */
    public void updateLastSeen() {
        this.lastSeenTimestamp = System.currentTimeMillis();
    }

    /**
     * Returns the measured live streaming frame rate (FPS).
     *
     * @return current FPS
     */
    public double getCurrentFps() {
        return currentFps;
    }

    /**
     * Sets the measured live streaming frame rate.
     *
     * @param currentFps current FPS
     */
    public void setCurrentFps(double currentFps) {
        this.currentFps = currentFps;
    }

    /**
     * Returns total frames captured during current session.
     *
     * @return frame count
     */
    public long getTotalFramesReceived() {
        return totalFramesReceived;
    }

    /**
     * Increments the total received frame counter.
     */
    public void incrementFrameCount() {
        this.totalFramesReceived++;
    }

    /**
     * Returns the active stream resolution string (e.g. "1920x1080").
     *
     * @return resolution string
     */
    public String getCurrentResolution() {
        return currentResolution;
    }

    /**
     * Sets the active stream resolution.
     *
     * @param currentResolution resolution string
     */
    public void setCurrentResolution(String currentResolution) {
        this.currentResolution = currentResolution;
    }

    /**
     * Returns the last captured error message, or null if healthy.
     *
     * @return error message
     */
    public String getLastErrorMessage() {
        return lastErrorMessage;
    }

    /**
     * Sets the last error message.
     *
     * @param lastErrorMessage error message string
     */
    public void setLastErrorMessage(String lastErrorMessage) {
        this.lastErrorMessage = lastErrorMessage;
    }

    /**
     * Indicates whether video recording is active.
     *
     * @return {@code true} if recording to disk
     */
    public boolean isRecording() {
        return recording;
    }

    /**
     * Sets the video recording state.
     *
     * @param recording {@code true} if recording
     */
    public void setRecording(boolean recording) {
        this.recording = recording;
    }

    /**
     * Returns the file path of the active video recording.
     *
     * @return file path or null
     */
    public String getActiveRecordingPath() {
        return activeRecordingPath;
    }

    /**
     * Sets the active video recording file path.
     *
     * @param activeRecordingPath recording target path
     */
    public void setActiveRecordingPath(String activeRecordingPath) {
        this.activeRecordingPath = activeRecordingPath;
    }

    /**
     * Returns the timestamp when recording started.
     *
     * @return epoch milliseconds
     */
    public long getRecordingStartTime() {
        return recordingStartTime;
    }

    /**
     * Sets the recording start epoch timestamp.
     *
     * @param recordingStartTime epoch milliseconds
     */
    public void setRecordingStartTime(long recordingStartTime) {
        this.recordingStartTime = recordingStartTime;
    }

    /**
     * Compares camera devices by their unique {@link #id} identifier.
     *
     * @param o the object to compare against
     * @return {@code true} if {@code o} is a {@code CameraDevice} with the same {@code id}
     */
    @Override
    public boolean equals(Object o) {
        // Identity equality is keyed solely on the immutable device ID
        if (this == o) return true;
        if (!(o instanceof CameraDevice that)) return false;
        return Objects.equals(id, that.id);
    }

    /**
     * Computes the hash code consistent with {@link #equals(Object)} using {@link #id}.
     *
     * @return hash code derived from {@code id}
     */
    @Override
    public int hashCode() {
        return Objects.hash(id);
    }

    /**
     * Returns a concise summary of the camera's identity, status, FPS, and resolution.
     *
     * @return formatted string representation of this camera device
     */
    @Override
    public String toString() {
        return "CameraDevice{" +
                "id='" + id + '\'' +
                ", name='" + name + '\'' +
                ", type=" + type +
                ", uri='" + sourceUri + '\'' +
                ", status=" + status +
                ", fps=" + String.format(java.util.Locale.US, "%.1f", currentFps) +
                ", resolution='" + currentResolution + '\'' +
                '}';
    }
}
