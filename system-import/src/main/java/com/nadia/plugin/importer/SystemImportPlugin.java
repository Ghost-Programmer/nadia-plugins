package com.nadia.plugin.importer;

import com.nadia.app.plugin.api.NadiaPlugin;
import com.nadia.app.plugin.api.NadiaPluginContext;
import org.pf4j.PluginWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * PF4J plugin entry point for the Nadia <b>System Import</b> plugin ({@code system-import}).
 *
 * <p><b>Responsibility:</b> Reads verified Nadia System Export archives ({@code .zip}), requires
 * mandatory Human-in-the-Loop (HITL) approval via Nadia's Action Inbox, and restores configuration
 * files, System Settings, relational database tables, plugins + plugin data, procedural skills,
 * and specialist staff personas while reporting live step-by-step progress in a
 * Command-Palette-style overlay.</p>
 *
 * <p><b>Lifecycle &amp; Threading Model:</b> Started and stopped by PF4J on the host Spring thread;
 * caches a thread-safe reference to {@link NadiaPluginContext} for extension instances.</p>
 */
public class SystemImportPlugin extends NadiaPlugin {

    /** Canonical PF4J plugin identifier. */
    public static final String PLUGIN_ID = "system-import";

    /** SLF4J logger for plugin lifecycle events. */
    private static final Logger logger = LoggerFactory.getLogger(SystemImportPlugin.class);

    /** Active host context captured during {@link #start()}. */
    private static volatile NadiaPluginContext activeContext;

    /**
     * Constructs the PF4J plugin instance.
     *
     * @param wrapper PF4J plugin metadata wrapper
     */
    public SystemImportPlugin(PluginWrapper wrapper) {
        super(wrapper);
    }

    /**
     * Returns the most recently bound {@link NadiaPluginContext}, or {@code null} when stopped.
     *
     * @return active plugin context or {@code null}
     */
    public static NadiaPluginContext getActiveContext() {
        return activeContext;
    }

    /**
     * Starts the System Import plugin.
     */
    @Override
    public void start() {
        super.start();
        activeContext = getPluginContext();
        logger.info("[system-import] System Import plugin started.");
    }

    /**
     * Stops the System Import plugin and clears its cached host context reference.
     */
    @Override
    public void stop() {
        activeContext = null;
        logger.info("[system-import] System Import plugin stopped.");
        super.stop();
    }
}
