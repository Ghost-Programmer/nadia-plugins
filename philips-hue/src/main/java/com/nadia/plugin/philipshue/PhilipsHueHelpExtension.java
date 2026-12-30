package com.nadia.plugin.philipshue;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code philips-hue} plugin into {@code ~/.nadia/help/philips-hue/}.
 */
@Extension
public class PhilipsHueHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Philips Hue";
    }

    @Override
    public String getHelpSummary() {
        return "Philips Hue Smart Lighting discovery, pairing, room/light control, visual alerts, and JavaFX control panel PF4J plugin for Nadia.";
    }

    @Override
    public String getHelpCategory() {
        return "Smart Home & Hardware";
    }
}
