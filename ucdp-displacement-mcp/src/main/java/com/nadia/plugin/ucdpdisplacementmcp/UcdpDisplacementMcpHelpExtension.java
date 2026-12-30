package com.nadia.plugin.ucdpdisplacementmcp;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code ucdp-displacement-mcp} plugin into {@code ~/.nadia/help/ucdp-displacement-mcp/}.
 */
@Extension
public class UcdpDisplacementMcpHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "UCDP Displacement MCP";
    }

    @Override
    public String getHelpSummary() {
        return "UCDP Georeferenced Conflict Events & UNHCR Refugee Displacement API MCP Tool PF4J plugin for Nadia.";
    }

    @Override
    public String getHelpCategory() {
        return "Intelligence & MCP";
    }
}
