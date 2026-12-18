package com.nadia.plugin.docker;

import com.nadia.app.plugin.api.NadiaPlugin;
import com.nadia.app.plugin.api.NadiaPluginContext;
import org.pf4j.PluginWrapper;

/**
 * PF4J {@link NadiaPlugin} entry point for the Docker Management plugin ({@code docker-manager}).
 */
public class DockerPlugin extends NadiaPlugin {

    public static final String PLUGIN_ID = "docker-manager";

    public DockerPlugin(PluginWrapper wrapper) {
        super(wrapper);
    }

    @Override
    protected void onStart(NadiaPluginContext context) {
        logger.info("[DockerPlugin] Started Docker Management plugin (id='{}').", PLUGIN_ID);
    }

    @Override
    protected void onStop(NadiaPluginContext context) {
        logger.info("[DockerPlugin] Stopped Docker Management plugin.");
    }
}
