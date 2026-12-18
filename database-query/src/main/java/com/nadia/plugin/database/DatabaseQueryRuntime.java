package com.nadia.plugin.database;

import com.nadia.app.plugin.api.NadiaPluginContext;

/**
 * Shared runtime holder for {@code database-query}.
 */
public final class DatabaseQueryRuntime {

    private static volatile DatabaseQueryRuntime instance;

    private final NadiaPluginContext context;
    private final DatabaseConnectionService connectionService;

    private DatabaseQueryRuntime(NadiaPluginContext context) {
        this.context = context;
        this.connectionService = new DatabaseConnectionService(context);
    }

    public static synchronized DatabaseQueryRuntime getOrCreate(NadiaPluginContext context) {
        if (instance == null) {
            instance = new DatabaseQueryRuntime(context);
        }
        return instance;
    }

    public static synchronized void shutdownCurrent() {
        instance = null;
    }

    public NadiaPluginContext getContext() {
        return context;
    }

    public DatabaseConnectionService getConnectionService() {
        return connectionService;
    }
}
