package com.nadia.plugin.langfr;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code lang-fr} plugin into {@code ~/.nadia/help/lang-fr/}.
 */
@Extension
public class LangFrHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Lang Fr";
    }

    @Override
    public String getHelpSummary() {
        return "French / Français [fr] UI and AI Language Pack PF4J plugin for Nadia.";
    }

    @Override
    public String getHelpCategory() {
        return "Language Packs";
    }
}
