package com.nadia.plugin.energy;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import org.pf4j.Extension;

import java.util.ArrayList;
import java.util.List;

/**
 * PF4J {@link NadiaDiagnosticExtension} verifying Energy Grid MCP client readiness and
 * EIA/GIE/ENTSO-E credential configuration for {@code energy-grid-mcp}.
 */
@Extension
public class EnergyGridDiagnosticExtension implements NadiaDiagnosticExtension {

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(PluginDiagnosticProbe.of(
                "config_and_runtime",
                "Energy Grid MCP: Client & API Keys",
                PluginDiagnosticCategory.PLUGINS,
                "Verifies EnergyGridClient readiness and EIA, GIE AGSI+, and ENTSO-E API credentials",
                ctx -> {
                    boolean clientReady = EnergyGridPlugin.getClient() != null;
                    if (!clientReady) {
                        return PluginDiagnosticResult.failed("EnergyGridClient is not initialized");
                    }
                    List<String> configured = new ArrayList<>();
                    if (isSet(ctx, EnergyGridPlugin.PROP_EIA_API_KEY)) configured.add("EIA");
                    if (isSet(ctx, EnergyGridPlugin.PROP_GIE_API_KEY)) configured.add("GIE AGSI+");
                    if (isSet(ctx, EnergyGridPlugin.PROP_ENTSOE_TOKEN)) configured.add("ENTSO-E");
                    String details = "Client Initialized: true"
                            + "\nConfigured Providers (" + configured.size() + "/3): "
                            + (configured.isEmpty() ? "none" : String.join(", ", configured));
                    if (!configured.isEmpty()) {
                        return PluginDiagnosticResult.passed(
                                "Energy Grid MCP operational (" + configured.size() + "/3 provider keys configured)",
                                details);
                    }
                    return PluginDiagnosticResult.warning(
                            "No Energy Grid API keys configured (EIA, GIE AGSI+, or ENTSO-E)",
                            details + "\nConfigure one or more of: " + EnergyGridPlugin.PROP_EIA_API_KEY
                                    + ", " + EnergyGridPlugin.PROP_GIE_API_KEY
                                    + ", " + EnergyGridPlugin.PROP_ENTSOE_TOKEN);
                }
        ));
    }

    private static boolean isSet(NadiaPluginContext ctx, String key) {
        if (ctx == null) return false;
        String val = ctx.getProperty(key, "");
        return val != null && !val.isBlank();
    }
}
