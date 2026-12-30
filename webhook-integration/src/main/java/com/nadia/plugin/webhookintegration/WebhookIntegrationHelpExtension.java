package com.nadia.plugin.webhookintegration;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code webhook-integration} plugin into {@code ~/.nadia/help/webhook-integration/}.
 */
@Extension
public class WebhookIntegrationHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Webhook Integration";
    }

    @Override
    public String getHelpSummary() {
        return "Generic HTTP Webhook Omnichannel Messaging & Notification PF4J plugin for Nadia.";
    }

    @Override
    public String getHelpCategory() {
        return "Messaging & Omnichannel";
    }
}
