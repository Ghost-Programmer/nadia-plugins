package com.nadia.plugin.aviationnotammcp;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code aviation-notam-mcp} plugin into {@code ~/.nadia/help/aviation-notam-mcp/}.
 */
@Extension
public class AviationNotamMcpHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Aviation NOTAM MCP";
    }

    @Override
    public String getHelpSummary() {
        return "FAA Airport Delays, NOTAM Search & Military ADS-B Flight Tracking MCP Tool PF4J plugin for Nadia.";
    }

    @Override
    public String getHelpCategory() {
        return "Intelligence & MCP";
    }
}
