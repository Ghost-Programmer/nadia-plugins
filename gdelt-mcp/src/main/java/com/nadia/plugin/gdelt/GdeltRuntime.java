package com.nadia.plugin.gdelt;

import com.nadia.app.plugin.api.HttpClientHolder;
import com.nadia.app.plugin.api.NadiaPluginContext;

/** Singleton runtime managing the shared {@code HttpClient} and {@link GdeltClient} lifecycle. */
public final class GdeltRuntime {

    private static final GdeltRuntime INSTANCE = new GdeltRuntime();
    private final HttpClientHolder<GdeltClient> holder = new HttpClientHolder<>(GdeltClient::new);

    private GdeltRuntime() {}

    public static GdeltRuntime getInstance() { return INSTANCE; }
    public void initialize(NadiaPluginContext context) { holder.initialize(context); }
    public GdeltClient getClient() { return holder.getClient(); }
    public void shutdown() { holder.shutdown(); }
}
