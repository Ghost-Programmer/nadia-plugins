package com.nadia.plugin.ucdp;

import com.nadia.app.plugin.api.AbstractHttpClientPlugin;
import com.nadia.app.plugin.api.HttpClientHolder;
import org.pf4j.PluginWrapper;
import java.util.LinkedHashMap;
import java.util.Map;

/** PF4J plugin lifecycle entry point for {@code ucdp-displacement-mcp}. */
public class UcdpDisplacementPlugin extends AbstractHttpClientPlugin<UcdpDisplacementClient> {

    public static final String PLUGIN_ID = "ucdp-displacement-mcp";
    public static final String PROP_UCDP_TOKEN = "nadia.prop.ucdp.accessToken";
    public static final String PROP_UCDP_API_URL = "nadia.prop.ucdp.apiUrl";
    public static final String PROP_UNHCR_API_URL = "nadia.prop.unhcr.apiUrl";

    private static final HttpClientHolder<UcdpDisplacementClient> HOLDER = new HttpClientHolder<>(UcdpDisplacementClient::new);

    public UcdpDisplacementPlugin(PluginWrapper wrapper) {
        super(wrapper, HOLDER);
    }

    public static UcdpDisplacementClient getClient() {
        return HOLDER.getClient();
    }

    @Override
    protected Map<String, String> propertyDescriptions() {
        Map<String, String> props = new LinkedHashMap<>();
        props.put(PROP_UCDP_TOKEN, "Optional UCDP API access token (x-ucdp-access-token) for Uppsala Conflict Data Program GED queries.");
        props.put(PROP_UCDP_API_URL, "Optional override URL for the UCDP GED events API.");
        props.put(PROP_UNHCR_API_URL, "Optional override URL for the UNHCR Refugee Population Statistics API (keyless by default).");
        return props;
    }

    @Override
    protected String propertyCategoryTitle() {
        return "Plugin: UCDP & UNHCR Displacement MCP";
    }
}
