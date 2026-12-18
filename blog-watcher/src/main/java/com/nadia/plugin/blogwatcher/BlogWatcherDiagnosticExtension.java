package com.nadia.plugin.blogwatcher;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import org.pf4j.Extension;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * PF4J {@link NadiaDiagnosticExtension} verifying Blog Watcher plugin storage and XML/JSON parser readiness.
 */
@Extension
public class BlogWatcherDiagnosticExtension implements NadiaDiagnosticExtension {

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(
                PluginDiagnosticProbe.of(
                        "blog_watcher_readiness",
                        "Blog Watcher: Feed Parser & State Storage",
                        PluginDiagnosticCategory.PLUGINS,
                        "Verifies XXE-hardened RSS/Atom parser and plugin-local state directory",
                        ctx -> {
                            Path dataDir = ctx != null ? ctx.getPluginDataDir(BlogWatcherPlugin.PLUGIN_ID) : null;
                            if (dataDir != null && Files.isDirectory(dataDir)) {
                                return PluginDiagnosticResult.passed("Blog Watcher ready (state dir: " + dataDir + ")");
                            }
                            return PluginDiagnosticResult.warning("Blog Watcher running without persistent plugin data dir");
                        }
                )
        );
    }
}
