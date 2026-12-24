package com.nadia.plugin.acled;

import com.nadia.app.plugin.api.HttpClientHolder;
import com.nadia.app.plugin.api.NadiaPluginContext;

/** Singleton runtime managing the shared {@code HttpClient} and {@link AcledClient} lifecycle. */
public final class AcledRuntime {

    private static final AcledRuntime INSTANCE = new AcledRuntime();
    private final HttpClientHolder<AcledClient> holder = new HttpClientHolder<>(AcledClient::new);

    private AcledRuntime() {}

    public static AcledRuntime getInstance() { return INSTANCE; }
    public void initialize(NadiaPluginContext context) { holder.initialize(context); }
    public AcledClient getClient() { return holder.getClient(); }
    public void shutdown() { holder.shutdown(); }
}
