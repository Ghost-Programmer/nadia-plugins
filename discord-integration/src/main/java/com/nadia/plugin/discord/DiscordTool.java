package com.nadia.plugin.discord;

import com.nadia.app.annotation.NadiaTool;
import com.nadia.app.annotation.NadiaToolParam;
import com.nadia.app.plugin.api.NadiaToolExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaToolExtension} exposing {@code sendDiscordMessage} to Nadia agents.
 */
@Extension
public class DiscordTool implements NadiaToolExtension {

    private final DiscordOmnichannelExtension channel = new DiscordOmnichannelExtension();

    @NadiaTool(name = "sendDiscordMessage", description = "Sends a message to a Discord channel via the configured Discord Webhook plugin.")
    public String sendDiscordMessage(
            @NadiaToolParam(description = "Message content to post to Discord") String message,
            @NadiaToolParam(description = "Optional Discord webhook URL override", required = false) String webhookUrl) {
        boolean ok = channel.sendOutboundMessage(webhookUrl, message, DiscordIntegrationPlugin.currentContext());
        return ok ? "{\"status\":\"OK\",\"channel\":\"discord\"}"
                : "{\"status\":\"ERROR\",\"message\":\"Discord webhook URL not configured or request failed.\"}";
    }
}
