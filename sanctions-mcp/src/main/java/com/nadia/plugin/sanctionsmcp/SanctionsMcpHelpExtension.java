package com.nadia.plugin.sanctionsmcp;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code sanctions-mcp} plugin into {@code ~/.nadia/help/sanctions-mcp/}.
 */
@Extension
public class SanctionsMcpHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Sanctions MCP";
    }

    @Override
    public String getHelpSummary() {
        return "OpenSanctions & OFAC SDN Sanctions Screening MCP Tool PF4J plugin for Nadia.";
    }

    @Override
    public String getHelpCategory() {
        return "Intelligence & MCP";
    }
}
