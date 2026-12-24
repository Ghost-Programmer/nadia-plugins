package com.nadia.plugin.energy;

import com.nadia.app.plugin.api.AbstractHttpClientPlugin;
import com.nadia.app.plugin.api.HttpClientHolder;
import org.pf4j.PluginWrapper;
import java.util.LinkedHashMap;
import java.util.Map;

/** PF4J plugin lifecycle entry point for {@code energy-grid-mcp}. */
public class EnergyGridPlugin extends AbstractHttpClientPlugin<EnergyGridClient> {

    public static final String PLUGIN_ID = "energy-grid-mcp";
    public static final String PROP_EIA_API_KEY = "nadia.prop.eia.apiKey";
    public static final String PROP_GIE_API_KEY = "nadia.prop.gie.apiKey";
    public static final String PROP_ENTSOE_TOKEN = "nadia.prop.entsoe.token";

    private static final HttpClientHolder<EnergyGridClient> HOLDER = new HttpClientHolder<>(EnergyGridClient::new);

    public EnergyGridPlugin(PluginWrapper wrapper) {
        super(wrapper, HOLDER);
    }

    public static EnergyGridClient getClient() {
        return HOLDER.getClient();
    }

    @Override
    protected Map<String, String> propertyDescriptions() {
        Map<String, String> props = new LinkedHashMap<>();
        props.put(PROP_EIA_API_KEY, "Free U.S. Energy Information Administration (EIA) v2 API key for oil, natural gas, and electricity series.");
        props.put(PROP_GIE_API_KEY, "Free GIE AGSI+ API key (x-key header) for European Union natural gas storage fill levels.");
        props.put(PROP_ENTSOE_TOKEN, "Free ENTSO-E Transparency Platform security token for European electrical grid load and generation telemetry.");
        return props;
    }

    @Override
    protected String propertyCategoryTitle() {
        return "Plugin: Energy & Power Grid MCP";
    }
}
