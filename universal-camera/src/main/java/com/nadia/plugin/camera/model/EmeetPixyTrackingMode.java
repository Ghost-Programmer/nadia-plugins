package com.nadia.plugin.camera.model;

/**
 * Enumeration of supported tracking and privacy operational modes for the EMEET Pixy camera.
 * <p>
 * Controls both hardware-level motorized gimbal auto-tracking and host-side computer vision tracking.
 * </p>
 */
public enum EmeetPixyTrackingMode {

    /**
     * Camera tracking is turned off (idle motorized gimbal at current position).
     */
    OFF(0x00, "Tracking Disabled (Idle)"),

    /**
     * Hardware AI auto-tracking engaged using the EMEET Pixy's onboard dual-lens PDAF BlinkFocus sensor
     * and motorized 2-axis gimbal to physically follow speakers with zero host CPU load.
     */
    HARDWARE_AI(0x01, "Hardware AI Auto-Tracking"),

    /**
     * Host-side computer vision tracking analyzing video frames in real time to locate people in the room,
     * calculate bounding boxes, count occupants, and issue software-driven PTZ centering commands.
     */
    SOFTWARE_CV(0x01, "Software Computer Vision Tracking"),

    /**
     * Privacy mode engaged where the camera gimbal automatically tilts down and away to conceal the lenses.
     */
    PRIVACY(0x02, "Privacy Mode (Lens Concealed)");

    /** Single-byte command code sent in EMEET Pixy HID Report ID 0x09. */
    private final int hidCode;

    /** Human-readable description of this tracking or privacy mode. */
    private final String description;

    /**
     * Constructs an EMEET Pixy tracking mode with corresponding HID report byte and display label.
     *
     * @param hidCode     the reverse-engineered single-byte code sent to Report ID 0x09
     * @param description human-readable operational description
     */
    EmeetPixyTrackingMode(int hidCode, String description) {
        this.hidCode = hidCode;
        this.description = description;
    }

    /**
     * Returns the raw byte value used in the EMEET Pixy 32-byte HID command payload.
     *
     * @return byte value (0x00, 0x01, or 0x02)
     */
    public int getHidCode() {
        return hidCode;
    }

    /**
     * Returns the human-readable description of the tracking mode.
     *
     * @return display label
     */
    public String getDescription() {
        return description;
    }
}

