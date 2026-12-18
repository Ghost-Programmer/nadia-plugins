package com.nadia.plugin.firms;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import org.pf4j.Extension;

import java.util.List;

/**
 * PF4J {@link NadiaDiagnosticExtension} verifying NASA FIRMS &amp; EONET client readiness and
 * FIRMS MAP_KEY configuration for {@code nasa-firms-mcp}.
 */
@Extension
public class NasaFirmsDiagnosticExtension implements NadiaDiagnosticExtension {

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(PluginDiagnosticProbe.of(
                "config_and_runtime",
                "NASA FIRMS & EONET MCP: Client & MAP_KEY",
                PluginDiagnosticCategory.PLUGINS,
                "Verifies NasaFirmsClient readiness and NASA FIRMS MAP_KEY configuration",
                ctx -> {
                    boolean clientReady = NasaFirmsPlugin.getClient() != null;
                    String firmsKey = ctx != null ? ctx.getProperty(NasaFirmsPlugin.PROP_FIRMS_API_KEY, "") : "";
                    boolean hasKey = firmsKey != null && !firmsKey.isBlank();
                    String details = "Client Initialized: " + clientReady
                            + "\nNASA FIRMS MAP_KEY Configured: " + hasKey
                            + "\nNASA EONET v3 Feed: Keyless public endpoint";
                    if (!clientReady) {
                        return PluginDiagnosticResult.failed("NasaFirmsClient is not initialized", details);
                    }
                    if (hasKey) {
                        return PluginDiagnosticResult.passed("NASA FIRMS & EONET MCP client and MAP_KEY ready", details);
                    }
                    return PluginDiagnosticResult.warning(
                            "NASA FIRMS MAP_KEY unset (keyless EONET natural events still operational)",
                            details + "\nConfigure " + NasaFirmsPlugin.PROP_FIRMS_API_KEY + " for satellite fire/thermal queries.");
                }
        ));
    }
}
