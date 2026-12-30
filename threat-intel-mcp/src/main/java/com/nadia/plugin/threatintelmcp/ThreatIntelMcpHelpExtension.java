package com.nadia.plugin.threatintelmcp;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code threat-intel-mcp} plugin into {@code ~/.nadia/help/threat-intel-mcp/}.
 */
@Extension
public class ThreatIntelMcpHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Threat Intel MCP";
    }

    @Override
    public String getHelpSummary() {
        return "NIST NVD CVE, AbuseIPDB, AlienVault OTX & URLhaus Threat Intelligence MCP Tool PF4J plugin for Nadia.";
    }

    @Override
    public String getHelpCategory() {
        return "Intelligence & MCP";
    }
}
