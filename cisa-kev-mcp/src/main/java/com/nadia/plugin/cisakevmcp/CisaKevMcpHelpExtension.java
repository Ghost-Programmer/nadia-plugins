package com.nadia.plugin.cisakevmcp;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code cisa-kev-mcp} plugin into {@code ~/.nadia/help/cisa-kev-mcp/}.
 */
@Extension
public class CisaKevMcpHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "CISA KEV MCP";
    }

    @Override
    public String getHelpSummary() {
        return "CISA KEV (Known Exploited Vulnerabilities) & Cybersecurity Advisories MCP Tool PF4J plugin for Nadia.";
    }

    @Override
    public String getHelpCategory() {
        return "Intelligence & MCP";
    }
}
