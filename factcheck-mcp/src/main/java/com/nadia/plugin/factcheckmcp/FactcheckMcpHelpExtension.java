package com.nadia.plugin.factcheckmcp;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code factcheck-mcp} plugin into {@code ~/.nadia/help/factcheck-mcp/}.
 */
@Extension
public class FactcheckMcpHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Factcheck MCP";
    }

    @Override
    public String getHelpSummary() {
        return "Google Fact Check Tools API Claim Verification MCP Tool PF4J plugin for Nadia.";
    }

    @Override
    public String getHelpCategory() {
        return "Intelligence & MCP";
    }
}
