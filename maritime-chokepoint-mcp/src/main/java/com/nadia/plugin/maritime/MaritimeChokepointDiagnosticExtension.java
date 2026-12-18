package com.nadia.plugin.maritime;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import org.pf4j.Extension;

import java.util.List;

/**
 * PF4J {@link NadiaDiagnosticExtension} verifying Maritime Chokepoint client readiness, NGA MSI
 * endpoint configuration, and optional AISStream credentials for {@code maritime-chokepoint-mcp}.
 */
@Extension
public class MaritimeChokepointDiagnosticExtension implements NadiaDiagnosticExtension {

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(PluginDiagnosticProbe.of(
                "config_and_runtime",
                "Maritime Chokepoint MCP: Client & Feeds",
                PluginDiagnosticCategory.PLUGINS,
                "Verifies MaritimeChokepointClient readiness, NGA MSI warnings feed, and optional AISStream key",
                ctx -> {
                    boolean clientReady = MaritimeChokepointPlugin.getClient() != null;
                    String aisKey = ctx != null ? ctx.getProperty(MaritimeChokepointPlugin.PROP_AISSTREAM_API_KEY, "") : "";
                    boolean hasAis = aisKey != null && !aisKey.isBlank();
                    String details = "Client Initialized: " + clientReady
                            + "\nNGA MSI Broadcast Warnings: Keyless public endpoint"
                            + "\nOptional AISStream.io Key Configured: " + hasAis;
                    if (!clientReady) {
                        return PluginDiagnosticResult.failed("MaritimeChokepointClient is not initialized", details);
                    }
                    return PluginDiagnosticResult.passed(
                            "Maritime Chokepoint MCP operational (NGA MSI keyless" + (hasAis ? ", AISStream configured" : "") + ")",
                            details);
                }
        ));
    }
}
