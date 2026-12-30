package com.nadia.plugin.systemexport;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code system-export} plugin into {@code ~/.nadia/help/system-export/}.
 */
@Extension
public class SystemExportHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "System Export";
    }

    @Override
    public String getHelpSummary() {
        return "Full Nadia System Export plugin: packages System Settings, configuration files, relational database, plugins, skills, and staff into a verified archive with ...";
    }

    @Override
    public String getHelpCategory() {
        return "System & Utilities";
    }
}
