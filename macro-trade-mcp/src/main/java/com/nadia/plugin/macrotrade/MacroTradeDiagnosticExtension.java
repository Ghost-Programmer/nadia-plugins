package com.nadia.plugin.macrotrade;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import org.pf4j.Extension;

import java.util.ArrayList;
import java.util.List;

/**
 * PF4J {@link NadiaDiagnosticExtension} verifying Macro &amp; Trade MCP client readiness and
 * FRED/IMF/WTO API credentials for {@code macro-trade-mcp}.
 */
@Extension
public class MacroTradeDiagnosticExtension implements NadiaDiagnosticExtension {

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(PluginDiagnosticProbe.of(
                "config_and_runtime",
                "Macro & Trade MCP: Client & API Keys",
                PluginDiagnosticCategory.PLUGINS,
                "Verifies MacroTradeClient readiness and FRED, IMF, and WTO API credentials",
                ctx -> {
                    boolean clientReady = MacroTradePlugin.getClient() != null;
                    if (!clientReady) {
                        return PluginDiagnosticResult.failed("MacroTradeClient is not initialized");
                    }
                    List<String> configured = new ArrayList<>();
                    if (isSet(ctx, MacroTradePlugin.PROP_FRED_API_KEY)) configured.add("FRED");
                    if (isSet(ctx, MacroTradePlugin.PROP_IMF_API_KEY)) configured.add("IMF");
                    if (isSet(ctx, MacroTradePlugin.PROP_WTO_API_KEY)) configured.add("WTO");
                    String details = "Client Initialized: true"
                            + "\nConfigured Providers (" + configured.size() + "/3): "
                            + (configured.isEmpty() ? "none" : String.join(", ", configured));
                    if (!configured.isEmpty()) {
                        return PluginDiagnosticResult.passed(
                                "Macro & Trade MCP operational (" + configured.size() + "/3 provider keys configured)",
                                details);
                    }
                    return PluginDiagnosticResult.warning(
                            "No Macro & Trade API keys configured (FRED, IMF, or WTO)",
                            details + "\nConfigure one or more of: " + MacroTradePlugin.PROP_FRED_API_KEY
                                    + ", " + MacroTradePlugin.PROP_IMF_API_KEY
                                    + ", " + MacroTradePlugin.PROP_WTO_API_KEY);
                }
        ));
    }

    private static boolean isSet(NadiaPluginContext ctx, String key) {
        if (ctx == null) return false;
        String val = ctx.getProperty(key, "");
        return val != null && !val.isBlank();
    }
}
