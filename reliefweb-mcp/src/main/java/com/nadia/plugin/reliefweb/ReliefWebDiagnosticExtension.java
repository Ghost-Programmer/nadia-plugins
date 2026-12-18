package com.nadia.plugin.reliefweb;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import org.pf4j.Extension;

import java.util.List;

/**
 * PF4J {@link NadiaDiagnosticExtension} verifying UN OCHA ReliefWeb runtime and {@code appname}
 * configuration for the {@code reliefweb-mcp} plugin.
 */
@Extension
public class ReliefWebDiagnosticExtension implements NadiaDiagnosticExtension {

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(PluginDiagnosticProbe.of(
                "config_and_runtime",
                "ReliefWeb MCP: AppName & Runtime",
                PluginDiagnosticCategory.PLUGINS,
                "Verifies ReliefWebRuntime client readiness and required ReliefWeb appname registration",
                ctx -> {
                    boolean clientReady = ReliefWebRuntime.getInstance().getClient() != null;
                    String appname = ctx != null ? ctx.getProperty(ReliefWebPlugin.PROP_APPNAME, "") : "";
                    boolean hasAppname = appname != null && !appname.isBlank();
                    String details = "Client Initialized: " + clientReady
                            + "\nReliefWeb AppName Configured: " + hasAppname;
                    if (!clientReady) {
                        return PluginDiagnosticResult.failed("ReliefWeb client is not initialized", details);
                    }
                    if (hasAppname) {
                        return PluginDiagnosticResult.passed("ReliefWeb MCP client and appname ready", details);
                    }
                    return PluginDiagnosticResult.warning(
                            "ReliefWeb appname not configured",
                            details + "\nConfigure " + ReliefWebPlugin.PROP_APPNAME + " with an approved ReliefWeb appname.");
                }
        ));
    }
}
