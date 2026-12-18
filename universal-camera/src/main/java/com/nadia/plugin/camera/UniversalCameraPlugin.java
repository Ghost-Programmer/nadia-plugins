package com.nadia.plugin.camera;

import com.nadia.app.plugin.api.NadiaPlugin;
import com.nadia.app.plugin.api.NadiaPluginContext;
import org.pf4j.PluginWrapper;

/**
 * PF4J {@link NadiaPlugin} entry point for the Universal Camera &amp; Emeet Pixy plugin ({@code universal-camera}).
 */
public class UniversalCameraPlugin extends NadiaPlugin {

    public static final String PLUGIN_ID = "universal-camera";

    public UniversalCameraPlugin(PluginWrapper wrapper) {
        super(wrapper);
    }

    @Override
    protected void onStart(NadiaPluginContext context) {
        UniversalCameraRuntime.getOrCreate(context);
        logger.info("[UniversalCameraPlugin] Started Universal Camera & Emeet Pixy plugin (id='{}').", PLUGIN_ID);
    }

    @Override
    protected void onStop(NadiaPluginContext context) {
        UniversalCameraRuntime.shutdownCurrent();
        logger.info("[UniversalCameraPlugin] Stopped Universal Camera & Emeet Pixy plugin.");
    }
}
