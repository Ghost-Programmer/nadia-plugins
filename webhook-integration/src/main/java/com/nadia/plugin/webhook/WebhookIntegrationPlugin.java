package com.nadia.plugin.webhook;

import com.nadia.app.plugin.api.NadiaPlugin;
import com.nadia.app.plugin.api.NadiaPluginContext;
import org.pf4j.PluginWrapper;

import java.util.List;

/**
 * PF4J plugin entry point for {@code webhook-integration}.
 */
public class WebhookIntegrationPlugin extends NadiaPlugin {

    public static final String PLUGIN_ID = "webhook-integration";
    public static final String PROP_OUTBOUND_URL = "nadia.prop.webhook.outbound_url";
    public static final String PROP_AUTH_HEADER = "nadia.prop.webhook.auth_header";

    private static volatile NadiaPluginContext pluginContext;

    public WebhookIntegrationPlugin(PluginWrapper wrapper) {
        super(wrapper);
    }

    @Override
    protected void onStart(NadiaPluginContext context) {
        pluginContext = context;
        if (context != null) {
            context.registerProperties(List.of(PROP_OUTBOUND_URL, PROP_AUTH_HEADER), "Plugin: " + PLUGIN_ID);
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
