package com.nadia.plugin.maritimechokepointmcp;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code maritime-chokepoint-mcp} plugin into {@code ~/.nadia/help/maritime-chokepoint-mcp/}.
 */
@Extension
public class MaritimeChokepointMcpHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Maritime Chokepoint MCP";
    }

    @Override
    public String getHelpSummary() {
        return "Global Maritime Chokepoint Risk, AIS Vessel Snapshot & Disruption Alerts MCP Tool PF4J plugin for Nadia.";
    }

    @Override
    public String getHelpCategory() {
        return "Intelligence & MCP";
    }
}
