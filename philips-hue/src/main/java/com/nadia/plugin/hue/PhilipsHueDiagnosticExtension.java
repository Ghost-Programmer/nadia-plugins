package com.nadia.plugin.hue;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import org.pf4j.Extension;

import java.util.List;

/**
 * PF4J {@link NadiaDiagnosticExtension} contributing Philips Hue bridge configuration
 * and service readiness probes.
 */
@Extension
public class PhilipsHueDiagnosticExtension implements NadiaDiagnosticExtension {

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(
                PluginDiagnosticProbe.of(
                        "bridge_config",
                        "Philips Hue: Bridge Configuration",
                        PluginDiagnosticCategory.EXTERNAL,
                        "Verifies Philips Hue Bridge pairing and API credential status",
                        ctx -> {
                            PhilipsHueService svc = PhilipsHueRuntime.getOrCreate(ctx).getHueService();
                            if (svc.isConfigured()) {
                                return PluginDiagnosticResult.passed(
                                        "Philips Hue Bridge configured at " + svc.getBridgeIp());
                            }
                            return PluginDiagnosticResult.warning(
                                    "Philips Hue Bridge not paired yet (use discoverHueBridges / pairHueBridge or 💡 Philips Hue panel)");
                        }
                )
        );
    }
}
