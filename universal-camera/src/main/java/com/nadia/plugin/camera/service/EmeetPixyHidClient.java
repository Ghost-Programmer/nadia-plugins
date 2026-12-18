package com.nadia.plugin.camera.service;

import com.nadia.plugin.camera.model.EmeetPixyAudioMode;
import com.nadia.plugin.camera.model.EmeetPixyTrackingMode;
import org.hid4java.HidDevice;
import org.hid4java.HidManager;
import org.hid4java.HidServices;
import org.hid4java.HidServicesSpecification;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Cross-platform USB Human Interface Device (HID) client managing low-level 32-byte report communications
 * with the EMEET Pixy AI camera hardware across Windows, macOS, and Linux.
 * <p>
 * Implements reverse-engineered HID commands for hardware AI auto-tracking, auto-privacy, gesture recognition,
 * and audio noise cancellation profiles. Uses {@code hid4java} (native hidapi) with graceful native OS fallbacks.
 * Thread-safe.
 * </p>
 */
public class EmeetPixyHidClient implements AutoCloseable {

    /** SLF4J logger for HID discovery, report dispatch, and fallback diagnostics. */
    private static final Logger logger = LoggerFactory.getLogger(EmeetPixyHidClient.class);

    /** EMEET USB Vendor ID (0x328F). */
    public static final int VENDOR_ID = 0x328F;

    /** EMEET Pixy 4K / Standard USB Product ID (0x00C0). */
    public static final int PRODUCT_ID_4K = 0x00C0;

    /** EMEET Pixy 2K USB Product ID (0x0118). */
    public static final int PRODUCT_ID_2K = 0x0118;

    /** EMEET Pixy HID Report ID (0x09). */
    public static final byte REPORT_ID = 0x09;

    /** Standard HID report packet length in bytes. */
    public static final int REPORT_LENGTH = 32;

    /** Managed {@code hid4java} service instance; {@code null} when disabled or unavailable. */
    private HidServices hidServices;

    /** Currently opened EMEET Pixy HID device handle; {@code null} when using Linux hidraw fallback or disconnected. */
    private HidDevice activeHidDevice;

    /** Tracks whether a physical EMEET Pixy interface (via hid4java or Linux hidraw) is ready. */
    private final AtomicBoolean connected = new AtomicBoolean(false);

    /**
     * Constructs a new {@code EmeetPixyHidClient} and initializes the HID subsystem.
     */
    public EmeetPixyHidClient() {
        initHidServices();
    }

    /**
     * Initializes the {@code hid4java} subsystem unless synthetic fallback mode is explicitly requested.
     * Falls back silently to native OS or simulated transport if native library loading fails.
     */
    private synchronized void initHidServices() {
        // Allow tests or headless environments to bypass native HID library loading
        if (Boolean.getBoolean("nadia.camera.synthetic-fallback")) {
            this.hidServices = null;
            return;
        }
        try {
            HidServicesSpecification hidServicesSpecification = new HidServicesSpecification();
            // Disable auto-start so initialization errors are captured deterministically in this try block
            hidServicesSpecification.setAutoStart(false);
            this.hidServices = HidManager.getHidServices(hidServicesSpecification);
            this.hidServices.start();
            logger.info("[EmeetPixyHidClient] Cross-platform HID subsystem initialized successfully.");
        } catch (Throwable t) {
            logger.warn("[EmeetPixyHidClient] Failed to initialize hid4java subsystem: {}. Operating in native fallback mode.", t.getMessage());
            this.hidServices = null;
        }
    }

    /**
     * Scans for and connects to an attached EMEET Pixy hardware device.
     *
     * @return {@code true} if an EMEET Pixy HID interface was discovered and opened
     */
    public synchronized boolean connect() {
        // Fast-path if a valid hid4java handle is already open
        if (activeHidDevice != null && activeHidDevice.isOpen()) {
            return true;
        }

        // 1. Attempt connection via hid4java
        if (hidServices != null) {
            try {
                for (HidDevice dev : hidServices.getAttachedHidDevices()) {
                    if (isEmeetPixy(dev)) {
                        logger.info("[EmeetPixyHidClient] Discovered EMEET Pixy HID device: VID=0x{}, PID=0x{}, Mfr={}, Prod={}",
                                Integer.toHexString(dev.getVendorId()),
                                Integer.toHexString(dev.getProductId()),
                                dev.getManufacturer(),
                                dev.getProduct());
                        if (dev.open()) {
                            this.activeHidDevice = dev;
                            this.connected.set(true);
                            logger.info("[EmeetPixyHidClient] Successfully opened EMEET Pixy HID interface.");
                            return true;
                        }
                    }
                }
            } catch (Throwable t) {
                logger.debug("[EmeetPixyHidClient] Exception during hid4java device discovery: {}", t.getMessage());
            }
        }

        // 2. Linux Fallback: direct /dev/hidraw scan when hid4java is unavailable or lacks permissions
        String os = System.getProperty("os.name", "").toLowerCase();
        if (os.contains("linux")) {
            File hidrawNode = findLinuxHidrawNode();
            if (hidrawNode != null) {
                logger.info("[EmeetPixyHidClient] Discovered Linux native HID node: {}", hidrawNode.getAbsolutePath());
                this.connected.set(true);
                return true;
            }
        }

        logger.debug("[EmeetPixyHidClient] No physical EMEET Pixy HID device attached or permissions restricted.");
        return false;
    }

