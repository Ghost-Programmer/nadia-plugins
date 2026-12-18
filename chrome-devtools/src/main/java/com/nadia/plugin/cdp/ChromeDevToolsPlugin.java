package com.nadia.plugin.cdp;

import com.nadia.app.plugin.api.NadiaPlugin;
import com.nadia.app.plugin.api.NadiaPluginContext;
import org.pf4j.PluginWrapper;

/**
 * PF4J {@link NadiaPlugin} entry point for the Chrome DevTools browser automation plugin ({@code chrome-devtools}).
 */
public class ChromeDevToolsPlugin extends NadiaPlugin {

    public static final String PLUGIN_ID = "chrome-devtools";

    public ChromeDevToolsPlugin(PluginWrapper wrapper) {
        super(wrapper);
    }

    @Override
    protected void onStart(NadiaPluginContext context) {
        ChromeDevToolsRuntime.getOrCreate(context);
        logger.info("[ChromeDevToolsPlugin] Started Chrome DevTools plugin (id='{}').", PLUGIN_ID);
    }

    @Override
    protected void onStop(NadiaPluginContext context) {
        ChromeDevToolsRuntime.shutdownCurrent();
        logger.info("[ChromeDevToolsPlugin] Stopped Chrome DevTools plugin.");
    }
}
