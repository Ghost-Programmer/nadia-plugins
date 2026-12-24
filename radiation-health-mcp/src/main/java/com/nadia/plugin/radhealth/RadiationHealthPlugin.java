package com.nadia.plugin.radhealth;

import com.nadia.app.plugin.api.AbstractHttpClientPlugin;
import com.nadia.app.plugin.api.HttpClientHolder;
import org.pf4j.PluginWrapper;
import java.util.LinkedHashMap;
import java.util.Map;

/** PF4J plugin lifecycle entry point for {@code radiation-health-mcp}. */
public class RadiationHealthPlugin extends AbstractHttpClientPlugin<RadiationHealthClient> {

    public static final String PLUGIN_ID = "radiation-health-mcp";
    public static final String PROP_SAFECAST_API_URL = "nadia.prop.safecast.apiUrl";
    public static final String PROP_WHO_DON_API_URL = "nadia.prop.who.donApiUrl";

    private static final HttpClientHolder<RadiationHealthClient> HOLDER = new HttpClientHolder<>(RadiationHealthClient::new);

    public RadiationHealthPlugin(PluginWrapper wrapper) {
        super(wrapper, HOLDER);
    }

    public static RadiationHealthClient getClient() {
        return HOLDER.getClient();
    }

    @Override
    protected Map<String, String> propertyDescriptions() {
        Map<String, String> props = new LinkedHashMap<>();
        props.put(PROP_SAFECAST_API_URL, "Optional override URL for the Safecast environmental radiation measurements API (keyless by default).");
        props.put(PROP_WHO_DON_API_URL, "Optional override URL for the WHO Disease Outbreak News (DON) JSON API (keyless by default).");
        return props;
    }

    @Override
    protected String propertyCategoryTitle() {
        return "Plugin: Radiation & Health Alerts MCP";
    }
}
