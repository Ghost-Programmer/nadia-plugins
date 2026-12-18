package com.nadia.plugin.wordpress;

import com.nadia.app.plugin.api.NadiaPlugin;
import com.nadia.app.plugin.api.NadiaPluginContext;
import org.pf4j.PluginWrapper;

/**
 * PF4J {@link NadiaPlugin} entry point for the WordPress Connector plugin ({@code wordpress-connector}).
 */
public class WordpressPlugin extends NadiaPlugin {

    public static final String PLUGIN_ID = "wordpress-connector";

    public WordpressPlugin(PluginWrapper wrapper) {
        super(wrapper);
    }

    @Override
    protected void onStart(NadiaPluginContext context) {
        WordpressRuntime.getOrCreate(context);
        logger.info("[WordpressPlugin] Started WordPress Connector plugin (id='{}').", PLUGIN_ID);
    }

    @Override
    protected void onStop(NadiaPluginContext context) {
        WordpressRuntime.shutdownCurrent();
        logger.info("[WordpressPlugin] Stopped WordPress Connector plugin.");
    }
}
