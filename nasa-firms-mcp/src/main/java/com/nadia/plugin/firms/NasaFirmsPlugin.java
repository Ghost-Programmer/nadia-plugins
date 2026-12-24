package com.nadia.plugin.firms;

import com.nadia.app.plugin.api.AbstractHttpClientPlugin;
import com.nadia.app.plugin.api.HttpClientHolder;
import org.pf4j.PluginWrapper;
import java.util.LinkedHashMap;
import java.util.Map;

/** PF4J plugin lifecycle entry point for {@code nasa-firms-mcp}. */
public class NasaFirmsPlugin extends AbstractHttpClientPlugin<NasaFirmsClient> {

    public static final String PLUGIN_ID = "nasa-firms-mcp";
    public static final String PROP_FIRMS_API_KEY = "nadia.prop.nasa.firms.apiKey";
    public static final String PROP_EONET_API_URL = "nadia.prop.nasa.eonet.apiUrl";

    private static final HttpClientHolder<NasaFirmsClient> HOLDER = new HttpClientHolder<>(NasaFirmsClient::new);

    public NasaFirmsPlugin(PluginWrapper wrapper) {
        super(wrapper, HOLDER);
    }

    public static NasaFirmsClient getClient() {
        return HOLDER.getClient();
    }

    @Override
    protected Map<String, String> propertyDescriptions() {
        Map<String, String> props = new LinkedHashMap<>();
        props.put(PROP_FIRMS_API_KEY, "Free NASA FIRMS MAP_KEY for satellite active fire/thermal anomaly CSV queries (https://firms.modaps.eosdis.nasa.gov/api/area/).");
        props.put(PROP_EONET_API_URL, "Optional override base URL for the NASA EONET v3 natural events API (keyless by default).");
        return props;
    }

    @Override
    protected String propertyCategoryTitle() {
        return "Plugin: NASA FIRMS & EONET MCP";
    }
}
