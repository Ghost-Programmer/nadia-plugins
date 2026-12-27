package com.nadia.plugin.telegram;

import com.nadia.app.plugin.api.NadiaPlugin;
import com.nadia.app.plugin.api.NadiaPluginContext;
import org.pf4j.PluginWrapper;

import java.util.List;

/**
 * PF4J plugin entry point for {@code telegram-integration}.
 */
public class TelegramIntegrationPlugin extends NadiaPlugin {

    public static final String PLUGIN_ID = "telegram-integration";
    public static final String PROP_BOT_TOKEN = "nadia.prop.telegram.bot_token";
    public static final String PROP_CHAT_ID = "nadia.prop.telegram.chat_id";

    private static volatile NadiaPluginContext pluginContext;

    public TelegramIntegrationPlugin(PluginWrapper wrapper) {
        super(wrapper);
    }

    @Override
    protected void onStart(NadiaPluginContext context) {
        pluginContext = context;
        if (context != null) {
            context.registerProperties(List.of(PROP_BOT_TOKEN, PROP_CHAT_ID), "Plugin: " + PLUGIN_ID);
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