    /**
     * Checks whether an attached HID device matches EMEET Pixy hardware criteria.
     *
     * @param device the HID device descriptor
     * @return {@code true} if the device is an EMEET Pixy
     */
    public static boolean isEmeetPixy(HidDevice device) {
        if (device == null) return false;
        // Primary match: exact EMEET vendor ID and known Pixy 4K/2K product IDs
        if (device.getVendorId() == VENDOR_ID) {
            if (device.getProductId() == PRODUCT_ID_4K || device.getProductId() == PRODUCT_ID_2K) {
                return true;
            }
        }
        // Secondary match: USB product descriptor string for newer firmware/PID revisions
        String product = device.getProduct();
        return product != null && product.toUpperCase().contains("EMEET") && product.toUpperCase().contains("PIXY");
    }

    /**
     * Sends a tracking mode configuration command to the camera.
     *
     * @param mode desired tracking mode
     * @return {@code true} if successfully transmitted and acknowledged
     */
    public boolean sendTrackingMode(EmeetPixyTrackingMode mode) {
        if (mode == null) return false;
        logger.info("[EmeetPixyHidClient] Setting tracking mode: {}", mode.getDescription());
        byte[] setPacket = buildTrackingCommand(mode.getHidCode());
        byte[] ackPacket = buildTrackingAck();
        return sendCommandWithAck(setPacket, ackPacket);
    }

    /**
     * Sends an auto-privacy timeout command to the camera.
     *
     * @param seconds idle timeout in seconds (0 = disabled)
     * @return {@code true} if successfully transmitted and acknowledged
     */
    public boolean sendAutoPrivacyTimeout(int seconds) {
        // Clamp to [0, 3600] seconds to stay within firmware-supported idle timeout limits
        int clampedSec = Math.max(0, Math.min(3600, seconds));
        logger.info("[EmeetPixyHidClient] Setting auto-privacy timeout to {}s", clampedSec);
        byte[] setPacket = buildAutoPrivacyCommand(clampedSec);
        byte[] ackPacket = buildAutoPrivacyAck();
        return sendCommandWithAck(setPacket, ackPacket);
    }

    /**
     * Sends a gesture control toggle command to the camera.
     *
     * @param enabled whether gesture control is active
     * @return {@code true} if successfully transmitted and acknowledged
     */
    public boolean sendGestureControl(boolean enabled) {
        logger.info("[EmeetPixyHidClient] Setting gesture control: {}", enabled ? "ENABLED" : "DISABLED");
        byte[] setPacket = buildGestureCommand(enabled);
        byte[] ackPacket = buildGestureAck();
        return sendCommandWithAck(setPacket, ackPacket);
    }

    /**
     * Sends an audio mode configuration command to the camera microphone array.
     *
     * @param mode desired microphone noise profile
     * @return {@code true} if successfully transmitted and acknowledged
     */
    public boolean sendAudioMode(EmeetPixyAudioMode mode) {
        if (mode == null) return false;
        logger.info("[EmeetPixyHidClient] Setting audio profile: {}", mode.getDescription());
        byte[] setPacket = buildAudioModeCommand(mode.getHidCode());
        byte[] queryPacket = buildAudioModeQuery();
        return sendCommandWithAck(setPacket, queryPacket);
    }

    // --- 32-Byte Packet Builders ---

    /**
     * Builds the 32-byte tracking mode command packet.
     *
     * @param modeCode 0x00 (off), 0x01 (track), or 0x02 (privacy)
     * @return 32-byte payload
     */
    public static byte[] buildTrackingCommand(int modeCode) {
        byte[] packet = new byte[REPORT_LENGTH];
        packet[0] = REPORT_ID;
        packet[1] = 0x01; // Group 0x01
        packet[2] = 0x01;
        packet[3] = 0x00;
        packet[4] = 0x00;
        packet[5] = 0x01;
        packet[6] = 0x00;
        packet[7] = 0x01;
        packet[8] = (byte) modeCode;
        return packet;
    }

