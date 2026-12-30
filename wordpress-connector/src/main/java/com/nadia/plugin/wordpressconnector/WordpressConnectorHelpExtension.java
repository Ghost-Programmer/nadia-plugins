package com.nadia.plugin.wordpressconnector;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code wordpress-connector} plugin into {@code ~/.nadia/help/wordpress-connector/}.
 */
@Extension
public class WordpressConnectorHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Wordpress Connector";
    }

    @Override
    public String getHelpSummary() {
        return "WordPress REST API site connection profiles, credential validation, Settings tab, and agent tools PF4J plugin for Nadia.";
    }

    @Override
    public String getHelpCategory() {
        return "Productivity & Content";
    }
}
