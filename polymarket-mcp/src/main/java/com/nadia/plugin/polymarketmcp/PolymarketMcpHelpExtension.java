package com.nadia.plugin.polymarketmcp;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code polymarket-mcp} plugin into {@code ~/.nadia/help/polymarket-mcp/}.
 */
@Extension
public class PolymarketMcpHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Polymarket MCP";
    }

    @Override
    public String getHelpSummary() {
        return "Polymarket & Metaculus Geopolitical Prediction Markets MCP Tool PF4J plugin for Nadia.";
    }

    @Override
    public String getHelpCategory() {
        return "Intelligence & MCP";
    }
}
