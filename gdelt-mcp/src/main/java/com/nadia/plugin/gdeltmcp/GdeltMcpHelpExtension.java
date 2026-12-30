package com.nadia.plugin.gdeltmcp;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code gdelt-mcp} plugin into {@code ~/.nadia/help/gdelt-mcp/}.
 */
@Extension
public class GdeltMcpHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "GDELT MCP";
    }

    @Override
    public String getHelpSummary() {
        return "GDELT Project (DOC 2.0 Articles, Volume/Tone Timelines & GEO 2.0 Events) MCP Tool PF4J plugin for Nadia.";
    }

    @Override
    public String getHelpCategory() {
        return "Intelligence & MCP";
    }
}