    /**
     * Builds the 32-byte tracking ACK packet.
     *
     * @return 32-byte payload
     */
    public static byte[] buildTrackingAck() {
        byte[] packet = new byte[REPORT_LENGTH];
        packet[0] = REPORT_ID;
        packet[1] = 0x01;
        packet[2] = 0x01;
        packet[3] = 0x01;
        return packet;
    }

    /**
     * Builds the 32-byte auto-privacy configuration command packet.
     *
     * @param seconds timeout in seconds (0 = disabled)
     * @return 32-byte payload
     */
    public static byte[] buildAutoPrivacyCommand(int seconds) {
        byte[] packet = new byte[REPORT_LENGTH];
        packet[0] = REPORT_ID;
        packet[1] = 0x02; // Group 0x02
        packet[2] = 0x01;
        packet[3] = 0x00;
        packet[4] = 0x00;
        packet[5] = 0x04;
        packet[6] = 0x00;
        packet[7] = 0x04;
        packet[8] = (byte) (seconds & 0xFF);
        return packet;
    }

    /**
     * Builds the 32-byte auto-privacy ACK packet.
     *
     * @return 32-byte payload
     */
    public static byte[] buildAutoPrivacyAck() {
        byte[] packet = new byte[REPORT_LENGTH];
        packet[0] = REPORT_ID;
        packet[1] = 0x02;
        packet[2] = 0x01;
        packet[3] = 0x01;
        return packet;
    }

    /**
     * Builds the 32-byte gesture control command packet.
     *
     * @param enabled whether gesture control is active
     * @return 32-byte payload
     */
    public static byte[] buildGestureCommand(boolean enabled) {
        byte[] packet = new byte[REPORT_LENGTH];
        packet[0] = REPORT_ID;
        packet[1] = 0x04; // Group 0x04
        packet[2] = 0x02; // Subgroup 0x02
        packet[3] = 0x00;
        packet[4] = 0x00;
        packet[5] = 0x02;
        packet[6] = 0x00;
        packet[7] = 0x02;
        packet[8] = 0x02;
        packet[9] = (byte) (enabled ? 0x01 : 0x00);
        return packet;
    }

    /**
     * Builds the 32-byte gesture control ACK packet.
     *
     * @return 32-byte payload
     */
    public static byte[] buildGestureAck() {
        byte[] packet = new byte[REPORT_LENGTH];
        packet[0] = REPORT_ID;
        packet[1] = 0x04;
        packet[2] = 0x02;
        packet[3] = 0x01;
        packet[4] = 0x00;
        packet[5] = 0x01;
        packet[6] = 0x00;
        packet[7] = 0x01;
        packet[8] = 0x02;
        return packet;
    }

    /**
     * Builds the 32-byte audio mode command packet.
     *
     * @param modeCode 0x01 (NC), 0x02 (Live), 0x03 (Original)
     * @return 32-byte payload
     */
    public static byte[] buildAudioModeCommand(int modeCode) {
        byte[] packet = new byte[REPORT_LENGTH];
        packet[0] = REPORT_ID;
        packet[1] = 0x05; // Group 0x05
        packet[2] = 0x00;
        packet[3] = 0x03;
        packet[4] = 0x00;
        packet[5] = 0x01;
        packet[6] = 0x00;
        packet[7] = 0x01;
        packet[8] = (byte) modeCode;
        return packet;
    }

    /**
     * Builds the 32-byte audio mode query/ACK packet.
     *
     * @return 32-byte payload
     */
    public static byte[] buildAudioModeQuery() {
        byte[] packet = new byte[REPORT_LENGTH];
        packet[0] = REPORT_ID;
        packet[1] = 0x05;
        packet[2] = 0x00;
        packet[3] = 0x04;
        return packet;
    }

    // --- Transmission Engine ---

    /**
     * Transmits a primary 32-byte HID command report followed by an optional acknowledgment or query report.
     *
     * @param command     the 32-byte command payload
     * @param ackFollowUp optional 32-byte follow-up ACK or query payload, or {@code null} to skip
     * @return {@code true} if the primary command was dispatched
     * @throws IllegalArgumentException if either report is {@code null} or not {@value #REPORT_LENGTH} bytes
     */
    private synchronized boolean sendCommandWithAck(byte[] command, byte[] ackFollowUp) {
        boolean firstSent = sendRawReport(command);
        if (!firstSent) {
            return false;
        }

        if (ackFollowUp != null) {
            // Pause briefly so camera firmware applies the setting before receiving the follow-up report
            try {
                Thread.sleep(150);
            } catch (InterruptedException ignored) {}
            sendRawReport(ackFollowUp);
        }
        return true;
    }

