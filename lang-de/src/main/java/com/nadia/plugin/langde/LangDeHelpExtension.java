package com.nadia.plugin.langde;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code lang-de} plugin into {@code ~/.nadia/help/lang-de/}.
 */
@Extension
public class LangDeHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Lang De";
    }

    @Override
    public String getHelpSummary() {
        return "German / Deutsch [de] UI and AI Language Pack PF4J plugin for Nadia.";
    }

    @Override
    public String getHelpCategory() {
        return "Language Packs";
    }
}
