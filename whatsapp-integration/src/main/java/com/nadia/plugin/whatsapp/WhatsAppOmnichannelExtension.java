package com.nadia.plugin.whatsapp;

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
 * PF4J {@link NadiaOmnichannelExtension} for WhatsApp Bridge / Cloud API messaging.
 */
@Extension
public class WhatsAppOmnichannelExtension implements NadiaOmnichannelExtension {

    private static final Logger logger = LoggerFactory.getLogger(WhatsAppOmnichannelExtension.class);
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    @Override
    public PluginOmnichannelDescriptor getChannelDescriptor(NadiaPluginContext context) {
        String url = context != null ? context.getProperty(WhatsAppIntegrationPlugin.PROP_BRIDGE_URL, "wa-bridge://localhost:8090") : "wa-bridge://localhost:8090";
        return new PluginOmnichannelDescriptor(
                "whatsapp",
                "WhatsApp Bridge",
                "📱",
                url.isBlank() ? "wa-bridge://localhost:8090" : url,
                "WhatsApp Cloud API & local bridge omnichannel adapter.",
                false
        );
    }

    @Override
    public boolean isConfigured(NadiaPluginContext context) {
        if (context == null) return false;
        String url = context.getProperty(WhatsAppIntegrationPlugin.PROP_BRIDGE_URL, "");
        return url != null && url.startsWith("http");
    }

    @Override
    public boolean sendOutboundMessage(String targetOrChannel, String message, NadiaPluginContext context) {
        if (context == null || message == null || message.isBlank()) return false;
        String url = context.getProperty(WhatsAppIntegrationPlugin.PROP_BRIDGE_URL, "");
        String token = context.getProperty(WhatsAppIntegrationPlugin.PROP_API_TOKEN, "");
        String recipient = (targetOrChannel != null && !targetOrChannel.isBlank())
                ? targetOrChannel.trim()
                : context.getProperty(WhatsAppIntegrationPlugin.PROP_DEFAULT_RECIPIENT, "");
        if (!url.startsWith("http") || recipient.isBlank()) {
            logger.warn("[WhatsAppOmnichannel] Bridge URL or recipient not configured.");
            return false;
        }
        try {
            String escaped = message.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
            String payload = "{\"to\":\"" + recipient.replace("\"", "") + "\",\"text\":\"" + escaped + "\"}";
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(12))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload));
            if (!token.isBlank()) {
                builder.header("Authorization", "Bearer " + token.trim());
            }
            HttpResponse<String> resp = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            return resp.statusCode() >= 200 && resp.statusCode() < 300;
        } catch (Exception ex) {
            logger.warn("[WhatsAppOmnichannel] Failed to send WhatsApp message: {}", ex.getMessage());
            return false;
        }
    }
}
