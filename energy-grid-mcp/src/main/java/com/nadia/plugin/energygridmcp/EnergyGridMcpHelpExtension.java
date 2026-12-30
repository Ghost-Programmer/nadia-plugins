package com.nadia.plugin.energygridmcp;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code energy-grid-mcp} plugin into {@code ~/.nadia/help/energy-grid-mcp/}.
 */
@Extension
public class EnergyGridMcpHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Energy Grid MCP";
    }

    @Override
    public String getHelpSummary() {
        return "U.S. EIA Energy Data, GIE AGSI+ EU Gas Storage & ENTSO-E Grid Load MCP Tool PF4J plugin for Nadia.";
    }

    @Override
    public String getHelpCategory() {
        return "Intelligence & MCP";
    }
}
