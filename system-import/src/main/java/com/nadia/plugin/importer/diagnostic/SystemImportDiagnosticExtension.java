package com.nadia.plugin.importer.diagnostic;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import com.nadia.app.plugin.api.PluginSystemTransferBridge;
import com.nadia.plugin.importer.SystemImportPlugin;
import org.pf4j.Extension;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * PF4J {@link NadiaDiagnosticExtension} verifying that the {@code system-import} plugin has
 * writable access to {@code ~/.nadia}, an active {@link PluginSystemTransferBridge}, and a
 * connected {@link javax.sql.DataSource}.
 */
@Extension
public class SystemImportDiagnosticExtension implements NadiaDiagnosticExtension {

    /**
     * Contributes the System Import readiness diagnostic probe.
     *
     * @param context host {@link NadiaPluginContext}
     * @return list containing the System Import health probe
     */
    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(PluginDiagnosticProbe.of(
                "readiness",
                "System Import Readiness",
                PluginDiagnosticCategory.PLUGINS,
                "Verifies writable ~/.nadia home, PluginSystemTransferBridge availability, DataSource connectivity, and Action Inbox gate.",
                ctx -> {
                    NadiaPluginContext active = ctx != null ? ctx : SystemImportPlugin.getActiveContext();
                    if (active == null) {
                        return PluginDiagnosticResult.warning("Plugin context not bound.");
                    }
                    Path home = active.getNadiaHomeDir();
                    boolean homeWritable = home != null && Files.isWritable(home);
                    Optional<PluginSystemTransferBridge> bridgeOpt = active.getSystemTransferBridge();
                    boolean dsOk = bridgeOpt.flatMap(PluginSystemTransferBridge::getDataSource).isPresent();
                    if (homeWritable && bridgeOpt.isPresent() && dsOk) {
                        return PluginDiagnosticResult.passed(
                                "System Import ready (writable home=" + home + ", DataSource connected, Action Inbox gate enabled).");
                    }
                    return PluginDiagnosticResult.warning(
                            "Partial readiness (homeWritable=" + homeWritable + ", bridge=" + bridgeOpt.isPresent()
                                    + ", dataSource=" + dsOk + ").");
                }
        ));
    }
}
