package com.nadia.plugin.export.ui;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaUiExtension;
import com.nadia.app.plugin.api.PluginActionDescriptor;
import com.nadia.plugin.export.service.SystemExportService;
import org.pf4j.Extension;

import java.util.List;

/**
 * PF4J {@link NadiaUiExtension} contributing the direct-invocation <b>System Export</b> command
 * action to Nadia's <b>Tools</b> menu and <b>Command Palette ({@code Ctrl+K})</b>.
 *
 * <p><b>Responsibility:</b> Opens the Command-Palette-style {@link SystemExportProgressDialog}
 * immediately on selection without creating or opening an intermediate dockable view.</p>
 */
@Extension
public class SystemExportUiExtension implements NadiaUiExtension {

    /** Canonical action identifier for System Export. */
    public static final String ACTION_ID = "system-export";

    /** Shared stateless export service instance. */
    private final SystemExportService exportService = new SystemExportService();

    /**
     * Contributes the direct-invocation <b>System Export</b> action to the Tools menu and
     * Command Palette, opening {@link SystemExportProgressDialog} directly.
     *
     * @param context host {@link NadiaPluginContext}
     * @return singleton list containing the System Export {@link PluginActionDescriptor}
     */
    @Override
    public List<PluginActionDescriptor> createCommandActions(NadiaPluginContext context) {
        return List.of(new PluginActionDescriptor(
                ACTION_ID,
                "📦",
                tr(context, "plugin.sysexport.title", "System Export"),
                tr(context, "plugin.sysexport.dialog.subtitle",
                        "Package System Settings, configuration files, database, plugins, skills, and staff"),
                "System",
                () -> new SystemExportProgressDialog(context, exportService).show()
        ));
    }

    /** Resolves a localized string via {@link NadiaPluginContext} with fallback. */
    private static String tr(NadiaPluginContext ctx, String key, String fallback, Object... args) {
        if (ctx == null) {
            return fallback;
        }
        String resolved = ctx.translate(key, args);
        return (resolved == null || resolved.equals(key)) ? fallback : resolved;
    }
}
