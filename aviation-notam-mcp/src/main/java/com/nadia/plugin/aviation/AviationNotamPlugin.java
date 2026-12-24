package com.nadia.plugin.aviation;

import com.nadia.app.plugin.api.AbstractHttpClientPlugin;
import com.nadia.app.plugin.api.HttpClientHolder;
import org.pf4j.PluginWrapper;
import java.util.LinkedHashMap;
import java.util.Map;

/** PF4J plugin lifecycle entry point for {@code aviation-notam-mcp}. */
public class AviationNotamPlugin extends AbstractHttpClientPlugin<AviationNotamClient> {

    public static final String PLUGIN_ID = "aviation-notam-mcp";
    public static final String PROP_NOTAM_CLIENT_ID = "nadia.prop.faa.notam.clientId";
    public static final String PROP_NOTAM_CLIENT_SECRET = "nadia.prop.faa.notam.clientSecret";
    public static final String PROP_ADSB_MIL_URL = "nadia.prop.adsb.militaryUrl";

    private static final HttpClientHolder<AviationNotamClient> HOLDER = new HttpClientHolder<>(AviationNotamClient::new);

    public AviationNotamPlugin(PluginWrapper wrapper) {
        super(wrapper, HOLDER);
    }

    public static AviationNotamClient getClient() {
        return HOLDER.getClient();
    }

    @Override
    protected Map<String, String> propertyDescriptions() {
        Map<String, String> props = new LinkedHashMap<>();
        props.put(PROP_NOTAM_CLIENT_ID, "FAA API Portal client_id for official NOTAM search queries (https://api.faa.gov/).");
        props.put(PROP_NOTAM_CLIENT_SECRET, "FAA API Portal client_secret paired with faa.notam.clientId.");
        props.put(PROP_ADSB_MIL_URL, "Optional override URL for the public military ADS-B feed (defaults to https://api.adsb.lol/v2/mil, keyless).");
        return props;
    }

    @Override
    protected String propertyCategoryTitle() {
        return "Plugin: Aviation & NOTAM MCP";
    }
}
