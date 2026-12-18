package com.nadia.plugin.camera.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Encapsulates the hardware and streaming capabilities of a camera device.
 * <p>
 * Details supported frame resolutions (e.g. 1080p, 720p, 480p), maximum frame rates,
 * supported encoding codecs (MJPEG, H.264, RGB), and hardware features such as Pan-Tilt-Zoom (PTZ).
 * </p>
 */
public class CameraCapabilities {

    /**
     * Supported frame resolution strings (e.g., {@code "1920x1080"}, {@code "1280x720"}).
     */
    private final List<String> supportedResolutions;

    /**
     * Maximum supported capture frame rate in frames per second (clamped to at least 1).
     */
    private final int maxFps;

    /**
     * Supported video codecs and pixel formats (e.g., {@code "MJPEG"}, {@code "H.264"}).
     */
    private final List<String> supportedFormats;

    /**
     * Whether the camera accepts optical or digital Pan-Tilt-Zoom (PTZ) control commands.
     */
    private final boolean supportsPanTiltZoom;

    /**
     * Whether an accompanying audio capture stream is available from the device.
     */
    private final boolean supportsAudio;

    /**
     * Whether still-image snapshot capture is supported.
     */
    private final boolean supportsSnapshots;

    /**
     * Whether continuous video stream recording is supported.
     */
    private final boolean supportsVideoRecording;

    /**
     * Maximum digital zoom multiplier supported by the camera (clamped to at least 1.0).
     */
    private final double maxDigitalZoom;

    /**
     * Constructs a default capabilities profile with standard 1080p / 720p / 480p resolutions at 30 FPS.
     */
    public CameraCapabilities() {
        this(List.of("1920x1080", "1280x720", "640x480"), 30, List.of("MJPEG", "JPEG", "RGB"), false, false, true, true, 4.0);
    }

    /**
     * Constructs a fully specified camera capabilities descriptor.
     *
     * @param supportedResolutions  list of resolution strings (e.g. "1920x1080")
     * @param maxFps                maximum frame rate in FPS
     * @param supportedFormats      supported pixel formats / codecs (e.g. "MJPEG", "H.264")
     * @param supportsPanTiltZoom   whether the camera supports optical or digital PTZ commands
     * @param supportsAudio         whether audio channel streaming is available
     * @param supportsSnapshots     whether still photo snapshots are supported
     * @param supportsVideoRecording whether video recording is supported
     * @param maxDigitalZoom        maximum digital zoom factor
     */
    public CameraCapabilities(List<String> supportedResolutions,
                              int maxFps,
                              List<String> supportedFormats,
                              boolean supportsPanTiltZoom,
                              boolean supportsAudio,
                              boolean supportsSnapshots,
                              boolean supportsVideoRecording,
                              double maxDigitalZoom) {
        // Defensively copy input lists with safe defaults, and clamp FPS/zoom to valid lower bounds.
        this.supportedResolutions = supportedResolutions != null ? new ArrayList<>(supportedResolutions) : List.of("1280x720");
        this.maxFps = Math.max(1, maxFps);
        this.supportedFormats = supportedFormats != null ? new ArrayList<>(supportedFormats) : List.of("JPEG");
        this.supportsPanTiltZoom = supportsPanTiltZoom;
        this.supportsAudio = supportsAudio;
        this.supportsSnapshots = supportsSnapshots;
        this.supportsVideoRecording = supportsVideoRecording;
        this.maxDigitalZoom = Math.max(1.0, maxDigitalZoom);
    }

    /**
     * Returns an unmodifiable list of supported resolution strings.
     *
     * @return supported resolution dimensions
     */
    public List<String> getSupportedResolutions() {
        return Collections.unmodifiableList(supportedResolutions);
    }

    /**
     * Returns the maximum frame rate in frames per second.
     *
     * @return max frame rate
     */
    public int getMaxFps() {
        return maxFps;
    }

    /**
     * Returns supported media codecs and pixel formats.
     *
     * @return list of format names
     */
    public List<String> getSupportedFormats() {
        return Collections.unmodifiableList(supportedFormats);
    }

    /**
     * Indicates if Pan-Tilt-Zoom (PTZ) commands are supported.
     *
     * @return {@code true} if PTZ is supported, {@code false} otherwise
     */
    public boolean isSupportsPanTiltZoom() {
        return supportsPanTiltZoom;
    }

    /**
     * Indicates if audio channel is supported.
     *
     * @return {@code true} if audio is supported, {@code false} otherwise
     */
    public boolean isSupportsAudio() {
        return supportsAudio;
    }

    /**
     * Indicates if still photo snapshot capture is supported.
     *
     * @return {@code true} if snapshots are supported
     */
    public boolean isSupportsSnapshots() {
        return supportsSnapshots;
    }

    /**
     * Indicates if video stream recording to disk is supported.
     *
     * @return {@code true} if recording is supported
     */
    public boolean isSupportsVideoRecording() {
        return supportsVideoRecording;
    }

    /**
     * Returns the maximum supported digital zoom multiplier factor.
     *
     * @return max digital zoom factor
     */
    public double getMaxDigitalZoom() {
        return maxDigitalZoom;
    }

    /**
     * Returns a summary string describing all hardware capabilities and limits.
     *
     * @return formatted capabilities description
     */
    @Override
    public String toString() {
        return "CameraCapabilities{" +
                "resolutions=" + supportedResolutions +
                ", maxFps=" + maxFps +
                ", formats=" + supportedFormats +
                ", ptz=" + supportsPanTiltZoom +
                ", audio=" + supportsAudio +
                ", snapshots=" + supportsSnapshots +
                ", recording=" + supportsVideoRecording +
                ", maxZoom=" + maxDigitalZoom +
                '}';
    }
}
