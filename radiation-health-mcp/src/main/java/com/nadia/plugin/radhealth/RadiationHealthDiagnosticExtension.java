package com.nadia.plugin.radhealth;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import org.pf4j.Extension;

import java.util.List;

/**
 * PF4J {@link NadiaDiagnosticExtension} verifying Safecast &amp; WHO DON client readiness for the
 * {@code radiation-health-mcp} plugin.
 */
@Extension
public class RadiationHealthDiagnosticExtension implements NadiaDiagnosticExtension {

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(PluginDiagnosticProbe.of(
                "config_and_runtime",
                "Radiation & Health MCP: Client & Endpoints",
                PluginDiagnosticCategory.PLUGINS,
                "Verifies RadiationHealthClient readiness and Safecast/WHO DON endpoint configuration",
                ctx -> {
                    boolean clientReady = RadiationHealthPlugin.getClient() != null;
                    String safecastUrl = ctx != null ? ctx.getProperty(RadiationHealthPlugin.PROP_SAFECAST_API_URL, "") : "";
                    String whoUrl = ctx != null ? ctx.getProperty(RadiationHealthPlugin.PROP_WHO_DON_API_URL, "") : "";
                    String details = "Client Initialized: " + clientReady
                            + "\nSafecast URL: " + (safecastUrl != null && !safecastUrl.isBlank() ? safecastUrl : "(default keyless Safecast API)")
                            + "\nWHO DON URL: " + (whoUrl != null && !whoUrl.isBlank() ? whoUrl : "(default keyless WHO DON API)");
                    if (!clientReady) {
                        return PluginDiagnosticResult.failed("RadiationHealthClient is not initialized", details);
                    }
                    return PluginDiagnosticResult.passed("Radiation & Health MCP client operational (keyless)", details);
                }
        ));
    }
}
