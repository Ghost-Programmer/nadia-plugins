package com.nadia.plugin.pa;

import com.nadia.app.plugin.api.NadiaPlugin;
import com.nadia.app.plugin.api.NadiaPluginContext;
import org.pf4j.PluginWrapper;

/**
 * PF4J {@link NadiaPlugin} entry point for the Personal Assistant &amp; Google Workspace plugin ({@code personal-assistant}).
 */
public class PersonalAssistantPlugin extends NadiaPlugin {

    public static final String PLUGIN_ID = "personal-assistant";

    public PersonalAssistantPlugin(PluginWrapper wrapper) {
        super(wrapper);
    }

    @Override
    protected void onStart(NadiaPluginContext context) {
        PersonalAssistantRuntime.getOrCreate(context);
        logger.info("[PersonalAssistantPlugin] Started Personal Assistant plugin (id='{}').", PLUGIN_ID);
    }

    @Override
    protected void onStop(NadiaPluginContext context) {
        PersonalAssistantRuntime.shutdownCurrent();
        logger.info("[PersonalAssistantPlugin] Stopped Personal Assistant plugin.");
    }
}
