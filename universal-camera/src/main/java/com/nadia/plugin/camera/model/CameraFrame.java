package com.nadia.plugin.camera.model;


import lombok.Getter;
/**
 * Encapsulates an individual video frame captured from a camera stream.
 * <p>
 * Contains binary frame payload (JPEG, PNG, or raw RGB), capture timestamp, sequence index,
 * and image dimensions.
 * </p>
 */
@Getter
public class CameraFrame {

    /** Raw encoded or pixel image payload bytes for this frame. */
    private final byte[] data;

    /** Horizontal frame resolution in pixels. */
    private final int width;

    /** Vertical frame resolution in pixels. */
    private final int height;

    /** Epoch millisecond timestamp when the frame was captured. */
    private final long timestamp;

    /** Monotonically increasing sequence number assigned within the stream session. */
    private final long frameIndex;

    /** MIME type or pixel format identifier (defaults to {@code "image/jpeg"}). */
    private final String format;

    /**
     * Constructs a new camera frame instance.
     *
     * @param data       raw binary image payload bytes
     * @param width      frame width in pixels
     * @param height     frame height in pixels
     * @param timestamp  epoch capture timestamp in milliseconds
     * @param frameIndex monotonic sequence counter index
     * @param format     format descriptor (e.g. "image/jpeg", "image/png")
     */
    public CameraFrame(byte[] data, int width, int height, long timestamp, long frameIndex, String format) {
        this.data = data;
        this.width = width;
        this.height = height;
        this.timestamp = timestamp;
        this.frameIndex = frameIndex;
        // Default to JPEG when caller omits a specific MIME format descriptor
        this.format = format != null ? format : "image/jpeg";
    }

}
