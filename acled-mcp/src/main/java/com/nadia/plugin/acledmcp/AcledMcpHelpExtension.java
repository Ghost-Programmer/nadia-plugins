package com.nadia.plugin.acledmcp;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code acled-mcp} plugin into {@code ~/.nadia/help/acled-mcp/}.
 */
@Extension
public class AcledMcpHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "ACLED MCP";
    }

    @Override
    public String getHelpSummary() {
        return "ACLED (Armed Conflict Location & Event Data) MCP Tool PF4J plugin for Nadia.";
    }

    @Override
    public String getHelpCategory() {
        return "Intelligence & MCP";
    }
}
