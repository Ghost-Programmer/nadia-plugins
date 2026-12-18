package com.nadia.plugin.camera.model;

/**
 * Enumeration of hardware audio noise cancellation and pickup modes supported by the EMEET Pixy microphone array.
 * <p>
 * Configured via the reverse-engineered 32-byte HID protocol command group 0x05.
 * </p>
 */
public enum EmeetPixyAudioMode {

    /**
     * AI-powered 3-microphone noise cancellation tuned for meeting room speech isolation.
     */
    NOISE_CANCELLATION(0x01, "AI Noise Cancellation"),

    /**
     * Live mode tuned for musical instruments, broad frequency dynamic range, and ambient capture.
     */
    LIVE(0x02, "Live Mode"),

    /**
     * Original sound profile with raw unprocessed microphone pickup.
     */
    ORIGINAL(0x03, "Original Sound");

    /** Single-byte protocol code transmitted in HID command group 0x05. */
    private final int hidCode;

    /** Human-readable display label describing the microphone profile. */
    private final String description;

    /**
     * Constructs an audio mode with the specified HID byte code and description.
     *
     * @param hidCode     the reverse-engineered single-byte code for HID command group 0x05
     * @param description human-readable display label
     */
    EmeetPixyAudioMode(int hidCode, String description) {
        this.hidCode = hidCode;
        this.description = description;
    }

    /**
     * Returns the raw byte value used in the EMEET Pixy HID report.
     *
     * @return byte value (0x01, 0x02, or 0x03)
     */
    public int getHidCode() {
        return hidCode;
    }

    /**
     * Returns the human-readable display label.
     *
     * @return audio mode description
     */
    public String getDescription() {
        return description;
    }
}
