package com.nadia.plugin.network;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaUiExtension;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import com.nadia.app.plugin.api.PluginDockableDescriptor;
import com.nadia.plugin.network.service.NetworkScannerService;
import com.nadia.plugin.network.ui.NetworkOpsWindowView;
import org.pf4j.Extension;

import java.util.List;
import java.util.Optional;

/**
 * PF4J UI &amp; Diagnostic extensions for {@code network-ops-center}.
 */
@Extension
public class NetworkOpsExtensions implements NadiaUiExtension, NadiaDiagnosticExtension {

    /**
     * Resolves a localized string via {@link NadiaPluginContext#translate(String, Object...)},
     * falling back to {@code fallback} when no context is bound or the key is undefined.
     *
     * @param ctx      optional host plugin context
     * @param key      i18n message key
     * @param fallback default English label when translation is unavailable
     * @return localized string or fallback
     */
    private static String tr(NadiaPluginContext ctx, String key, String fallback) {
        if (ctx == null) return fallback;
        String resolved = ctx.translate(key);
        // NadiaPluginContext.translate returns the raw key when unresolved
        return (resolved == null || resolved.equals(key)) ? fallback : resolved;
    }

    @Override
    public Optional<PluginDockableDescriptor> createDockableWindow(NadiaPluginContext context) {
        NetworkOpsRuntime rt = NetworkOpsRuntime.getOrCreate(context);
        return Optional.of(new PluginDockableDescriptor(
                NetworkOpsRuntime.DOCKABLE_ID,
                tr(context, "plugin.network.title", "🌐 Network Operations Center"),
                "center-right",
                () -> new NetworkOpsWindowView(rt.getNetworkScannerService(), rt.getPassiveListenerService())));
    }

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(
                PluginDiagnosticProbe.of(
                        "network_zero_trust",
                        "Network Ops Center: Zero-Trust & LAN Scanner",
                        PluginDiagnosticCategory.EXTERNAL,
                        "Checks active network interface detection and Zero-Trust approved subnet count",
                        ctx -> {
                            NetworkOpsRuntime rt = NetworkOpsRuntime.getOrCreate(ctx);
                            NetworkScannerService.CurrentNetwork net = rt.getNetworkScannerService().detectCurrentNetwork();
                            int approvedCount = rt.getApprovedNetworkStore().findByApprovedTrue().size();
                            if (net != null && net.isConnected()) {
                                return PluginDiagnosticResult.passed(
                                        "Active subnet " + net.subnetPrefix() + " (approved=" + net.isApproved() + ", saved approved networks=" + approvedCount + ")");
                            }
                            return PluginDiagnosticResult.warning("No active LAN interface detected (saved approved networks=" + approvedCount + ")");
                        }
                )
        );
    }
}
