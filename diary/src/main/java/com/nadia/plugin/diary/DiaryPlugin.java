package com.nadia.plugin.diary;

import com.nadia.app.plugin.api.NadiaPlugin;
import com.nadia.app.plugin.api.NadiaPluginContext;
import org.pf4j.PluginWrapper;

/**
 * PF4J plugin lifecycle entry point for the {@code diary} plugin.
 *
 * <p>Initializes the per-user {@link DiaryRuntime} storage directory upon plugin startup
 * and releases runtime listeners when the plugin stops.</p>
 */
public class DiaryPlugin extends NadiaPlugin {

    /** Unique PF4J plugin identifier matching the Gradle subproject name. */
    public static final String PLUGIN_ID = "diary";

    /**
     * Constructs the {@code DiaryPlugin} with its PF4J {@link PluginWrapper}.
     *
     * @param wrapper PF4J plugin wrapper
     */
    public DiaryPlugin(PluginWrapper wrapper) {
        super(wrapper);
    }

    /**
     * Initializes the {@link DiaryRuntime} with the host {@link NadiaPluginContext}.
     *
     * @param context host Nadia plugin context
     */
    @Override
    protected void onStart(NadiaPluginContext context) {
        DiaryRuntime.getInstance().initialize(context);
    }

    /**
     * Cleans up {@link DiaryRuntime} listeners on plugin shutdown.
     *
     * @param context host Nadia plugin context
     */
    @Override
    protected void onStop(NadiaPluginContext context) {
        DiaryRuntime.getInstance().shutdown();
    }
}
