package com.nadia.plugin.webhook;

import com.nadia.app.annotation.NadiaTool;
import com.nadia.app.annotation.NadiaToolParam;
import com.nadia.app.plugin.api.NadiaToolExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaToolExtension} exposing {@code sendWebhookNotification} to Nadia agents.
 */
@Extension
public class WebhookTool implements NadiaToolExtension {

    private final WebhookOmnichannelExtension channel = new WebhookOmnichannelExtension();

    @NadiaTool(name = "sendWebhookNotification", description = "Dispatches a JSON webhook POST notification via the configured Custom Webhook plugin.")
    public String sendWebhookNotification(
            @NadiaToolParam(description = "Message text to include in the JSON webhook payload") String message,
            @NadiaToolParam(description = "Optional destination webhook URL override", required = false) String url) {
        boolean ok = channel.sendOutboundMessage(url, message, WebhookIntegrationPlugin.currentContext());
        return ok ? "{\"status\":\"OK\",\"channel\":\"webhook\"}"
                : "{\"status\":\"ERROR\",\"message\":\"Webhook outbound URL not configured or request failed.\"}";
    }
}
