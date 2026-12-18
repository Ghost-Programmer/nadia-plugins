package com.nadia.plugin.polymarket;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import org.pf4j.Extension;

import java.util.List;

/**
 * PF4J {@link NadiaDiagnosticExtension} verifying Polymarket &amp; Metaculus client readiness for
 * the {@code polymarket-mcp} plugin.
 */
@Extension
public class PolymarketDiagnosticExtension implements NadiaDiagnosticExtension {

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(PluginDiagnosticProbe.of(
                "config_and_runtime",
                "Polymarket & Metaculus MCP: Client & Endpoints",
                PluginDiagnosticCategory.PLUGINS,
                "Verifies PolymarketClient readiness and Polymarket/Metaculus API configuration",
                ctx -> {
                    boolean clientReady = PolymarketPlugin.getClient() != null;
                    String polyUrl = ctx != null ? ctx.getProperty(PolymarketPlugin.PROP_POLYMARKET_API_URL, "") : "";
                    String metaUrl = ctx != null ? ctx.getProperty(PolymarketPlugin.PROP_METACULUS_API_URL, "") : "";
                    String details = "Client Initialized: " + clientReady
                            + "\nPolymarket URL: " + (polyUrl != null && !polyUrl.isBlank() ? polyUrl : "(default keyless Gamma API)")
                            + "\nMetaculus URL: " + (metaUrl != null && !metaUrl.isBlank() ? metaUrl : "(default keyless API)");
                    if (!clientReady) {
                        return PluginDiagnosticResult.failed("PolymarketClient is not initialized", details);
                    }
                    return PluginDiagnosticResult.passed("Polymarket & Metaculus MCP client operational (keyless)", details);
                }
        ));
    }
}
