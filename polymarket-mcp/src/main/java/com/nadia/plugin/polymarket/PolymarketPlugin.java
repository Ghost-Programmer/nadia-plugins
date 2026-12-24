package com.nadia.plugin.polymarket;

import com.nadia.app.plugin.api.AbstractHttpClientPlugin;
import com.nadia.app.plugin.api.HttpClientHolder;
import org.pf4j.PluginWrapper;
import java.util.LinkedHashMap;
import java.util.Map;

/** PF4J plugin lifecycle entry point for {@code polymarket-mcp}. */
public class PolymarketPlugin extends AbstractHttpClientPlugin<PolymarketClient> {

    public static final String PLUGIN_ID = "polymarket-mcp";
    public static final String PROP_POLYMARKET_API_URL = "nadia.prop.polymarket.apiUrl";
    public static final String PROP_METACULUS_API_URL = "nadia.prop.metaculus.apiUrl";

    private static final HttpClientHolder<PolymarketClient> HOLDER = new HttpClientHolder<>(PolymarketClient::new);

    public PolymarketPlugin(PluginWrapper wrapper) {
        super(wrapper, HOLDER);
    }

    public static PolymarketClient getClient() {
        return HOLDER.getClient();
    }

    @Override
    protected Map<String, String> propertyDescriptions() {
        Map<String, String> props = new LinkedHashMap<>();
        props.put(PROP_POLYMARKET_API_URL, "Optional override URL for the Polymarket Gamma Markets API (keyless by default).");
        props.put(PROP_METACULUS_API_URL, "Optional override URL for the Metaculus forecasting API (keyless by default).");
        return props;
    }

    @Override
    protected String propertyCategoryTitle() {
        return "Plugin: Polymarket & Metaculus MCP";
    }
}
