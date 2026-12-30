package com.nadia.plugin.radiationhealthmcp;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code radiation-health-mcp} plugin into {@code ~/.nadia/help/radiation-health-mcp/}.
 */
@Extension
public class RadiationHealthMcpHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Radiation Health MCP";
    }

    @Override
    public String getHelpSummary() {
        return "Safecast Radiation Monitoring & WHO Disease Outbreak News (DON) MCP Tool PF4J plugin for Nadia.";
    }

    @Override
    public String getHelpCategory() {
        return "Intelligence & MCP";
    }
}
