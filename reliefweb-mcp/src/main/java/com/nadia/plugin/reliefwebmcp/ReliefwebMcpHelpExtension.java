package com.nadia.plugin.reliefwebmcp;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code reliefweb-mcp} plugin into {@code ~/.nadia/help/reliefweb-mcp/}.
 */
@Extension
public class ReliefwebMcpHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Reliefweb MCP";
    }

    @Override
    public String getHelpSummary() {
        return "ReliefWeb API (UN OCHA Humanitarian Reports, Disasters & Country Profiles) MCP Tool PF4J plugin for Nadia.";
    }

    @Override
    public String getHelpCategory() {
        return "Intelligence & MCP";
    }
}
