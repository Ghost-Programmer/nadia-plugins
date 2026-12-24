package com.nadia.plugin.maritime;

import com.nadia.app.plugin.api.AbstractHttpClientPlugin;
import com.nadia.app.plugin.api.HttpClientHolder;
import org.pf4j.PluginWrapper;
import java.util.LinkedHashMap;
import java.util.Map;

/** PF4J plugin lifecycle entry point for {@code maritime-chokepoint-mcp}. */
public class MaritimeChokepointPlugin extends AbstractHttpClientPlugin<MaritimeChokepointClient> {

    public static final String PLUGIN_ID = "maritime-chokepoint-mcp";
    public static final String PROP_NGA_MSI_URL = "nadia.prop.maritime.ngaMsiUrl";
    public static final String PROP_AISSTREAM_API_KEY = "nadia.prop.aisstream.apiKey";

    private static final HttpClientHolder<MaritimeChokepointClient> HOLDER = new HttpClientHolder<>(MaritimeChokepointClient::new);

    public MaritimeChokepointPlugin(PluginWrapper wrapper) {
        super(wrapper, HOLDER);
    }

    public static MaritimeChokepointClient getClient() {
        return HOLDER.getClient();
    }

    @Override
    protected Map<String, String> propertyDescriptions() {
        Map<String, String> props = new LinkedHashMap<>();
        props.put(PROP_NGA_MSI_URL, "Optional override URL for the NGA Maritime Safety Information broadcast warnings API (keyless by default).");
        props.put(PROP_AISSTREAM_API_KEY, "Optional AISStream.io API key for live WebSocket AIS vessel tracking integrations.");
        return props;
    }

    @Override
    protected String propertyCategoryTitle() {
        return "Plugin: Maritime Chokepoint MCP";
    }
}
