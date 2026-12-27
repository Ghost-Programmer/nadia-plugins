package com.nadia.plugin.discord;

import com.nadia.app.plugin.api.NadiaPlugin;
import com.nadia.app.plugin.api.NadiaPluginContext;
import org.pf4j.PluginWrapper;

import java.util.List;

/**
 * PF4J plugin entry point for {@code discord-integration}.
 */
public class DiscordIntegrationPlugin extends NadiaPlugin {

    public static final String PLUGIN_ID = "discord-integration";
    public static final String PROP_WEBHOOK_URL = "nadia.prop.discord.webhook_url";
    public static final String PROP_CHANNEL_LABEL = "nadia.prop.discord.channel_label";

    private static volatile NadiaPluginContext pluginContext;

    public DiscordIntegrationPlugin(PluginWrapper wrapper) {
        super(wrapper);
    }

    @Override
    protected void onStart(NadiaPluginContext context) {
        pluginContext = context;
        if (context != null) {
            context.registerProperties(List.of(PROP_WEBHOOK_URL, PROP_CHANNEL_LABEL), "Plugin: " + PLUGIN_ID);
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
