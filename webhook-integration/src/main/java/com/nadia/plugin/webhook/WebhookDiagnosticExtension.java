package com.nadia.plugin.webhook;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import org.pf4j.Extension;

import java.util.List;

/**
 * PF4J {@link NadiaDiagnosticExtension} verifying Webhook outbound endpoint URL and optional auth header configuration.
 */
@Extension
public class WebhookDiagnosticExtension implements NadiaDiagnosticExtension {

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(PluginDiagnosticProbe.of(
                "configuration",
                "Webhook: Outbound URL & Auth Configuration",
                PluginDiagnosticCategory.EXTERNAL,
                "Verifies outbound webhook target URL and optional Authorization header configuration.",
                this::probeConfiguration
        ));
    }

    private PluginDiagnosticResult probeConfiguration(NadiaPluginContext context) {
        if (context == null) {
            return PluginDiagnosticResult.warning("Plugin context not bound.");
        }
        String outboundUrl = context.getProperty(WebhookIntegrationPlugin.PROP_OUTBOUND_URL, "").trim();
        String authHeader = context.getProperty(WebhookIntegrationPlugin.PROP_AUTH_HEADER, "").trim();
        boolean validUrl = outboundUrl.startsWith("http://") || outboundUrl.startsWith("https://");

        String details = "Outbound URL Configured: " + !outboundUrl.isEmpty()
                + "\nValid HTTP(S) URL: " + validUrl
                + "\nAuth Header Configured: " + !authHeader.isEmpty();

        if (outboundUrl.isEmpty()) {
            return PluginDiagnosticResult.warning(
                    "Webhook outbound URL is not configured",
                    details + "\nConfigure " + WebhookIntegrationPlugin.PROP_OUTBOUND_URL + " in Settings -> Properties.");
        }
        if (!validUrl) {
            return PluginDiagnosticResult.failed(
                    "Webhook outbound URL must start with http:// or https://",
                    details);
        }
        return PluginDiagnosticResult.passed("Webhook outbound configuration valid", details);
    }
}
