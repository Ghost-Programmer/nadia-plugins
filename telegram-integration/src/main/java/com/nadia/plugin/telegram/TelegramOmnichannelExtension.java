package com.nadia.plugin.telegram;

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
 * PF4J {@link NadiaOmnichannelExtension} for Telegram Bot API outbound &amp; omnichannel integration.
 */
@Extension
public class TelegramOmnichannelExtension implements NadiaOmnichannelExtension {

    private static final Logger logger = LoggerFactory.getLogger(TelegramOmnichannelExtension.class);
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    @Override
    public PluginOmnichannelDescriptor getChannelDescriptor(NadiaPluginContext context) {
        String chatId = context != null ? context.getProperty(TelegramIntegrationPlugin.PROP_CHAT_ID, "@nadia_os_bot") : "@nadia_os_bot";
        return new PluginOmnichannelDescriptor(
                "telegram",
                "Telegram Bot",
                "✈️",
                chatId.isBlank() ? "@nadia_os_bot" : chatId,
                "Telegram Bot API messaging & alert delivery plugin.",
                false
        );
    }

    @Override
    public boolean isConfigured(NadiaPluginContext context) {
        if (context == null) return false;
        String token = context.getProperty(TelegramIntegrationPlugin.PROP_BOT_TOKEN, "");
        return token != null && !token.isBlank();
    }

    @Override
    public boolean sendOutboundMessage(String targetOrChannel, String message, NadiaPluginContext context) {
        if (context == null || message == null || message.isBlank()) return false;
        String token = context.getProperty(TelegramIntegrationPlugin.PROP_BOT_TOKEN, "");
        String chatId = (targetOrChannel != null && !targetOrChannel.isBlank())
                ? targetOrChannel.trim()
                : context.getProperty(TelegramIntegrationPlugin.PROP_CHAT_ID, "");
        if (token.isBlank() || chatId.isBlank()) {
            logger.warn("[TelegramOmnichannel] Bot token or chat_id not configured.");
            return false;
        }
        try {
            String escapedText = message.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
            String payload = "{\"chat_id\":\"" + chatId.replace("\"", "") + "\",\"text\":\"" + escapedText + "\"}";
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create("https://api.telegram.org/bot" + token.trim() + "/sendMessage"))
                    .timeout(Duration.ofSeconds(12))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload))
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            return resp.statusCode() >= 200 && resp.statusCode() < 300;
        } catch (Exception ex) {
            logger.warn("[TelegramOmnichannel] Failed to send message: {}", ex.getMessage());
            return false;
        }
    }
}
