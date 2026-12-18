package com.nadia.plugin.wordpress;

import com.nadia.app.plugin.api.NadiaPluginContext;

/**
 * Shared runtime holder for {@code wordpress-connector}.
 */
public final class WordpressRuntime {

    private static volatile WordpressRuntime instance;

    private final NadiaPluginContext context;
    private final WordpressConnectionService connectionService;

    private WordpressRuntime(NadiaPluginContext context) {
        this.context = context;
        this.connectionService = new WordpressConnectionService(context);
    }

    public static synchronized WordpressRuntime getOrCreate(NadiaPluginContext context) {
        if (instance == null) {
            instance = new WordpressRuntime(context);
        }
        return instance;
    }

    public static synchronized void shutdownCurrent() {
        instance = null;
    }

    public NadiaPluginContext getContext() {
        return context;
    }

    public WordpressConnectionService getConnectionService() {
        return connectionService;
    }
}
