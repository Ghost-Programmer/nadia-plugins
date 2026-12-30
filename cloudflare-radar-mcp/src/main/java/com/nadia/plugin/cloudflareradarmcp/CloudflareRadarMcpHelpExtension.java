package com.nadia.plugin.cloudflareradarmcp;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code cloudflare-radar-mcp} plugin into {@code ~/.nadia/help/cloudflare-radar-mcp/}.
 */
@Extension
public class CloudflareRadarMcpHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Cloudflare Radar MCP";
    }

    @Override
    public String getHelpSummary() {
        return "Cloudflare Radar API (Outages, Traffic Anomalies, L3/L7 Attacks, BGP Events) MCP Tool PF4J plugin for Nadia.";
    }

    @Override
    public String getHelpCategory() {
        return "Intelligence & MCP";
    }
}
