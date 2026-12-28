package com.nadia.plugin.cleanup.ui;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaUiExtension;
import com.nadia.app.plugin.api.PluginActionDescriptor;
import com.nadia.plugin.cleanup.service.ProjectCleanupService;
import org.pf4j.Extension;

import java.util.List;

/**
 * PF4J {@link NadiaUiExtension} contributing the direct-invocation <b>Project Cleanup</b> command
 * action to Nadia's <b>Tools</b> menu and <b>Command Palette ({@code Ctrl+K})</b>.
 *
 * <p><b>Responsibility:</b> Opens {@link ProjectCleanupDialog} directly on selection without
 * opening an intermediate dockable view.</p>
 */
@Extension
public class ProjectCleanupUiExtension implements NadiaUiExtension {

    /** Canonical action identifier for Project Cleanup. */
    public static final String ACTION_ID = "project-cleanup";

    /** Shared stateless cleanup service. */
    private final ProjectCleanupService cleanupService = new ProjectCleanupService();

    /**
     * Contributes the direct-invocation <b>Project Cleanup</b> action to the Tools menu and
     * Command Palette.
     *
     * @param context host {@link NadiaPluginContext}
     * @return singleton list containing the Project Cleanup {@link PluginActionDescriptor}
     */
    @Override
    public List<PluginActionDescriptor> createCommandActions(NadiaPluginContext context) {
        return List.of(new PluginActionDescriptor(
                ACTION_ID,
                "🧹",
                tr(context, "plugin.cleanup.title", "Project Cleanup"),
                tr(context, "plugin.cleanup.dialog.subtitle",
                        "Directories sorted by date last accessed · Inspect created/modified dates · Select folders & files to delete"),
                "Workspace",
                () -> new ProjectCleanupDialog(context, cleanupService).show()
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
