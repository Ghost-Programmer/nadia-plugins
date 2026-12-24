package com.nadia.plugin.sanctions;

import com.nadia.app.plugin.api.AbstractHttpClientPlugin;
import com.nadia.app.plugin.api.HttpClientHolder;
import org.pf4j.PluginWrapper;
import java.util.LinkedHashMap;
import java.util.Map;

/** PF4J plugin lifecycle entry point for {@code sanctions-mcp}. */
public class SanctionsPlugin extends AbstractHttpClientPlugin<SanctionsClient> {

    public static final String PLUGIN_ID = "sanctions-mcp";
    public static final String PROP_OPENSANCTIONS_API_KEY = "nadia.prop.opensanctions.apiKey";
    public static final String PROP_OPENSANCTIONS_API_URL = "nadia.prop.opensanctions.apiUrl";
    public static final String PROP_OFAC_SDN_URL = "nadia.prop.ofac.sdnUrl";

    private static final HttpClientHolder<SanctionsClient> HOLDER = new HttpClientHolder<>(SanctionsClient::new);

    public SanctionsPlugin(PluginWrapper wrapper) {
        super(wrapper, HOLDER);
    }

    public static SanctionsClient getClient() {
        return HOLDER.getClient();
    }

    @Override
    protected Map<String, String> propertyDescriptions() {
        Map<String, String> props = new LinkedHashMap<>();
        props.put(PROP_OPENSANCTIONS_API_KEY, "Optional OpenSanctions API key for global multi-jurisdiction sanctions & PEP screening (falls back to keyless U.S. OFAC SDN list if blank).");
        props.put(PROP_OPENSANCTIONS_API_URL, "Optional override base URL for the OpenSanctions API.");
        props.put(PROP_OFAC_SDN_URL, "Optional override URL for the U.S. Treasury OFAC SDN CSV list.");
        return props;
    }

    @Override
    protected String propertyCategoryTitle() {
        return "Plugin: Sanctions Screening MCP";
    }
}
