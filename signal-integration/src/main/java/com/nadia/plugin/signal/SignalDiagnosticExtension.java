package com.nadia.plugin.signal;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import org.pf4j.Extension;

import java.util.List;

/**
 * PF4J {@link NadiaDiagnosticExtension} verifying Signal REST bridge URL, sender number,
 * and default recipient configuration.
 */
@Extension
public class SignalDiagnosticExtension implements NadiaDiagnosticExtension {

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(PluginDiagnosticProbe.of(
                "configuration",
                "Signal: Bridge API & Sender Configuration",
                PluginDiagnosticCategory.EXTERNAL,
                "Verifies Signal REST API URL, registered sender number, and default recipient configuration.",
                this::probeConfiguration
        ));
    }

    private PluginDiagnosticResult probeConfiguration(NadiaPluginContext context) {
        if (context == null) {
            return PluginDiagnosticResult.warning("Plugin context not bound.");
        }
        String apiUrl = context.getProperty(SignalIntegrationPlugin.PROP_API_URL, "").trim();
        String sender = context.getProperty(SignalIntegrationPlugin.PROP_SENDER_NUMBER, "").trim();
        String recipient = context.getProperty(SignalIntegrationPlugin.PROP_DEFAULT_RECIPIENT, "").trim();
        boolean validUrl = apiUrl.startsWith("http://") || apiUrl.startsWith("https://");

        String details = "API URL Configured: " + !apiUrl.isEmpty()
                + "\nValid HTTP(S) URL: " + validUrl
                + "\nSender Number Configured: " + !sender.isEmpty()
                + "\nDefault Recipient Configured: " + !recipient.isEmpty();

        if (apiUrl.isEmpty() || sender.isEmpty()) {
            return PluginDiagnosticResult.warning(
                    "Signal bridge configuration incomplete",
                    details + "\nConfigure " + SignalIntegrationPlugin.PROP_API_URL
                            + " and " + SignalIntegrationPlugin.PROP_SENDER_NUMBER + " in Settings -> Properties.");
        }
        if (!validUrl) {
            return PluginDiagnosticResult.failed(
                    "Signal API URL must start with http:// or https://",
                    details);
        }
        return PluginDiagnosticResult.passed("Signal bridge configuration valid", details);
    }
}
