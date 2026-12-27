package com.nadia.plugin.discord;

import com.nadia.app.plugin.api.NadiaOmnichannelExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginOmnichannelDescriptor;
import org.pf4j.Extension;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * PF4J {@link NadiaOmnichannelExtension} for Discord Webhook / Gateway messaging.
 */
@Extension
public class DiscordOmnichannelExtension implements NadiaOmnichannelExtension {

    private static final Logger logger = LoggerFactory.getLogger(DiscordOmnichannelExtension.class);
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    @Override
    public PluginOmnichannelDescriptor getChannelDescriptor(NadiaPluginContext context) {
        String label = context != null ? context.getProperty(DiscordIntegrationPlugin.PROP_CHANNEL_LABEL, "Guild #nadia-ops") : "Guild #nadia-ops";
        return new PluginOmnichannelDescriptor(
                "discord",
                "Discord Gateway",
                "🎮",
                label.isBlank() ? "Guild #nadia-ops" : label,
                "Discord Webhook & Bot messaging plugin.",
                false
        );
    }

    @Override
    public boolean isConfigured(NadiaPluginContext context) {
        if (context == null) return false;
        String url = context.getProperty(DiscordIntegrationPlugin.PROP_WEBHOOK_URL, "");
        return url != null && url.startsWith("http");
    }

    @Override
    public boolean sendOutboundMessage(String targetOrChannel, String message, NadiaPluginContext context) {
        if (context == null || message == null || message.isBlank()) return false;
        String url = (targetOrChannel != null && targetOrChannel.startsWith("http"))
                ? targetOrChannel.trim()
                : context.getProperty(DiscordIntegrationPlugin.PROP_WEBHOOK_URL, "");
        if (url.isBlank() || !url.startsWith("http")) {
            logger.warn("[DiscordOmnichannel] Webhook URL not configured.");
            return false;
        }
        try {
            String escaped = message.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
            String payload = "{\"content\":\"" + escaped + "\"}";
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(12))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload))
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            return resp.statusCode() >= 200 && resp.statusCode() < 300;
        } catch (Exception ex) {
            logger.warn("[DiscordOmnichannel] Failed to send Discord message: {}", ex.getMessage());
            return false;
        }
    }
}
