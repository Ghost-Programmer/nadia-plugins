package com.nadia.plugin.factcheck;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import org.pf4j.Extension;

import java.util.List;

/**
 * PF4J {@link NadiaDiagnosticExtension} verifying Fact Check Tools client readiness and Google
 * Cloud API key configuration for the {@code factcheck-mcp} plugin.
 */
@Extension
public class FactCheckDiagnosticExtension implements NadiaDiagnosticExtension {

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(PluginDiagnosticProbe.of(
                "config_and_runtime",
                "FactCheck MCP: Client & Google API Key",
                PluginDiagnosticCategory.PLUGINS,
                "Verifies FactCheckClient readiness and Google Fact Check Tools API key",
                ctx -> {
                    boolean clientReady = FactCheckPlugin.getClient() != null;
                    String apiKey = ctx != null ? ctx.getProperty(FactCheckPlugin.PROP_API_KEY, "") : "";
                    boolean hasKey = apiKey != null && !apiKey.isBlank();
                    String details = "Client Initialized: " + clientReady
                            + "\nGoogle Fact Check API Key Configured: " + hasKey;
                    if (!clientReady) {
                        return PluginDiagnosticResult.failed("FactCheckClient is not initialized", details);
                    }
                    if (hasKey) {
                        return PluginDiagnosticResult.passed("FactCheck MCP client and API key ready", details);
                    }
                    return PluginDiagnosticResult.warning(
                            "Google Fact Check API key not configured",
                            details + "\nConfigure " + FactCheckPlugin.PROP_API_KEY + ".");
                }
        ));
    }
}
