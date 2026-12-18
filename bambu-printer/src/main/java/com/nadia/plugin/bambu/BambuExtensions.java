package com.nadia.plugin.bambu;

import com.nadia.app.plugin.api.NadiaBackgroundServiceExtension;
import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaUiExtension;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import com.nadia.app.plugin.api.PluginDockableDescriptor;
import com.nadia.app.plugin.api.PluginScheduledTask;
import com.nadia.plugin.bambu.ui.BambuMonitorWindowView;
import org.pf4j.Extension;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * PF4J UI, Background Inspection, and Diagnostic extensions for {@code bambu-printer}.
 */
@Extension
public class BambuExtensions implements NadiaUiExtension, NadiaDiagnosticExtension, NadiaBackgroundServiceExtension {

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
        BambuRuntime rt = BambuRuntime.getOrCreate(context);
        return Optional.of(new PluginDockableDescriptor(
                BambuRuntime.DOCKABLE_ID,
                tr(context, "plugin.bambu.title", "🖨️ Bambu 3D Printer Hub"),
                "center-right",
                () -> {
                    var printers = rt.getPrinterStore().findByIgnoredFalse();
                    String ip = printers.isEmpty() ? "" : printers.get(0).getHostname();
                    return new BambuMonitorWindowView(rt.getBambuService(), ip);
                }));
    }

    @Override
    public String getServiceName() {
        return "Bambu Lab 3D Print Inspection Watcher";
    }

    @Override
    public List<PluginScheduledTask> getScheduledTasks(NadiaPluginContext context) {
        return List.of(
                new PluginScheduledTask(
                        "bambu-print-inspection",
                        "Inspect active Bambu 3D prints via chamber camera",
                        Duration.ofMinutes(1),
                        () -> BambuRuntime.getOrCreate(context).getInspectionService().inspectActivePrints()
                )
        );
    }

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(
                PluginDiagnosticProbe.of(
                        "bambu_fleet",
                        "Bambu Lab: Configured 3D Printers",
                        PluginDiagnosticCategory.EXTERNAL,
                        "Verifies plugin-local Bambu Lab printer fleet configuration and error store",
                        ctx -> {
                            BambuRuntime rt = BambuRuntime.getOrCreate(ctx);
                            int count = rt.getPrinterStore().findByIgnoredFalse().size();
                            return count > 0
                                    ? PluginDiagnosticResult.passed(count + " Bambu Lab 3D printer(s) configured")
                                    : PluginDiagnosticResult.warning("No Bambu Lab 3D printers configured yet");
                        }
                )
        );
    }
}
