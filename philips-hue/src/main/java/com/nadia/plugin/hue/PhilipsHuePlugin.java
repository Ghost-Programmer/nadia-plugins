package com.nadia.plugin.hue;

import com.nadia.app.plugin.api.NadiaPlugin;
import com.nadia.app.plugin.api.NadiaPluginContext;
import org.pf4j.PluginWrapper;

/**
 * PF4J {@link NadiaPlugin} entry point for the Philips Hue Smart Lighting plugin ({@code philips-hue}).
 */
public class PhilipsHuePlugin extends NadiaPlugin {

    public PhilipsHuePlugin(PluginWrapper wrapper) {
        super(wrapper);
    }

    @Override
    protected void onStart(NadiaPluginContext context) {
        PhilipsHueRuntime.getOrCreate(context);
        logger.info("[PhilipsHuePlugin] Started Philips Hue Smart Lighting plugin (id='{}').", PhilipsHueRuntime.PLUGIN_ID);
    }

    @Override
    protected void onStop(NadiaPluginContext context) {
        PhilipsHueRuntime.shutdownCurrent();
        logger.info("[PhilipsHuePlugin] Stopped Philips Hue Smart Lighting plugin.");
    }
}
