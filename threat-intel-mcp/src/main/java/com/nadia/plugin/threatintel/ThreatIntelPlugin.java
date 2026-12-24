package com.nadia.plugin.threatintel;

import com.nadia.app.plugin.api.AbstractHttpClientPlugin;
import com.nadia.app.plugin.api.HttpClientHolder;
import org.pf4j.PluginWrapper;
import java.util.LinkedHashMap;
import java.util.Map;

/** PF4J plugin lifecycle entry point for {@code threat-intel-mcp}. */
public class ThreatIntelPlugin extends AbstractHttpClientPlugin<ThreatIntelClient> {

    public static final String PLUGIN_ID = "threat-intel-mcp";
    public static final String PROP_NVD_API_KEY = "nadia.prop.nvd.apiKey";
    public static final String PROP_ABUSEIPDB_API_KEY = "nadia.prop.abuseipdb.apiKey";
    public static final String PROP_OTX_API_KEY = "nadia.prop.otx.apiKey";
    public static final String PROP_URLHAUS_AUTH_KEY = "nadia.prop.urlhaus.authKey";

    private static final HttpClientHolder<ThreatIntelClient> HOLDER = new HttpClientHolder<>(ThreatIntelClient::new);

    public ThreatIntelPlugin(PluginWrapper wrapper) {
        super(wrapper, HOLDER);
    }

    public static ThreatIntelClient getClient() {
        return HOLDER.getClient();
    }

    @Override
    protected Map<String, String> propertyDescriptions() {
        Map<String, String> props = new LinkedHashMap<>();
        props.put(PROP_NVD_API_KEY, "Optional NIST NVD API key for higher rate limits on CVE 2.0 lookups (works keyless with lower rate limits).");
        props.put(PROP_ABUSEIPDB_API_KEY, "AbuseIPDB API v2 key for checking IPv4/IPv6 abuse confidence scores and threat reports.");
        props.put(PROP_OTX_API_KEY, "AlienVault OTX API key for querying threat pulses and IOC intelligence (IP, domain, hash).");
        props.put(PROP_URLHAUS_AUTH_KEY, "Optional abuse.ch URLhaus Auth-Key for querying malicious URLs, hosts, and malware payloads.");
        return props;
    }

    @Override
    protected String propertyCategoryTitle() {
        return "Plugin: Threat Intelligence MCP";
    }
}
