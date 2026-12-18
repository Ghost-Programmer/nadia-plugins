package com.nadia.plugin.bambu;

import com.nadia.app.plugin.api.NadiaPlugin;
import com.nadia.app.plugin.api.NadiaPluginContext;
import org.pf4j.PluginWrapper;

/**
 * PF4J {@link NadiaPlugin} entry point for the Bambu Lab 3D Printer Hub plugin ({@code bambu-printer}).
 */
public class BambuPlugin extends NadiaPlugin {

    public static final String PLUGIN_ID = "bambu-printer";

    public BambuPlugin(PluginWrapper wrapper) {
        super(wrapper);
    }

    @Override
    protected void onStart(NadiaPluginContext context) {
        BambuRuntime.getOrCreate(context);
        logger.info("[BambuPlugin] Started Bambu Lab 3D Printer Hub plugin (id='{}').", PLUGIN_ID);
    }

    @Override
    protected void onStop(NadiaPluginContext context) {
        BambuRuntime.shutdownCurrent();
        logger.info("[BambuPlugin] Stopped Bambu Lab 3D Printer Hub plugin.");
    }
}
