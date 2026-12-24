package com.nadia.plugin.macrotrade;

import com.nadia.app.plugin.api.AbstractHttpClientPlugin;
import com.nadia.app.plugin.api.HttpClientHolder;
import org.pf4j.PluginWrapper;
import java.util.LinkedHashMap;
import java.util.Map;

/** PF4J plugin lifecycle entry point for {@code macro-trade-mcp}. */
public class MacroTradePlugin extends AbstractHttpClientPlugin<MacroTradeClient> {

    public static final String PLUGIN_ID = "macro-trade-mcp";
    public static final String PROP_FRED_API_KEY = "nadia.prop.fred.apiKey";
    public static final String PROP_IMF_API_KEY = "nadia.prop.imf.apiKey";
    public static final String PROP_WTO_API_KEY = "nadia.prop.wto.apiKey";

    private static final HttpClientHolder<MacroTradeClient> HOLDER = new HttpClientHolder<>(MacroTradeClient::new);

    public MacroTradePlugin(PluginWrapper wrapper) {
        super(wrapper, HOLDER);
    }

    public static MacroTradeClient getClient() {
        return HOLDER.getClient();
    }

    @Override
    protected Map<String, String> propertyDescriptions() {
        Map<String, String> props = new LinkedHashMap<>();
        props.put(PROP_FRED_API_KEY, "Free Federal Reserve Economic Data (FRED) API key for CPI, GDP, interest rates, and macro series.");
        props.put(PROP_IMF_API_KEY, "Optional IMF API subscription key (Ocp-Apim-Subscription-Key) for IMF macroeconomic indicator queries.");
        props.put(PROP_WTO_API_KEY, "Free World Trade Organization (WTO) Timeseries API subscription key for bilateral trade and tariff queries.");
        return props;
    }

    @Override
    protected String propertyCategoryTitle() {
        return "Plugin: Macro & Trade MCP";
    }
}
