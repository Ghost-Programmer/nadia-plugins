package com.nadia.plugin.network;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code network-ops-center} plugin into {@code ~/.nadia/help/network-ops-center/}.
 */
@Extension
public class NetworkOpsCenterHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Network Ops Center";
    }

    @Override
    public String getHelpSummary() {
        return "Network Operations Center (NOC), Spring Discovery & Actuator System Dashboard (TilesFX), Zero-Trust LAN approval, Nmap/ARP/mDNS/SSDP discovery, 2D topology g...";
    }

    @Override
    public String getHelpCategory() {
        return "Operations & Monitoring";
    }
}
