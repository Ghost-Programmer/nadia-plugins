package com.nadia.plugin.export.diagnostic;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import com.nadia.app.plugin.api.PluginSystemTransferBridge;
import com.nadia.plugin.export.SystemExportPlugin;
import org.pf4j.Extension;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * PF4J {@link NadiaDiagnosticExtension} verifying that the {@code system-export} plugin has
 * access to {@code ~/.nadia}, {@link PluginSystemTransferBridge}, and the active relational
 * {@link javax.sql.DataSource}.
 */
@Extension
public class SystemExportDiagnosticExtension implements NadiaDiagnosticExtension {

    /**
     * Contributes the System Export readiness diagnostic probe.
     *
     * @param context host {@link NadiaPluginContext}
     * @return list containing the System Export health probe
     */
    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(PluginDiagnosticProbe.of(
                "readiness",
                "System Export Readiness",
                PluginDiagnosticCategory.PLUGINS,
                "Verifies ~/.nadia readability, PluginSystemTransferBridge availability, and DataSource connectivity.",
                ctx -> {
                    NadiaPluginContext active = ctx != null ? ctx : SystemExportPlugin.getActiveContext();
                    if (active == null) {
                        return PluginDiagnosticResult.warning("Plugin context not bound.");
                    }
                    Path home = active.getNadiaHomeDir();
                    boolean homeOk = home != null && Files.isDirectory(home);
                    Optional<PluginSystemTransferBridge> bridgeOpt = active.getSystemTransferBridge();
                    boolean dsOk = bridgeOpt.flatMap(PluginSystemTransferBridge::getDataSource).isPresent();
                    String defaultDir = active.getProperty(SystemExportPlugin.PROP_DEFAULT_EXPORT_DIR, "").trim();
                    boolean defaultDirValid = defaultDir.isEmpty() || Files.isDirectory(Path.of(defaultDir));
                    if (!defaultDirValid) {
                        return PluginDiagnosticResult.warning(
                                "Configured default export directory does not exist: " + defaultDir,
                                "Update " + SystemExportPlugin.PROP_DEFAULT_EXPORT_DIR + " in Settings -> Properties or leave blank for ~/.nadia/exports.");
                    }
                    if (homeOk && bridgeOpt.isPresent() && dsOk) {
                        return PluginDiagnosticResult.passed(
                                "System Export ready (home=" + home
                                        + ", defaultDir=" + (defaultDir.isEmpty() ? "~/.nadia/exports" : defaultDir)
                                        + ", DataSource connected).");
                    }
                    return PluginDiagnosticResult.warning(
                            "Partial readiness (homeOk=" + homeOk + ", bridge=" + bridgeOpt.isPresent()
                                    + ", dataSource=" + dsOk + ").");
                }
        ));
    }
}
