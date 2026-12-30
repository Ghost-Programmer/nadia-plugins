package com.nadia.plugin.signalintegration;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code signal-integration} plugin into {@code ~/.nadia/help/signal-integration/}.
 */
@Extension
public class SignalIntegrationHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Signal Integration";
    }

    @Override
    public String getHelpSummary() {
        return "Signal CLI REST API Omnichannel Messaging PF4J plugin for Nadia.";
    }

    @Override
    public String getHelpCategory() {
        return "Messaging & Omnichannel";
    }
}
