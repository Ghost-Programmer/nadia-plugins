package com.nadia.plugin.cleanup.diagnostic;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import com.nadia.plugin.cleanup.ProjectCleanupPlugin;
import com.nadia.plugin.cleanup.service.ProjectCleanupService;
import org.pf4j.Extension;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * PF4J {@link NadiaDiagnosticExtension} verifying that the {@code project-cleanup} plugin can
 * read and manage Nadia's Project Files directory ({@code ~/.nadia/session}).
 */
@Extension
public class ProjectCleanupDiagnosticExtension implements NadiaDiagnosticExtension {

    /** Shared cleanup service used to resolve the session root. */
    private final ProjectCleanupService cleanupService = new ProjectCleanupService();

    /**
     * Contributes the Project Cleanup readiness diagnostic probe.
     *
     * @param context host {@link NadiaPluginContext}
     * @return list containing the Project Cleanup readiness probe
     */
    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(PluginDiagnosticProbe.of(
                "readiness",
                "Project Cleanup Readiness",
                PluginDiagnosticCategory.PLUGINS,
                "Verifies read/write access to Nadia Project Files (~/.nadia/session).",
                ctx -> {
                    NadiaPluginContext active = ctx != null ? ctx : ProjectCleanupPlugin.getActiveContext();
                    Path root = cleanupService.resolveSessionProjectsRoot(active);
                    if (Files.isDirectory(root) && Files.isWritable(root)) {
                        return PluginDiagnosticResult.passed("Project Cleanup ready (root=" + root + ").");
                    }
                    return PluginDiagnosticResult.warning("Project Files root not yet created or not writable: " + root);
                }
        ));
    }
}
