package com.nadia.plugin.database;

import com.nadia.app.plugin.api.NadiaPlugin;
import com.nadia.app.plugin.api.NadiaPluginContext;
import org.pf4j.PluginWrapper;

/**
 * PF4J {@link NadiaPlugin} entry point for the External Database Query plugin ({@code database-query}).
 */
public class DatabaseQueryPlugin extends NadiaPlugin {

    public static final String PLUGIN_ID = "database-query";

    public DatabaseQueryPlugin(PluginWrapper wrapper) {
        super(wrapper);
    }

    @Override
    protected void onStart(NadiaPluginContext context) {
        DatabaseQueryRuntime.getOrCreate(context);
        logger.info("[DatabaseQueryPlugin] Started External Database Query plugin (id='{}').", PLUGIN_ID);
    }

    @Override
    protected void onStop(NadiaPluginContext context) {
        DatabaseQueryRuntime.shutdownCurrent();
        logger.info("[DatabaseQueryPlugin] Stopped External Database Query plugin.");
    }
}
