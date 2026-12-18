package com.nadia.plugin.gdelt;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import org.pf4j.Extension;

import java.util.List;

/**
 * PF4J {@link NadiaDiagnosticExtension} verifying GDELT DOC/GEO 2.0 runtime and endpoint
 * configuration for the {@code gdelt-mcp} plugin.
 */
@Extension
public class GdeltDiagnosticExtension implements NadiaDiagnosticExtension {

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(PluginDiagnosticProbe.of(
                "config_and_runtime",
                "GDELT MCP: Runtime & Endpoints",
                PluginDiagnosticCategory.PLUGINS,
                "Verifies GdeltRuntime client readiness and DOC/GEO 2.0 endpoint configuration",
                ctx -> {
                    boolean clientReady = GdeltRuntime.getInstance().getClient() != null;
                    String docUrl = ctx != null ? ctx.getProperty(GdeltPlugin.PROP_DOC_API_URL, "") : "";
                    String geoUrl = ctx != null ? ctx.getProperty(GdeltPlugin.PROP_GEO_API_URL, "") : "";
                    String details = "Client Initialized: " + clientReady
                            + "\nDOC 2.0 Override: " + (docUrl != null && !docUrl.isBlank() ? docUrl : "(default public GDELT DOC 2.0)")
                            + "\nGEO 2.0 Override: " + (geoUrl != null && !geoUrl.isBlank() ? geoUrl : "(default public GDELT GEO 2.0)");
                    if (!clientReady) {
                        return PluginDiagnosticResult.failed("GDELT client is not initialized", details);
                    }
                    return PluginDiagnosticResult.passed("GDELT 2.0 MCP client operational (keyless)", details);
                }
        ));
    }
}
