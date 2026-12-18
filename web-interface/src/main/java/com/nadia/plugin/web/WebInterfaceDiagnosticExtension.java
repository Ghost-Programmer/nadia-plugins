package com.nadia.plugin.web;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import com.nadia.plugin.web.config.WebInterfaceConfig;
import com.nadia.plugin.web.server.WebInterfaceServer;
import org.pf4j.Extension;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * PF4J {@link NadiaDiagnosticExtension} contributing embedded HTTP/HTTPS server health and
 * static web asset diagnostics for the {@code web-interface} plugin.
 */
@Extension
public class WebInterfaceDiagnosticExtension implements NadiaDiagnosticExtension {

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(
                PluginDiagnosticProbe.of(
                        "http_server",
                        "Web Interface: Embedded Server",
                        PluginDiagnosticCategory.EXTERNAL,
                        "Verifies Web Interface configuration, listening state, bound port, and connected clients",
                        this::probeServer
                ),
                PluginDiagnosticProbe.of(
                        "web_assets",
                        "Web Interface: Static Assets & Session Store",
                        PluginDiagnosticCategory.PLUGINS,
                        "Verifies extracted browser UI assets (index.html, app.css, app.js) and chat session store",
                        this::probeAssets
                )
        );
    }

    /**
     * Checks {@link WebInterfaceServer} binding and runtime status.
     *
     * @param context host {@link NadiaPluginContext}
     * @return structured diagnostic outcome
     */
    private PluginDiagnosticResult probeServer(NadiaPluginContext context) {
        WebInterfaceRuntime runtime = WebInterfaceRuntime.getInstance();
        WebInterfaceServer server = runtime.getServer();
        WebInterfaceConfig config = server != null && server.getActiveConfig() != null
                ? server.getActiveConfig()
                : (context != null ? WebInterfaceConfig.load(context) : runtime.loadCurrentConfig());

        if (config == null || !config.enabled()) {
            return PluginDiagnosticResult.skipped(
                    "Web Interface server is disabled in Settings",
                    "Set " + WebInterfaceConfig.PROP_ENABLED + "=true to enable the browser chat server.");
        }

        if (server != null && server.isRunning()) {
            String details = "Primary URL: " + server.getPrimaryUrl()
                    + "\nBound Port: " + server.getActualBoundPort()
                    + "\nProtocol: " + (config.tlsEnabled() ? "https" : "http")
                    + "\nConnected Clients: " + server.getConnectedClientCount();
            return PluginDiagnosticResult.passed(
                    "Web Interface listening at " + server.getPrimaryUrl(),
                    details);
        }

        String lastErr = server != null ? server.getLastErrorMessage() : null;
        if (lastErr != null && !lastErr.isBlank()) {
            return PluginDiagnosticResult.failed("Web Interface server failed to start: " + lastErr, lastErr);
        }
        return PluginDiagnosticResult.warning(
                "Web Interface is enabled but server is not currently running",
                "Configured host: " + config.host() + ", port: " + config.port());
    }

    /**
     * Checks the extracted static web assets directory and in-memory session store.
     *
     * @param context host {@link NadiaPluginContext}
     * @return passed if assets and session store are ready, warning if assets are not yet extracted
     */
    private PluginDiagnosticResult probeAssets(NadiaPluginContext context) {
        WebInterfaceRuntime runtime = WebInterfaceRuntime.getInstance();
        boolean storeReady = runtime.getSessionStore() != null;
        if (!storeReady) {
            return PluginDiagnosticResult.failed("WebChatSessionStore is unavailable");
        }
        if (context == null) {
            return PluginDiagnosticResult.passed("WebChatSessionStore operational (no host context for asset path check)");
        }
        Path webDir = context.getPluginDataDir(WebInterfaceRuntime.PLUGIN_ID).resolve("web");
        boolean hasIndex = Files.isRegularFile(webDir.resolve("index.html"));
        boolean hasCss = Files.isRegularFile(webDir.resolve("app.css"));
        boolean hasJs = Files.isRegularFile(webDir.resolve("app.js"));
        String details = "Web Assets Dir: " + webDir.toAbsolutePath()
                + "\nindex.html: " + hasIndex + ", app.css: " + hasCss + ", app.js: " + hasJs;
        if (hasIndex && hasCss && hasJs) {
            return PluginDiagnosticResult.passed("Web Interface static assets and session store verified", details);
        }
        return PluginDiagnosticResult.warning("One or more extracted Web Interface assets are missing", details);
    }
}
