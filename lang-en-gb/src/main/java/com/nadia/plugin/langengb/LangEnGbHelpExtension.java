package com.nadia.plugin.langengb;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code lang-en-gb} plugin into {@code ~/.nadia/help/lang-en-gb/}.
 */
@Extension
public class LangEnGbHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Lang En GB";
    }

    @Override
    public String getHelpSummary() {
        return "English (UK) [en-GB] British English UI and AI Language Pack PF4J plugin for Nadia.";
    }

    @Override
    public String getHelpCategory() {
        return "Language Packs";
    }
}
