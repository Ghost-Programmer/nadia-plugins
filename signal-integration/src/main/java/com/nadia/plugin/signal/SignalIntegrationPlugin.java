package com.nadia.plugin.signal;

import com.nadia.app.plugin.api.NadiaPlugin;
import com.nadia.app.plugin.api.NadiaPluginContext;
import org.pf4j.PluginWrapper;

import java.util.List;

/**
 * PF4J plugin entry point for {@code signal-integration}.
 */
public class SignalIntegrationPlugin extends NadiaPlugin {

    public static final String PLUGIN_ID = "signal-integration";
    public static final String PROP_API_URL = "nadia.prop.signal.api_url";
    public static final String PROP_SENDER_NUMBER = "nadia.prop.signal.sender_number";
    public static final String PROP_DEFAULT_RECIPIENT = "nadia.prop.signal.default_recipient";

    private static volatile NadiaPluginContext pluginContext;

    public SignalIntegrationPlugin(PluginWrapper wrapper) {
        super(wrapper);
    }

    @Override
    protected void onStart(NadiaPluginContext context) {
        pluginContext = context;
        if (context != null) {
            context.registerProperties(List.of(PROP_API_URL, PROP_SENDER_NUMBER, PROP_DEFAULT_RECIPIENT),
                    "Plugin: " + PLUGIN_ID);
        }
    }

    @Override
    protected void onStop(NadiaPluginContext context) {
        pluginContext = null;
    }

    public static NadiaPluginContext currentContext() {
        return pluginContext;
    }
}
