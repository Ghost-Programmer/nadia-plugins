package com.nadia.plugin.whatsapp;

import com.nadia.app.plugin.api.NadiaPlugin;
import com.nadia.app.plugin.api.NadiaPluginContext;
import org.pf4j.PluginWrapper;

import java.util.List;

/**
 * PF4J plugin entry point for {@code whatsapp-integration}.
 */
public class WhatsAppIntegrationPlugin extends NadiaPlugin {

    public static final String PLUGIN_ID = "whatsapp-integration";
    public static final String PROP_BRIDGE_URL = "nadia.prop.whatsapp.bridge_url";
    public static final String PROP_API_TOKEN = "nadia.prop.whatsapp.api_token";
    public static final String PROP_DEFAULT_RECIPIENT = "nadia.prop.whatsapp.default_recipient";

    private static volatile NadiaPluginContext pluginContext;

    public WhatsAppIntegrationPlugin(PluginWrapper wrapper) {
        super(wrapper);
    }

    @Override
    protected void onStart(NadiaPluginContext context) {
        pluginContext = context;
        if (context != null) {
            context.registerProperties(List.of(PROP_BRIDGE_URL, PROP_API_TOKEN, PROP_DEFAULT_RECIPIENT),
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
