package com.nadia.plugin.cloudflare;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import org.pf4j.Extension;

import java.util.List;

/**
 * PF4J {@link NadiaDiagnosticExtension} verifying Cloudflare Radar runtime and API token
 * configuration for the {@code cloudflare-radar-mcp} plugin.
 */
@Extension
public class CloudflareRadarDiagnosticExtension implements NadiaDiagnosticExtension {

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(PluginDiagnosticProbe.of(
                "config_and_runtime",
                "Cloudflare Radar MCP: Token & Runtime",
                PluginDiagnosticCategory.PLUGINS,
                "Verifies CloudflareRadarRuntime client readiness and Radar:Read API token",
                ctx -> {
                    boolean clientReady = CloudflareRadarRuntime.getInstance().getClient() != null;
                    String token = ctx != null ? ctx.getProperty(CloudflareRadarPlugin.PROP_API_TOKEN, "") : "";
                    boolean hasToken = token != null && !token.isBlank();
                    String details = "Client Initialized: " + clientReady
                            + "\nAPI Token Configured: " + hasToken;
                    if (!clientReady) {
                        return PluginDiagnosticResult.failed("Cloudflare Radar client is not initialized", details);
                    }
                    if (hasToken) {
                        return PluginDiagnosticResult.passed("Cloudflare Radar MCP client and API token ready", details);
                    }
                    return PluginDiagnosticResult.warning(
                            "Cloudflare Radar API token not configured",
                            details + "\nConfigure " + CloudflareRadarPlugin.PROP_API_TOKEN + " with Radar:Read permission.");
                }
        ));
    }
}
