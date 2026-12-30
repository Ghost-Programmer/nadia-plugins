package com.nadia.plugin.langenus;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code lang-en-us} plugin into {@code ~/.nadia/help/lang-en-us/}.
 */
@Extension
public class LangEnUsHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Lang En US";
    }

    @Override
    public String getHelpSummary() {
        return "English (US) [en-US] UI and AI Language Pack PF4J plugin for Nadia.";
    }

    @Override
    public String getHelpCategory() {
        return "Language Packs";
    }
}
