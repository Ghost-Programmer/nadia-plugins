package com.nadia.plugin.slack;

import com.nadia.app.plugin.api.NadiaOmnichannelExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginOmnichannelDescriptor;
import com.nadia.plugin.slack.client.SlackSocketClient;
import com.nadia.plugin.slack.config.SlackConfig;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaOmnichannelExtension} registering the existing {@code slack-integration}
 * plugin into Nadia's Omnichannel Gateway while preserving all existing Slack Socket Mode,
 * notification, diagnostic, and settings capabilities.
 */
@Extension
public class SlackOmnichannelExtension implements NadiaOmnichannelExtension {

    @Override
    public PluginOmnichannelDescriptor getChannelDescriptor(NadiaPluginContext context) {
        SlackConfig cfg = SlackRuntime.getInstance().loadCurrentConfig();
        String endpoint = (cfg != null && cfg.notificationChannel() != null && !cfg.notificationChannel().isBlank())
                ? cfg.notificationChannel()
                : "Slack Socket Mode";
        return new PluginOmnichannelDescriptor(
                "slack",
                "Slack Socket Mode",
                "💼",
                endpoint,
                "Slack Socket Mode Bot & Automated System Alerting plugin.",
                true
        );
    }

    @Override
    public boolean isConfigured(NadiaPluginContext context) {
        SlackConfig cfg = SlackRuntime.getInstance().loadCurrentConfig();
        return cfg != null && cfg.enabled()
                && cfg.botToken() != null && !cfg.botToken().isBlank();
    }

    @Override
    public boolean sendOutboundMessage(String targetOrChannel, String message, NadiaPluginContext context) {
        SlackSocketClient client = SlackRuntime.getInstance().getSocketClient();
        if (client == null || message == null || message.isBlank()) {
            return false;
        }
        String result = client.sendNotification(message, targetOrChannel);
        return result != null && !result.contains("\"ERROR\"");
    }
}
