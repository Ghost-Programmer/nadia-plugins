package com.nadia.plugin.importer.ui;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaUiExtension;
import com.nadia.app.plugin.api.PluginActionDescriptor;
import com.nadia.plugin.importer.service.SystemImportService;
import org.pf4j.Extension;

import java.util.List;

/**
 * PF4J {@link NadiaUiExtension} contributing the direct-invocation <b>System Import</b> command
 * action to Nadia's <b>Tools</b> menu and <b>Command Palette ({@code Ctrl+K})</b>.
 *
 * <p><b>Responsibility:</b> Opens the Command-Palette-style {@link SystemImportProgressDialog}
 * immediately on selection without creating or opening an intermediate dockable view.</p>
 */
@Extension
public class SystemImportUiExtension implements NadiaUiExtension {

    /** Canonical action identifier for System Import. */
    public static final String ACTION_ID = "system-import";

    /** Shared stateless import service instance. */
    private final SystemImportService importService = new SystemImportService();

    /**
     * Contributes the direct-invocation <b>System Import</b> action to the Tools menu and
     * Command Palette, opening {@link SystemImportProgressDialog} directly.
     *
     * @param context host {@link NadiaPluginContext}
     * @return singleton list containing the System Import {@link PluginActionDescriptor}
     */
    @Override
    public List<PluginActionDescriptor> createCommandActions(NadiaPluginContext context) {
        return List.of(new PluginActionDescriptor(
                ACTION_ID,
                "📥",
                tr(context, "plugin.sysimport.title", "System Import"),
                tr(context, "plugin.sysimport.dialog.subtitle",
                        "Validate archive, approve via Action Inbox, and restore Nadia configuration, DB, plugins, skills & staff"),
                "System",
                () -> new SystemImportProgressDialog(context, importService).show()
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
