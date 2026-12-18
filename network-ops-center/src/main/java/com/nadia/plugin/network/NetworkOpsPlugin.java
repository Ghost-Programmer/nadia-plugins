package com.nadia.plugin.network;

import com.nadia.app.plugin.api.NadiaPlugin;
import com.nadia.app.plugin.api.NadiaPluginContext;
import org.pf4j.PluginWrapper;

/**
 * PF4J {@link NadiaPlugin} entry point for the Network Operations Center plugin ({@code network-ops-center}).
 */
public class NetworkOpsPlugin extends NadiaPlugin {

    public static final String PLUGIN_ID = "network-ops-center";

    public NetworkOpsPlugin(PluginWrapper wrapper) {
        super(wrapper);
    }

    @Override
    protected void onStart(NadiaPluginContext context) {
        NetworkOpsRuntime.getOrCreate(context);
        logger.info("[NetworkOpsPlugin] Started Network Operations Center plugin (id='{}').", PLUGIN_ID);
    }

    @Override
    protected void onStop(NadiaPluginContext context) {
        NetworkOpsRuntime.shutdownCurrent();
        logger.info("[NetworkOpsPlugin] Stopped Network Operations Center plugin.");
    }
}
