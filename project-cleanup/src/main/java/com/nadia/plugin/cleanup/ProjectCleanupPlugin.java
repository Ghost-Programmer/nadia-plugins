package com.nadia.plugin.cleanup;

import com.nadia.app.plugin.api.NadiaPlugin;
import com.nadia.app.plugin.api.NadiaPluginContext;
import org.pf4j.PluginWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * PF4J plugin entry point for the Nadia <b>Project Cleanup</b> plugin ({@code project-cleanup}).
 *
 * <p><b>Responsibility:</b> Scans Nadia's Project Files ({@code ~/.nadia/session} and active
 * project workspace), sorts directories by date last accessed, displays created/modified/accessed
 * timestamps for files, and allows users to select folders and files across directories for safe
 * batch deletion.</p>
 *
 * <p><b>Lifecycle &amp; Threading Model:</b> Started and stopped by PF4J on the host Spring thread;
 * caches a thread-safe reference to {@link NadiaPluginContext} for extension instances.</p>
 */
public class ProjectCleanupPlugin extends NadiaPlugin {

    /** Canonical PF4J plugin identifier. */
    public static final String PLUGIN_ID = "project-cleanup";

    /** SLF4J logger for plugin lifecycle events. */
    private static final Logger logger = LoggerFactory.getLogger(ProjectCleanupPlugin.class);

    /** Active host context captured during {@link #start()}. */
    private static volatile NadiaPluginContext activeContext;

    /**
     * Constructs the PF4J plugin instance.
     *
     * @param wrapper PF4J plugin metadata wrapper
     */
    public ProjectCleanupPlugin(PluginWrapper wrapper) {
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
     * Starts the Project Cleanup plugin.
     */
    @Override
    public void start() {
        super.start();
        activeContext = getPluginContext();
        logger.info("[project-cleanup] Project Cleanup plugin started.");
    }

    /**
     * Stops the Project Cleanup plugin and clears its cached host context reference.
     */
    @Override
    public void stop() {
        activeContext = null;
        logger.info("[project-cleanup] Project Cleanup plugin stopped.");
        super.stop();
    }
}
