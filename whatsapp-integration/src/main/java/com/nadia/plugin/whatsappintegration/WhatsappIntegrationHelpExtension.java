package com.nadia.plugin.whatsappintegration;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code whatsapp-integration} plugin into {@code ~/.nadia/help/whatsapp-integration/}.
 */
@Extension
public class WhatsappIntegrationHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Whatsapp Integration";
    }

    @Override
    public String getHelpSummary() {
        return "WhatsApp Bridge / Cloud API Omnichannel Messaging PF4J plugin for Nadia.";
    }

    @Override
    public String getHelpCategory() {
        return "Messaging & Omnichannel";
    }
}
