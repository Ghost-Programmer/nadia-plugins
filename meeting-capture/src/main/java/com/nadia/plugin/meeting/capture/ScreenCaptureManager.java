package com.nadia.plugin.meeting.capture;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Multi-screen monitor enumerator and targeted display screenshot capturer.
 */
public class ScreenCaptureManager {

    private static final Logger logger = LoggerFactory.getLogger(ScreenCaptureManager.class);

    public record MonitorInfo(
            int index,
            String deviceId,
            String label,
            int x,
            int y,
            int width,
            int height,
            boolean primary
    ) {
        public Rectangle toAwtBounds() {
            return new Rectangle(x, y, width, height);
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /**
     * Enumerates all attached physical displays with their virtual desktop coordinates.
     */
    public List<MonitorInfo> listMonitors() {
        List<MonitorInfo> out = new ArrayList<>();
        if (GraphicsEnvironment.isHeadless()) {
            out.add(new MonitorInfo(0, "headless-0", "Display 1 — 1920x1080 (Headless)", 0, 0, 1920, 1080, true));
            return out;
        }
        try {
            GraphicsEnvironment ge = GraphicsEnvironment.getLocalGraphicsEnvironment();
            GraphicsDevice defaultDev = ge.getDefaultScreenDevice();
            GraphicsDevice[] devices = ge.getScreenDevices();
            for (int i = 0; i < devices.length; i++) {
                GraphicsDevice dev = devices[i];
                GraphicsConfiguration gc = dev.getDefaultConfiguration();
                Rectangle b = gc.getBounds();
                boolean isPrimary = dev.equals(defaultDev);
                String label = "Display " + (i + 1) + " — " + b.width + "×" + b.height
                        + (isPrimary ? " (Primary)" : " (" + b.x + "," + b.y + ")");
                out.add(new MonitorInfo(i, dev.getIDstring(), label, b.x, b.y, b.width, b.height, isPrimary));
            }
        } catch (Exception ex) {
            logger.warn("[ScreenCaptureManager] Monitor enumeration failed: {}", ex.getMessage());
        }
        if (out.isEmpty()) {
            out.add(new MonitorInfo(0, "default", "Display 1 — Primary", 0, 0, 1920, 1080, true));
        }
        return out;
    }

    /**
     * Captures a live {@link BufferedImage} strictly from the selected monitor's virtual bounds.
     */
    public BufferedImage captureMonitorImage(MonitorInfo monitor) {
        if (GraphicsEnvironment.isHeadless() || monitor == null) return null;
        try {
            Robot robot = new Robot();
            return robot.createScreenCapture(monitor.toAwtBounds());
        } catch (Exception ex) {
            logger.warn("[ScreenCaptureManager] Failed to capture monitor {}: {}", monitor.label(), ex.getMessage());
            return null;
        }
    }

    /**
     * Captures a PNG slide snapshot from the selected monitor and writes it into {@code targetFile}.
     */
    public File captureMonitorToFile(MonitorInfo monitor, Path targetFile) {
        BufferedImage img = captureMonitorImage(monitor);
        if (img == null || targetFile == null) return null;
        try {
            Files.createDirectories(targetFile.getParent());
            File out = targetFile.toFile();
            ImageIO.write(img, "png", out);
            return out;
        } catch (Exception ex) {
            logger.warn("[ScreenCaptureManager] Failed saving slide screenshot: {}", ex.getMessage());
            return null;
        }
    }
}
