package com.nadia.plugin.bambu;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code bambu-printer} plugin into {@code ~/.nadia/help/bambu-printer/}.
 */
@Extension
public class BambuPrinterHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Bambu Printer";
    }

    @Override
    public String getHelpSummary() {
        return "Bambu Lab 3D Printer Hub (MQTT telemetry, AMS, TLS chamber camera, 1-minute vision inspection, HMS fault analysis, and monitor UI) PF4J plugin for Nadia.";
    }

    @Override
    public String getHelpCategory() {
        return "Smart Home & Hardware";
    }
}
