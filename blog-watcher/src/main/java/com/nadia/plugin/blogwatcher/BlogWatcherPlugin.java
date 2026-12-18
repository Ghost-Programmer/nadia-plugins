package com.nadia.plugin.blogwatcher;

import com.nadia.app.plugin.api.NadiaPlugin;
import com.nadia.app.plugin.api.NadiaPluginContext;
import org.pf4j.PluginWrapper;

/**
 * PF4J {@link NadiaPlugin} entry point for the Blog &amp; RSS Watcher plugin ({@code blog-watcher}).
 */
public class BlogWatcherPlugin extends NadiaPlugin {

    public static final String PLUGIN_ID = "blog-watcher";

    public BlogWatcherPlugin(PluginWrapper wrapper) {
        super(wrapper);
    }

    @Override
    protected void onStart(NadiaPluginContext context) {
        if (context != null) {
            context.getPluginDataDir(PLUGIN_ID);
        }
        logger.info("[BlogWatcherPlugin] Started Blog & RSS Watcher plugin (id='{}').", PLUGIN_ID);
    }

    @Override
    protected void onStop(NadiaPluginContext context) {
        logger.info("[BlogWatcherPlugin] Stopped Blog & RSS Watcher plugin.");
    }
}
