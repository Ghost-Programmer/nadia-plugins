package com.nadia.plugin.macrotrademcp;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code macro-trade-mcp} plugin into {@code ~/.nadia/help/macro-trade-mcp/}.
 */
@Extension
public class MacroTradeMcpHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Macro Trade MCP";
    }

    @Override
    public String getHelpSummary() {
        return "FRED Economic Series, IMF SDMX Macro Data & UN Comtrade / WTO Bilateral Trade MCP Tool PF4J plugin for Nadia.";
    }

    @Override
    public String getHelpCategory() {
        return "Intelligence & MCP";
    }
}
