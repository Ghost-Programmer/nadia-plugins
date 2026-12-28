package com.nadia.plugin.discord;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import org.pf4j.Extension;

import java.util.List;

/**
 * PF4J {@link NadiaDiagnosticExtension} verifying Discord webhook and channel label configuration.
 */
@Extension
public class DiscordDiagnosticExtension implements NadiaDiagnosticExtension {

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(PluginDiagnosticProbe.of(
                "configuration",
                "Discord: Webhook & Channel Configuration",
                PluginDiagnosticCategory.EXTERNAL,
                "Verifies Discord webhook URL and channel label configuration.",
                this::probeConfiguration
        ));
    }

    private PluginDiagnosticResult probeConfiguration(NadiaPluginContext context) {
        if (context == null) {
            return PluginDiagnosticResult.warning("Plugin context not bound.");
        }
        String webhookUrl = context.getProperty(DiscordIntegrationPlugin.PROP_WEBHOOK_URL, "").trim();
        String channelLabel = context.getProperty(DiscordIntegrationPlugin.PROP_CHANNEL_LABEL, "").trim();
        boolean validUrl = webhookUrl.startsWith("http://") || webhookUrl.startsWith("https://");

        String details = "Webhook URL Configured: " + !webhookUrl.isEmpty()
                + "\nValid HTTP(S) URL: " + validUrl
                + "\nChannel Label: " + (channelLabel.isEmpty() ? "(default)" : channelLabel);

        if (webhookUrl.isEmpty()) {
            return PluginDiagnosticResult.warning(
                    "Discord webhook URL is not configured",
                    details + "\nConfigure " + DiscordIntegrationPlugin.PROP_WEBHOOK_URL + " in Settings -> Properties.");
        }
        if (!validUrl) {
            return PluginDiagnosticResult.failed(
                    "Discord webhook URL must start with http:// or https://",
                    details);
        }
        return PluginDiagnosticResult.passed("Discord webhook configuration valid", details);
    }
}
