package com.nadia.plugin.nasafirmsmcp;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code nasa-firms-mcp} plugin into {@code ~/.nadia/help/nasa-firms-mcp/}.
 */
@Extension
public class NasaFirmsMcpHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "NASA FIRMS MCP";
    }

    @Override
    public String getHelpSummary() {
        return "NASA FIRMS Active Fire Detection & NASA EONET Natural Events MCP Tool PF4J plugin for Nadia.";
    }

    @Override
    public String getHelpCategory() {
        return "Intelligence & MCP";
    }
}
