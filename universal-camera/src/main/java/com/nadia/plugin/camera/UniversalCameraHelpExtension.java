package com.nadia.plugin.camera;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code universal-camera} plugin into {@code ~/.nadia/help/universal-camera/}.
 */
@Extension
public class UniversalCameraHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Universal Camera";
    }

    @Override
    public String getHelpSummary() {
        return "Universal Camera (USB/ONVIF/RTSP/MJPEG/HTTP) and Emeet Pixy 4K PTZ / OpenCV Room Person Tracker PF4J plugin for Nadia.";
    }

    @Override
    public String getHelpCategory() {
        return "Smart Home & Hardware";
    }
}
