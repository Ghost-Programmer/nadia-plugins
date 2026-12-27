package com.nadia.plugin.webhook;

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
 * PF4J {@link NadiaOmnichannelExtension} for generic outbound &amp; inbound HTTP Webhooks.
 */
@Extension
public class WebhookOmnichannelExtension implements NadiaOmnichannelExtension {

    private static final Logger logger = LoggerFactory.getLogger(WebhookOmnichannelExtension.class);
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    @Override
    public PluginOmnichannelDescriptor getChannelDescriptor(NadiaPluginContext context) {
        String url = context != null ? context.getProperty(WebhookIntegrationPlugin.PROP_OUTBOUND_URL, "/api/mobile/inbound") : "/api/mobile/inbound";
        return new PluginOmnichannelDescriptor(
                "webhook",
                "Custom Webhook",
                "🔗",
                url.isBlank() ? "/api/mobile/inbound" : url,
                "Generic JSON HTTP Webhook omnichannel adapter.",
                true
        );
    }

    @Override
    public boolean isConfigured(NadiaPluginContext context) {
        if (context == null) return false;
        String url = context.getProperty(WebhookIntegrationPlugin.PROP_OUTBOUND_URL, "");
        return url != null && url.startsWith("http");
    }

    @Override
    public boolean sendOutboundMessage(String targetOrChannel, String message, NadiaPluginContext context) {
        if (context == null || message == null || message.isBlank()) return false;
        String url = (targetOrChannel != null && targetOrChannel.startsWith("http"))
                ? targetOrChannel.trim()
                : context.getProperty(WebhookIntegrationPlugin.PROP_OUTBOUND_URL, "");
        if (!url.startsWith("http")) {
            logger.warn("[WebhookOmnichannel] Outbound webhook URL not configured.");
            return false;
        }
        try {
            String escaped = message.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
            String payload = "{\"source\":\"nadia\",\"message\":\"" + escaped + "\"}";
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(12))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload));
            String auth = context.getProperty(WebhookIntegrationPlugin.PROP_AUTH_HEADER, "");
            if (!auth.isBlank()) {
                builder.header("Authorization", auth.trim());
            }
            HttpResponse<String> resp = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            return resp.statusCode() >= 200 && resp.statusCode() < 300;
        } catch (Exception ex) {
            logger.warn("[WebhookOmnichannel] Failed to dispatch webhook: {}", ex.getMessage());
            return false;
        }
    }
}
