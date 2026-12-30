package com.nadia.plugin.chromedevtools;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code chrome-devtools} plugin into {@code ~/.nadia/help/chrome-devtools/}.
 */
@Extension
public class ChromeDevtoolsHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Chrome Devtools";
    }

    @Override
    public String getHelpSummary() {
        return "Chrome DevTools Protocol (CDP) browser automation, accessibility snapshots, vision screenshots, and web search/scrape PF4J plugin for Nadia.";
    }

    @Override
    public String getHelpCategory() {
        return "Productivity & Content";
    }
}
