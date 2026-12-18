package com.nadia.plugin.cdp;

import com.nadia.app.plugin.api.NadiaPluginContext;

/**
 * Shared singleton runtime holder for {@code chrome-devtools}.
 */
public final class ChromeDevToolsRuntime {

    private static volatile ChromeDevToolsRuntime instance;

    private final NadiaPluginContext context;
    private final ChromeDevToolsService cdpService;

    private ChromeDevToolsRuntime(NadiaPluginContext context) {
        this.context = context;
        this.cdpService = new ChromeDevToolsService();
    }

    public static synchronized ChromeDevToolsRuntime getOrCreate(NadiaPluginContext context) {
        if (instance == null) {
            instance = new ChromeDevToolsRuntime(context);
        }
        return instance;
    }

    public static synchronized void shutdownCurrent() {
        if (instance != null) {
            instance.cdpService.close();
            instance = null;
        }
    }

    public NadiaPluginContext getContext() {
        return context;
    }

    public ChromeDevToolsService getCdpService() {
        return cdpService;
    }
}
