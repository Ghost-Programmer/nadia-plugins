package com.nadia.plugin.cisa;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import org.pf4j.Extension;

import java.util.List;

/**
 * PF4J {@link NadiaDiagnosticExtension} verifying CISA KEV &amp; Advisories runtime and feed
 * endpoint configuration for the {@code cisa-kev-mcp} plugin.
 */
@Extension
public class CisaKevDiagnosticExtension implements NadiaDiagnosticExtension {

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(PluginDiagnosticProbe.of(
                "config_and_runtime",
                "CISA KEV MCP: Runtime & Feed Configuration",
                PluginDiagnosticCategory.PLUGINS,
                "Verifies CisaKevRuntime client readiness and CISA KEV/Advisories feed configuration",
                ctx -> {
                    boolean clientReady = CisaKevRuntime.getInstance().getClient() != null;
                    String kevUrl = ctx != null ? ctx.getProperty(CisaKevPlugin.PROP_KEV_URL, "") : "";
                    String advUrl = ctx != null ? ctx.getProperty(CisaKevPlugin.PROP_ADVISORIES_FEED_URL, "") : "";
                    String details = "Client Initialized: " + clientReady
                            + "\nKEV Feed Override: " + (kevUrl != null && !kevUrl.isBlank() ? kevUrl : "(default public CISA feed)")
                            + "\nAdvisories Feed Override: " + (advUrl != null && !advUrl.isBlank() ? advUrl : "(default public CISA feed)");
                    if (!clientReady) {
                        return PluginDiagnosticResult.failed("CISA KEV client is not initialized", details);
                    }
                    return PluginDiagnosticResult.passed("CISA KEV & Advisories MCP client operational (keyless)", details);
                }
        ));
    }
}
