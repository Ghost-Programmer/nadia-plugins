package com.nadia.plugin.aviation;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import org.pf4j.Extension;

import java.util.List;

/**
 * PF4J {@link NadiaDiagnosticExtension} verifying FAA NOTAM credentials and military ADS-B client
 * readiness for the {@code aviation-notam-mcp} plugin.
 */
@Extension
public class AviationNotamDiagnosticExtension implements NadiaDiagnosticExtension {

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(PluginDiagnosticProbe.of(
                "config_and_runtime",
                "Aviation & NOTAM MCP: Client & Credentials",
                PluginDiagnosticCategory.PLUGINS,
                "Verifies AviationNotamClient readiness and FAA NOTAM API Portal credentials",
                ctx -> {
                    boolean clientReady = AviationNotamPlugin.getClient() != null;
                    String clientId = ctx != null ? ctx.getProperty(AviationNotamPlugin.PROP_NOTAM_CLIENT_ID, "") : "";
                    String clientSecret = ctx != null ? ctx.getProperty(AviationNotamPlugin.PROP_NOTAM_CLIENT_SECRET, "") : "";
                    boolean hasNotam = clientId != null && !clientId.isBlank()
                            && clientSecret != null && !clientSecret.isBlank();
                    String details = "Client Initialized: " + clientReady
                            + "\nFAA NOTAM Credentials Configured: " + hasNotam
                            + "\nMilitary ADS-B Feed: Keyless public endpoint available";
                    if (!clientReady) {
                        return PluginDiagnosticResult.failed("AviationNotamClient is not initialized", details);
                    }
                    if (hasNotam) {
                        return PluginDiagnosticResult.passed("Aviation & NOTAM MCP client and FAA credentials ready", details);
                    }
                    return PluginDiagnosticResult.warning(
                            "FAA NOTAM credentials unset (keyless military ADS-B still operational)",
                            details + "\nConfigure " + AviationNotamPlugin.PROP_NOTAM_CLIENT_ID + " and "
                                    + AviationNotamPlugin.PROP_NOTAM_CLIENT_SECRET + " for NOTAM searches.");
                }
        ));
    }
}
