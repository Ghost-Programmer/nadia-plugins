package com.nadia.plugin.export;

import com.nadia.app.plugin.api.NadiaPlugin;
import com.nadia.app.plugin.api.NadiaPluginContext;
import org.pf4j.PluginWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * PF4J plugin entry point for the Nadia <b>System Export</b> plugin ({@code system-export}).
 *
 * <p><b>Responsibility:</b> Packages all Nadia System Settings, {@code ~/.nadia} configuration
 * files, relational database tables, installed plugins and plugin data, procedural skills, and
 * specialist staff personas into a checksum-verified portable {@code .zip} export archive.</p>
 *
 * <p><b>Lifecycle &amp; Threading Model:</b> Instantiated and started by PF4J on the host Spring
 * startup thread. Registers default export directory property metadata into Nadia's Settings -&gt;
 * Properties tab and stores a thread-safe static reference to the active {@link NadiaPluginContext}
 * for extension instances.</p>
 */
public class SystemExportPlugin extends NadiaPlugin {

    /** Canonical PF4J plugin identifier. */
    public static final String PLUGIN_ID = "system-export";

    /** Optional {@code nadia.prop.*} key specifying the default export output directory. */
    public static final String PROP_DEFAULT_EXPORT_DIR = "nadia.prop.system.export.defaultDir";

    /** SLF4J logger for plugin lifecycle events. */
    private static final Logger logger = LoggerFactory.getLogger(SystemExportPlugin.class);

    /** Active host context captured during {@link #start()} for extension lookups. */
    private static volatile NadiaPluginContext activeContext;

    /**
     * Constructs the PF4J plugin instance.
     *
     * @param wrapper PF4J plugin metadata wrapper
     */
    public SystemExportPlugin(PluginWrapper wrapper) {
        super(wrapper);
    }

    /**
     * Returns the most recently bound {@link NadiaPluginContext} for this plugin, or {@code null}
     * if the plugin is not currently started.
     *
     * @return active plugin context or {@code null}
     */
    public static NadiaPluginContext getActiveContext() {
        return activeContext;
    }

    /**
     * Starts the System Export plugin and registers its optional configuration property metadata.
     */
    @Override
    public void start() {
        super.start();
        NadiaPluginContext ctx = getPluginContext();
        activeContext = ctx;
        if (ctx != null) {
            Map<String, String> propDescs = new LinkedHashMap<>();
            propDescs.put(PROP_DEFAULT_EXPORT_DIR,
                    "Optional default folder where System Export saves backup archives (defaults to ~/.nadia/exports).");
            ctx.registerPropertiesWithDescriptions(propDescs, "Plugin: System Export");
        }
        logger.info("[system-export] System Export plugin started.");
    }

    /**
     * Stops the System Export plugin and clears its cached host context reference.
     */
    @Override
    public void stop() {
        activeContext = null;
        logger.info("[system-export] System Export plugin stopped.");
        super.stop();
    }
}