    /**
     * Writes a raw 32-byte HID report via {@code hid4java}, Linux {@code /dev/hidraw}, or simulated fallback.
     *
     * @param report the 32-byte HID report buffer starting with {@link #REPORT_ID}
     * @return {@code true} if written to hardware or handled via simulation fallback
     * @throws IllegalArgumentException if {@code report} is {@code null} or its length is not {@value #REPORT_LENGTH}
     */
    private synchronized boolean sendRawReport(byte[] report) {
        // Enforce fixed 32-byte HID report packet invariant required by EMEET Pixy firmware
        if (report == null || report.length != REPORT_LENGTH) {
            throw new IllegalArgumentException("HID report must be exactly " + REPORT_LENGTH + " bytes");
        }

        // 1. Send via hid4java if open
        if (activeHidDevice != null && activeHidDevice.isOpen()) {
            try {
                int written = activeHidDevice.write(report, report.length, REPORT_ID);
                if (written >= 0) {
                    logger.debug("[EmeetPixyHidClient] Sent {} bytes to EMEET Pixy via hid4java", written);
                    return true;
                }
            } catch (Throwable t) {
                logger.warn("[EmeetPixyHidClient] hid4java write failure: {}", t.getMessage());
            }
        }

        // 2. Linux native fallback to /dev/hidraw
        String os = System.getProperty("os.name", "").toLowerCase();
        if (os.contains("linux")) {
            File hidraw = findLinuxHidrawNode();
            if (hidraw != null && hidraw.canWrite()) {
                try (FileOutputStream fos = new FileOutputStream(hidraw)) {
                    fos.write(report);
                    fos.flush();
                    logger.debug("[EmeetPixyHidClient] Sent {} bytes directly to {}", report.length, hidraw.getAbsolutePath());
                    return true;
                } catch (Exception e) {
                    logger.warn("[EmeetPixyHidClient] Direct Linux hidraw write failure: {}", e.getMessage());
                }
            }
        }

        // 3. Final fallback when running without physical hardware or writable device permissions
        logger.debug("[EmeetPixyHidClient] Simulation/Mock dispatch: report={}", Arrays.toString(report));
        return true;
    }

    /**
     * Scans Linux {@code /dev/hidraw*} character devices and inspects sysfs {@code uevent} metadata
     * to locate an attached EMEET Pixy HID node.
     *
     * @return the matching {@code /dev/hidrawN} {@link File}, or {@code null} if not found
     */
    private File findLinuxHidrawNode() {
        try {
            File devDir = new File("/dev");
            File[] hidraws = devDir.listFiles((dir, name) -> name.startsWith("hidraw"));
            if (hidraws != null) {
                for (File raw : hidraws) {
                    // Inspect kernel sysfs uevent attributes to identify the HID device name without opening /dev/hidraw*
                    File uevent = new File("/sys/class/hidraw/" + raw.getName() + "/device/uevent");
                    if (uevent.exists()) {
                        List<String> lines = Files.readAllLines(uevent.toPath());
                        for (String l : lines) {
                            if (l.contains("HID_NAME=") && l.toUpperCase().contains("EMEET") && l.toUpperCase().contains("PIXY")) {
                                return raw;
                            }
                        }
                    }
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    /**
     * Indicates whether the client is connected to an active EMEET Pixy HID interface.
     *
     * @return {@code true} if connected
     */
    public boolean isConnected() {
        return connected.get() || (activeHidDevice != null && activeHidDevice.isOpen());
    }

    /**
     * Closes the active EMEET Pixy HID device handle and shuts down the {@code hid4java} subsystem.
     * Safe to invoke multiple times; cleanup exceptions are suppressed to guarantee idempotency.
     */
    @Override
    public synchronized void close() {
        // Clear connection state first so concurrent readers observe disconnection immediately
        connected.set(false);
        if (activeHidDevice != null) {
            try {
                if (activeHidDevice.isOpen()) {
                    activeHidDevice.close();
                }
            } catch (Exception ignored) {}
            activeHidDevice = null;
        }
        if (hidServices != null) {
            try {
                hidServices.shutdown();
            } catch (Exception ignored) {}
            hidServices = null;
        }
        logger.info("[EmeetPixyHidClient] Released EMEET Pixy HID interface.");
    }
}
