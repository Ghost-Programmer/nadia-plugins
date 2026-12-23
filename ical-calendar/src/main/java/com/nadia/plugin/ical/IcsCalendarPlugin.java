package com.nadia.plugin.ical;

import com.nadia.app.plugin.api.NadiaPlugin;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.plugin.ical.service.IcsFileService;
import org.pf4j.PluginWrapper;

/**
 * PF4J plugin entrypoint for Nadia's iCalendar ({@code .ics} / {@code .ical}) viewer, editor,
 * Project Files integration, and AI calendar tools.
 */
public final class IcsCalendarPlugin extends NadiaPlugin {

    public static final String PLUGIN_ID = "ical-calendar";

    private static volatile IcsFileService sharedFileService;
    private static volatile NadiaPluginContext currentPluginContext;

    public IcsCalendarPlugin(PluginWrapper wrapper) {
        super(wrapper);
    }

    @Override
    public void start() {
        super.start();
        currentPluginContext = getPluginContext();
    }

    @Override
    public void stop() {
        sharedFileService = null;
        currentPluginContext = null;
        super.stop();
    }

    public static NadiaPluginContext getCurrentPluginContext() {
        return currentPluginContext;
    }

    public static synchronized IcsFileService getOrCreateFileService(NadiaPluginContext context) {
        if (context != null) {
            currentPluginContext = context;
        }
        if (sharedFileService == null) {
            sharedFileService = new IcsFileService(currentPluginContext);
        }
        return sharedFileService;
    }
}
