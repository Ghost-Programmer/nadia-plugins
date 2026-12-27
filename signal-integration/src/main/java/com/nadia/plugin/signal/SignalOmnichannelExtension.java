package com.nadia.plugin.signal;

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
 * PF4J {@link NadiaOmnichannelExtension} for Signal CLI REST API messaging.
 */
@Extension
public class SignalOmnichannelExtension implements NadiaOmnichannelExtension {

    private static final Logger logger = LoggerFactory.getLogger(SignalOmnichannelExtension.class);
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    @Override
    public PluginOmnichannelDescriptor getChannelDescriptor(NadiaPluginContext context) {
        String api = context != null ? context.getProperty(SignalIntegrationPlugin.PROP_API_URL, "http://localhost:8081") : "http://localhost:8081";
        return new PluginOmnichannelDescriptor(
                "signal",
                "Signal CLI",
                "🔒",
                api.isBlank() ? "http://localhost:8081" : api,
                "End-to-end encrypted Signal CLI REST API omnichannel adapter.",
                false
        );
    }

    @Override
    public boolean isConfigured(NadiaPluginContext context) {
        if (context == null) return false;
        String api = context.getProperty(SignalIntegrationPlugin.PROP_API_URL, "");
        String sender = context.getProperty(SignalIntegrationPlugin.PROP_SENDER_NUMBER, "");
        return api.startsWith("http") && !sender.isBlank();
    }

    @Override
    public boolean sendOutboundMessage(String targetOrChannel, String message, NadiaPluginContext context) {
        if (context == null || message == null || message.isBlank()) return false;
        String api = context.getProperty(SignalIntegrationPlugin.PROP_API_URL, "");
        String sender = context.getProperty(SignalIntegrationPlugin.PROP_SENDER_NUMBER, "");
        String recipient = (targetOrChannel != null && !targetOrChannel.isBlank())
                ? targetOrChannel.trim()
                : context.getProperty(SignalIntegrationPlugin.PROP_DEFAULT_RECIPIENT, "");
        if (!api.startsWith("http") || sender.isBlank() || recipient.isBlank()) {
            logger.warn("[SignalOmnichannel] API URL, sender number, or recipient not configured.");
            return false;
        }
        try {
            String base = api.endsWith("/") ? api.substring(0, api.length() - 1) : api;
            String escaped = message.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
            String payload = "{\"message\":\"" + escaped + "\",\"number\":\"" + sender.replace("\"", "")
                    + "\",\"recipients\":[\"" + recipient.replace("\"", "") + "\"]}";
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(base + "/v2/send"))
                    .timeout(Duration.ofSeconds(12))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload))
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            return resp.statusCode() >= 200 && resp.statusCode() < 300;
        } catch (Exception ex) {
            logger.warn("[SignalOmnichannel] Failed to send Signal message: {}", ex.getMessage());
            return false;
        }
    }
}
