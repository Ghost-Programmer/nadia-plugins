package com.nadia.plugin.eurepocmcp;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code eurepoc-mcp} plugin into {@code ~/.nadia/help/eurepoc-mcp/}.
 */
@Extension
public class EurepocMcpHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Eurepoc MCP";
    }

    @Override
    public String getHelpSummary() {
        return "EuRepoC (European Repository of Cyber Incidents) MCP Tool PF4J plugin for Nadia.";
    }

    @Override
    public String getHelpCategory() {
        return "Intelligence & MCP";
    }
}
