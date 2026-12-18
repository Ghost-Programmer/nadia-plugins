package com.nadia.plugin.threatintel;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import org.pf4j.Extension;

import java.util.ArrayList;
import java.util.List;

/**
 * PF4J {@link NadiaDiagnosticExtension} verifying Threat Intel client readiness and NVD,
 * AbuseIPDB, AlienVault OTX, and URLhaus credentials for {@code threat-intel-mcp}.
 */
@Extension
public class ThreatIntelDiagnosticExtension implements NadiaDiagnosticExtension {

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(PluginDiagnosticProbe.of(
                "config_and_runtime",
                "Threat Intel MCP: Client & Provider Keys",
                PluginDiagnosticCategory.PLUGINS,
                "Verifies ThreatIntelClient readiness and NVD, AbuseIPDB, OTX, and URLhaus credentials",
                ctx -> {
                    boolean clientReady = ThreatIntelPlugin.getClient() != null;
                    if (!clientReady) {
                        return PluginDiagnosticResult.failed("ThreatIntelClient is not initialized");
                    }
                    List<String> configured = new ArrayList<>();
                    if (isSet(ctx, ThreatIntelPlugin.PROP_NVD_API_KEY)) configured.add("NVD");
                    if (isSet(ctx, ThreatIntelPlugin.PROP_ABUSEIPDB_API_KEY)) configured.add("AbuseIPDB");
                    if (isSet(ctx, ThreatIntelPlugin.PROP_OTX_API_KEY)) configured.add("AlienVault OTX");
                    if (isSet(ctx, ThreatIntelPlugin.PROP_URLHAUS_AUTH_KEY)) configured.add("URLhaus");
                    String details = "Client Initialized: true"
                            + "\nNVD CVE 2.0: Keyless fallback available"
                            + "\nConfigured Keys (" + configured.size() + "/4): "
                            + (configured.isEmpty() ? "none" : String.join(", ", configured));
                    if (!configured.isEmpty()) {
                        return PluginDiagnosticResult.passed(
                                "Threat Intel MCP operational (" + configured.size() + "/4 provider keys configured)",
                                details);
                    }
                    return PluginDiagnosticResult.warning(
                            "Threat Intel running in keyless NVD-only mode (AbuseIPDB/OTX/URLhaus keys unset)",
                            details);
                }
        ));
    }

    private static boolean isSet(NadiaPluginContext ctx, String key) {
        if (ctx == null) return false;
        String val = ctx.getProperty(key, "");
        return val != null && !val.isBlank();
    }
}
