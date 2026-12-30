package com.nadia.plugin.systemimport;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code system-import} plugin into {@code ~/.nadia/help/system-import/}.
 */
@Extension
public class SystemImportHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "System Import";
    }

    @Override
    public String getHelpSummary() {
        return "Full Nadia System Import plugin: validates export archives, enforces mandatory Action Inbox HITL approval, restores configuration, database, plugins, skills,...";
    }

    @Override
    public String getHelpCategory() {
        return "System & Utilities";
    }
}
