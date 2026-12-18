package com.nadia.plugin.camera.model;

import java.util.Objects;

/**
 * Domain entity representing an individual human or face detected within the camera frame.
 * <p>
 * Contains normalized bounding box coordinates (values between 0.0 and 1.0 relative to video dimensions),
 * detection confidence, centroid coordinates for tracking trajectories, and detection timestamps.
 * Thread-safe and immutable.
 * </p>
 */
public class PersonDetection {

    /** Transient tracking identifier assigned to this detected person (e.g., "person-1"). */
    private final String id;

    /** Normalized top-left X coordinate in range [0.0, 1.0]. */
    private final double x;

    /** Normalized top-left Y coordinate in range [0.0, 1.0]. */
    private final double y;

    /** Normalized bounding box width clamped so {@code x + width <= 1.0}. */
    private final double width;

    /** Normalized bounding box height clamped so {@code y + height <= 1.0}. */
    private final double height;

    /** Detector confidence score clamped to [0.0, 1.0]. */
    private final double confidence;

    /** Epoch millisecond timestamp when this detection was recorded. */
    private final long timestamp;

    /**
     * Constructs a new person detection record.
     *
     * @param id         unique tracking identifier (e.g. "person-1")
     * @param x          top-left X coordinate normalized to [0.0, 1.0]
     * @param y          top-left Y coordinate normalized to [0.0, 1.0]
     * @param width      bounding box width normalized to [0.0, 1.0]
     * @param height     bounding box height normalized to [0.0, 1.0]
     * @param confidence detection confidence score between 0.0 and 1.0
     * @param timestamp  epoch millisecond timestamp of detection
     * @throws NullPointerException if {@code id} is {@code null}
     */
    public PersonDetection(String id, double x, double y, double width, double height, double confidence, long timestamp) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        // Clamp coordinates to [0.0, 1.0] and constrain box dimensions within the remaining frame bounds
        this.x = Math.max(0.0, Math.min(1.0, x));
        this.y = Math.max(0.0, Math.min(1.0, y));
        this.width = Math.max(0.0, Math.min(1.0 - this.x, width));
        this.height = Math.max(0.0, Math.min(1.0 - this.y, height));
        this.confidence = Math.max(0.0, Math.min(1.0, confidence));
        this.timestamp = timestamp;
    }

    /**
     * Returns the transient tracking identifier for this person.
     *
     * @return tracking ID
     */
    public String getId() {
        return id;
    }

    /**
     * Returns the normalized X coordinate of the top-left corner of the bounding box.
     *
     * @return X coordinate in range [0.0, 1.0]
     */
    public double getX() {
        return x;
    }

    /**
     * Returns the normalized Y coordinate of the top-left corner of the bounding box.
     *
     * @return Y coordinate in range [0.0, 1.0]
     */
    public double getY() {
        return y;
    }

    /**
     * Returns the normalized width of the bounding box.
     *
     * @return width in range [0.0, 1.0]
     */
    public double getWidth() {
        return width;
    }

    /**
     * Returns the normalized height of the bounding box.
     *
     * @return height in range [0.0, 1.0]
     */
    public double getHeight() {
        return height;
    }

    /**
     * Returns the detection confidence score.
     *
     * @return confidence value between 0.0 and 1.0
     */
    public double getConfidence() {
        return confidence;
    }

    /**
     * Returns the timestamp when this person detection occurred.
     *
     * @return epoch milliseconds
     */
    public long getTimestamp() {
        return timestamp;
    }

    /**
     * Calculates the normalized centroid X coordinate of the detected person.
     *
     * @return centroid X in range [0.0, 1.0]
     */
    public double getCentroidX() {
        return x + (width / 2.0);
    }

    /**
     * Calculates the normalized centroid Y coordinate of the detected person.
     *
     * @return centroid Y in range [0.0, 1.0]
     */
    public double getCentroidY() {
        return y + (height / 2.0);
    }

    /**
     * Returns a formatted summary of the person detection ID, normalized bounding box, and confidence.
     *
     * @return string representation of this detection
     */
    @Override
    public String toString() {
        return "PersonDetection{" +
                "id='" + id + '\'' +
                ", box=[" + String.format("%.2f", x) + ", " + String.format("%.2f", y) + ", "
                + String.format("%.2f", width) + ", " + String.format("%.2f", height) + ']' +
                ", confidence=" + String.format("%.2f", confidence) +
                '}';
    }
}
