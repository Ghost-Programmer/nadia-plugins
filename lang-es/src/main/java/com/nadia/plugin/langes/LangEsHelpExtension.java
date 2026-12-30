package com.nadia.plugin.langes;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code lang-es} plugin into {@code ~/.nadia/help/lang-es/}.
 */
@Extension
public class LangEsHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Lang Es";
    }

    @Override
    public String getHelpSummary() {
        return "Spanish / Español [es] UI and AI Language Pack PF4J plugin for Nadia.";
    }

    @Override
    public String getHelpCategory() {
        return "Language Packs";
    }
}
