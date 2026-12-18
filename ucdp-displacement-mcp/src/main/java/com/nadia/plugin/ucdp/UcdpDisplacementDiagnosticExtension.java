package com.nadia.plugin.ucdp;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import org.pf4j.Extension;

import java.util.List;

/**
 * PF4J {@link NadiaDiagnosticExtension} verifying UCDP GED &amp; UNHCR Displacement client
 * readiness for the {@code ucdp-displacement-mcp} plugin.
 */
@Extension
public class UcdpDisplacementDiagnosticExtension implements NadiaDiagnosticExtension {

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(PluginDiagnosticProbe.of(
                "config_and_runtime",
                "UCDP & UNHCR Displacement MCP: Client & Feeds",
                PluginDiagnosticCategory.PLUGINS,
                "Verifies UcdpDisplacementClient readiness, keyless UNHCR feed, and optional UCDP access token",
                ctx -> {
                    boolean clientReady = UcdpDisplacementPlugin.getClient() != null;
                    String token = ctx != null ? ctx.getProperty(UcdpDisplacementPlugin.PROP_UCDP_TOKEN, "") : "";
                    boolean hasToken = token != null && !token.isBlank();
                    String details = "Client Initialized: " + clientReady
                            + "\nUNHCR Refugee API: Keyless public endpoint"
                            + "\nOptional UCDP Access Token Configured: " + hasToken;
                    if (!clientReady) {
                        return PluginDiagnosticResult.failed("UcdpDisplacementClient is not initialized", details);
                    }
                    return PluginDiagnosticResult.passed(
                            "UCDP & UNHCR Displacement MCP operational" + (hasToken ? " (UCDP token configured)" : " (keyless mode)"),
                            details);
                }
        ));
    }
}
