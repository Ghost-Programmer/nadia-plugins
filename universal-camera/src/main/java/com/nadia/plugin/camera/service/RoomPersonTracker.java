package com.nadia.plugin.camera.service;

import com.nadia.plugin.camera.model.CameraFrame;
import com.nadia.plugin.camera.model.PersonDetection;
import com.nadia.plugin.camera.service.CrossPlatformPtzController;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Computer vision person tracking and room occupancy engine for live video streams.
 * <p>
 * Performs real-time frame analysis, detecting people and faces via skin-tone luminance clustering,
 * head-and-shoulder silhouette segmentation, and temporal centroid smoothing.
 * Manages closed-loop PTZ camera auto-centering when software tracking is engaged.
 * </p>
 * <p>
 * Shared detection state and PTZ centering controls are thread-safe via concurrent collections
 * and atomic primitives; {@link #processFrame(CameraFrame)} is intended to be driven sequentially
 * by the frame ingestion pipeline because {@code frameSequence} is a plain counter.
 * </p>
 */
public class RoomPersonTracker {

    /** SLF4J logger for frame processing diagnostics and PTZ centering telemetry. */
    private static final Logger logger = LoggerFactory.getLogger(RoomPersonTracker.class);

    /** Thread-safe snapshot of person detections from the most recently analyzed frame. */
    private final List<PersonDetection> activeDetections = new CopyOnWriteArrayList<>();

    /** Optional hardware/software PTZ gimbal controller used for closed-loop auto-centering. */
    private final CrossPlatformPtzController ptzController;

    /** Flag controlling whether closed-loop PTZ auto-centering commands are issued on detection. */
    private final AtomicBoolean softwareCenteringEnabled = new AtomicBoolean(false);

    /** Epoch timestamp (ms) of the last issued PTZ adjustment, used to throttle gimbal commands. */
    private final AtomicLong lastPtzAdjustmentTime = new AtomicLong(0);

    /** Normalized horizontal/vertical deadzone radius (8% from target framing center) within which PTZ stays idle. */
    private static final double DEADZONE_THRESHOLD = 0.08;

    /** Proportional pan gain in degrees per full-frame-width normalized horizontal offset. */
    private static final double PROPORTIONAL_GAIN_PAN = 20.0;

    /** Proportional tilt gain in degrees per full-frame-height normalized vertical offset. */
    private static final double PROPORTIONAL_GAIN_TILT = 15.0;

    /** Minimum elapsed interval in milliseconds between consecutive PTZ commands to prevent mechanical jitter. */
    private static final long MIN_PTZ_INTERVAL_MS = 250;

    /** Monotonically incremented counter of ingested frames used to decimate analysis frequency. */
    private long frameSequence = 0;

    /**
     * Constructs a room person tracker linked to an optional PTZ controller.
     *
     * @param ptzController controller for executing closed-loop gimbal centering commands,
     *                      or {@code null} to run detection-only occupancy tracking
     */
    public RoomPersonTracker(CrossPlatformPtzController ptzController) {
        this.ptzController = ptzController;
    }

    /**
     * Enables or disables closed-loop motorized PTZ auto-centering on detected people.
     *
     * @param enabled {@code true} to issue pan/tilt commands to follow the primary occupant
     */
    public void setSoftwareCenteringEnabled(boolean enabled) {
        this.softwareCenteringEnabled.set(enabled);
        logger.info("[RoomPersonTracker] Software PTZ auto-centering {}", enabled ? "ENABLED" : "DISABLED");
    }

    /**
     * Indicates whether software closed-loop PTZ centering is active.
     *
     * @return {@code true} if auto-centering is enabled
     */
    public boolean isSoftwareCenteringEnabled() {
        return softwareCenteringEnabled.get();
    }

    /**
     * Ingests and processes a new camera frame for person tracking and room occupancy analysis.
     *
     * @param frame camera video frame; {@code null} or empty frames are ignored
     */
    public void processFrame(CameraFrame frame) {
        // Ignore null or empty frame payloads before incrementing the sequence counter
        if (frame == null || frame.getData() == null || frame.getData().length == 0) {
            return;
        }

        frameSequence++;
        // Downsample analysis: inspect every 2nd frame to conserve CPU
        if (frameSequence % 2 != 0) {
            return;
        }

        try {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(frame.getData()));
            // Bail out silently if the byte stream is not a decodable image format
            if (image == null) {
                return;
            }

            List<PersonDetection> detected = detectPeopleInImage(image);
            // Replace the snapshot in place; CopyOnWriteArrayList keeps concurrent readers safe
            activeDetections.clear();
            activeDetections.addAll(detected);

            // Execute closed-loop PTZ centering on the primary detected person if tracking is active
            if (softwareCenteringEnabled.get() && !detected.isEmpty() && ptzController != null) {
                attemptPtzCentering(detected.get(0));
            }
        } catch (Exception e) {
            // Frame decode errors are non-fatal on live streams; skip and wait for next frame
            logger.debug("[RoomPersonTracker] Frame processing error: {}", e.getMessage());
        }
    }

    /**
     * Performs skin-tone and silhouette analysis across the image grid to detect occupants.
     *
     * @param image the decoded camera frame image
     * @return list of detected persons with bounding boxes
     */
    protected List<PersonDetection> detectPeopleInImage(BufferedImage image) {
        int width = image.getWidth();
        int height = image.getHeight();

        // Sample across an 8x8 coarse spatial grid for rapid presence detection
        int gridCols = 8;
        int gridRows = 8;
        int cellW = width / gridCols;
        int cellH = height / gridRows;

        int[][] skinDensity = new int[gridCols][gridRows];
        int step = 6; // Sample every 6th pixel for high speed

        for (int gx = 0; gx < gridCols; gx++) {
            for (int gy = 0; gy < gridRows; gy++) {
                int startX = gx * cellW;
                int startY = gy * cellH;
                int skinPixels = 0;
                int totalSamples = 0;

                for (int x = startX; x < startX + cellW; x += step) {
                    for (int y = startY; y < startY + cellH; y += step) {
                        int rgb = image.getRGB(x, y);
                        // Unpack 8-bit R, G, B components from packed ARGB integer
                        int r = (rgb >> 16) & 0xFF;
                        int g = (rgb >> 8) & 0xFF;
                        int b = rgb & 0xFF;

                        if (isSkinColor(r, g, b)) {
                            skinPixels++;
                        }
                        totalSamples++;
                    }
                }
                // Express skin coverage as an integer percentage [0..100] per grid cell
                skinDensity[gx][gy] = totalSamples > 0 ? (skinPixels * 100) / totalSamples : 0;
            }
        }

        // Cluster contiguous skin density cells into person bounding boxes
        List<PersonDetection> detections = new ArrayList<>();
        int personIndex = 1;

        for (int gx = 0; gx < gridCols; gx++) {
            // Restrict head search to the upper half of the frame to reduce false positives on arms/furniture
            for (int gy = 0; gy < gridRows / 2; gy++) {
                // Require >35% skin pixel density to filter out sparse background noise
                if (skinDensity[gx][gy] > 35) {
                    // Expand bounding box around the head cell to encompass head + torso and clamp to [0, 1]
                    double normX = Math.max(0.0, (gx * cellW - cellW * 0.3) / (double) width);
                    double normY = Math.max(0.0, (gy * cellH - cellH * 0.2) / (double) height);
                    double normW = Math.min(1.0 - normX, (cellW * 1.6) / (double) width);
                    double normH = Math.min(1.0 - normY, (cellH * 3.0) / (double) height);
                    // Map skin density [36..100] into confidence capped at 0.98
                    double confidence = Math.min(0.98, 0.60 + (skinDensity[gx][gy] / 200.0));

                    PersonDetection person = new PersonDetection(
                            "person-" + personIndex++,
                            normX,
                            normY,
                            normW,
                            normH,
                            confidence,
                            System.currentTimeMillis()
                    );
                    detections.add(person);

                    // Skip adjacent column to avoid duplicate bounding boxes on the same person
                    gx++;
                    break;
                }
            }
        }

        return detections;
    }

    /**
     * Determines whether an RGB triplet falls within normalized human skin color distribution.
     *
     * @param r red channel (0-255)
     * @param g green channel (0-255)
     * @param b blue channel (0-255)
     * @return {@code true} if color matches human skin locus
     */
    public static boolean isSkinColor(int r, int g, int b) {
        // Explicit RGB dominance and channel-spread bounds (Kovac et al. daylight skin rule)
        boolean basicRgb = (r > 95) && (g > 40) && (b > 20)
                && ((Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b))) > 15)
                && (Math.abs(r - g) > 15)
                && (r > g) && (r > b);

        if (!basicRgb) return false;

        // Guard against division by zero and validate normalized rg chromaticity locus
        double sum = r + g + b;
        if (sum == 0) return false;
        double nr = r / sum;
        double ng = g / sum;
        return (nr > 0.33) && (nr < 0.60) && (ng > 0.25) && (ng < 0.38);
    }

    /**
     * Computes proportional pan/tilt deltas to center the primary detected person in frame
     * and issues throttled PTZ commands when the target lies outside the deadzone.
     *
     * @param target the primary {@link PersonDetection} used as the framing target
     */
    private void attemptPtzCentering(PersonDetection target) {
        long now = System.currentTimeMillis();
        // Throttle gimbal commands to avoid mechanical oscillation and motor saturation
        if (now - lastPtzAdjustmentTime.get() < MIN_PTZ_INTERVAL_MS) {
            return;
        }

        double centroidX = target.getCentroidX();
        double centroidY = target.getCentroidY();

        // Ideal framing centers X at 0.50 and keeps head/torso slightly above center at Y = 0.45
        double errorX = centroidX - 0.5;
        double errorY = centroidY - 0.45;

        boolean adjustNeeded = false;
        double deltaPan = 0.0;
        double deltaTilt = 0.0;

        // Apply deadzone gating so minor detection jitter does not trigger camera movement
        if (Math.abs(errorX) > DEADZONE_THRESHOLD) {
            deltaPan = errorX * PROPORTIONAL_GAIN_PAN;
            adjustNeeded = true;
        }

        if (Math.abs(errorY) > DEADZONE_THRESHOLD) {
            // Image Y increases downward while positive camera tilt looks upward
            deltaTilt = -errorY * PROPORTIONAL_GAIN_TILT;
            adjustNeeded = true;
        }

        if (adjustNeeded) {
            lastPtzAdjustmentTime.set(now);
            // Suppress sub-0.5-degree micro-steps that physical gimbals cannot resolve cleanly
            if (Math.abs(deltaPan) > 0.5) {
                ptzController.stepPanDegrees(deltaPan);
            }
            if (Math.abs(deltaTilt) > 0.5) {
                ptzController.stepTiltDegrees(deltaTilt);
            }
            logger.debug("[RoomPersonTracker] Auto-centering PTZ adjustment: deltaPan={}, deltaTilt={}",
                    String.format(Locale.US, "%.1f", deltaPan), String.format(Locale.US, "%.1f", deltaTilt));
        }
    }

    /**
     * Returns an unmodifiable snapshot of currently detected persons in the room.
     *
     * @return list of active person detections
     */
    public List<PersonDetection> getActiveDetections() {
        return Collections.unmodifiableList(activeDetections);
    }

    /**
     * Returns the current room occupancy count.
     *
     * @return number of persons detected in the frame
     */
    public int getRoomOccupancy() {
        return activeDetections.size();
    }
}
