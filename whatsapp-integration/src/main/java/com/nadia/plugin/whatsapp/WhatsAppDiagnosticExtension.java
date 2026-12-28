package com.nadia.plugin.whatsapp;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import org.pf4j.Extension;

import java.util.List;

/**
 * PF4J {@link NadiaDiagnosticExtension} verifying WhatsApp bridge URL, API token,
 * and default recipient configuration.
 */
@Extension
public class WhatsAppDiagnosticExtension implements NadiaDiagnosticExtension {

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(PluginDiagnosticProbe.of(
                "configuration",
                "WhatsApp: Bridge URL & Token Configuration",
                PluginDiagnosticCategory.EXTERNAL,
                "Verifies WhatsApp bridge endpoint URL, API token, and default recipient configuration.",
                this::probeConfiguration
        ));
    }

    private PluginDiagnosticResult probeConfiguration(NadiaPluginContext context) {
        if (context == null) {
            return PluginDiagnosticResult.warning("Plugin context not bound.");
        }
        String bridgeUrl = context.getProperty(WhatsAppIntegrationPlugin.PROP_BRIDGE_URL, "").trim();
        String apiToken = context.getProperty(WhatsAppIntegrationPlugin.PROP_API_TOKEN, "").trim();
        String recipient = context.getProperty(WhatsAppIntegrationPlugin.PROP_DEFAULT_RECIPIENT, "").trim();
        boolean validUrl = bridgeUrl.startsWith("http://") || bridgeUrl.startsWith("https://");

        String details = "Bridge URL Configured: " + !bridgeUrl.isEmpty()
                + "\nValid HTTP(S) URL: " + validUrl
                + "\nAPI Token Configured: " + !apiToken.isEmpty()
                + "\nDefault Recipient Configured: " + !recipient.isEmpty();

        if (bridgeUrl.isEmpty() || apiToken.isEmpty()) {
            return PluginDiagnosticResult.warning(
                    "WhatsApp bridge configuration incomplete",
                    details + "\nConfigure " + WhatsAppIntegrationPlugin.PROP_BRIDGE_URL
                            + " and " + WhatsAppIntegrationPlugin.PROP_API_TOKEN + " in Settings -> Properties.");
        }
        if (!validUrl) {
            return PluginDiagnosticResult.failed(
                    "WhatsApp bridge URL must start with http:// or https://",
                    details);
        }
        return PluginDiagnosticResult.passed("WhatsApp bridge configuration valid", details);
    }
}
