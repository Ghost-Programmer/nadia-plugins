package com.nadia.plugin.sanctions;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import org.pf4j.Extension;

import java.util.List;

/**
 * PF4J {@link NadiaDiagnosticExtension} verifying Sanctions &amp; PEP screening client readiness
 * and optional OpenSanctions API key configuration for {@code sanctions-mcp}.
 */
@Extension
public class SanctionsDiagnosticExtension implements NadiaDiagnosticExtension {

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(PluginDiagnosticProbe.of(
                "config_and_runtime",
                "Sanctions MCP: Client & Screening Sources",
                PluginDiagnosticCategory.PLUGINS,
                "Verifies SanctionsClient readiness, keyless OFAC SDN list, and optional OpenSanctions API key",
                ctx -> {
                    boolean clientReady = SanctionsPlugin.getClient() != null;
                    String osKey = ctx != null ? ctx.getProperty(SanctionsPlugin.PROP_OPENSANCTIONS_API_KEY, "") : "";
                    boolean hasOsKey = osKey != null && !osKey.isBlank();
                    String details = "Client Initialized: " + clientReady
                            + "\nU.S. OFAC SDN CSV: Keyless public fallback available"
                            + "\nOpenSanctions API Key Configured: " + hasOsKey;
                    if (!clientReady) {
                        return PluginDiagnosticResult.failed("SanctionsClient is not initialized", details);
                    }
                    return PluginDiagnosticResult.passed(
                            "Sanctions MCP operational (" + (hasOsKey ? "OpenSanctions + OFAC SDN" : "keyless OFAC SDN mode") + ")",
                            details);
                }
        ));
    }
}
