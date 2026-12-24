package com.nadia.plugin.factcheck;

import com.nadia.app.plugin.api.AbstractHttpClientPlugin;
import com.nadia.app.plugin.api.HttpClientHolder;
import org.pf4j.PluginWrapper;
import java.util.LinkedHashMap;
import java.util.Map;

/** PF4J plugin lifecycle entry point for {@code factcheck-mcp}. */
public class FactCheckPlugin extends AbstractHttpClientPlugin<FactCheckClient> {

    public static final String PLUGIN_ID = "factcheck-mcp";
    public static final String PROP_API_KEY = "nadia.prop.google.factcheck.apiKey";

    private static final HttpClientHolder<FactCheckClient> HOLDER = new HttpClientHolder<>(FactCheckClient::new);

    public FactCheckPlugin(PluginWrapper wrapper) {
        super(wrapper, HOLDER);
    }

    public static FactCheckClient getClient() {
        return HOLDER.getClient();
    }

    @Override
    protected Map<String, String> propertyDescriptions() {
        Map<String, String> props = new LinkedHashMap<>();
        props.put(PROP_API_KEY, "Google Cloud API key with Fact Check Tools API enabled for verifying breaking claims and published fact-checks.");
        return props;
    }

    @Override
    protected String propertyCategoryTitle() {
        return "Plugin: Google Fact Check MCP";
    }
}
