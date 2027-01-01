package com.nadia.plugin.genealogy;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * overview diagram for the {@code genealogy} plugin into {@code ~/.nadia/help/genealogy/}.
 */
@Extension
public final class GenealogyHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Genealogy";
    }

    @Override
    public String getHelpSummary() {
        return "Interactive GEDCOM (.ged) family tree viewer, editor, Read/Write GEDCOM skills, and Genealogist specialist staff persona.";
    }

    @Override
    public String getHelpCategory() {
        return "Productivity & Content";
    }
}
