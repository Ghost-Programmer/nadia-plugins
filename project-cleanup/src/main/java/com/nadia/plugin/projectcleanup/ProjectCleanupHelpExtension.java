package com.nadia.plugin.projectcleanup;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code project-cleanup} plugin into {@code ~/.nadia/help/project-cleanup/}.
 */
@Extension
public class ProjectCleanupHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Project Cleanup";
    }

    @Override
    public String getHelpSummary() {
        return "Project Files Cleanup plugin: lists Project Files, sorts directories by date last accessed, displays file created/modified/accessed dates, and allows multi-s...";
    }

    @Override
    public String getHelpCategory() {
        return "System & Utilities";
    }
}
