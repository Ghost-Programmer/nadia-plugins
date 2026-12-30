package com.nadia.plugin.discordintegration;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code discord-integration} plugin into {@code ~/.nadia/help/discord-integration/}.
 */
@Extension
public class DiscordIntegrationHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Discord Integration";
    }

    @Override
    public String getHelpSummary() {
        return "Discord Webhook & Gateway Omnichannel Messaging PF4J plugin for Nadia.";
    }

    @Override
    public String getHelpCategory() {
        return "Messaging & Omnichannel";
    }
}
