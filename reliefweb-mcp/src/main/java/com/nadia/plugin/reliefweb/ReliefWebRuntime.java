package com.nadia.plugin.reliefweb;

import com.nadia.app.plugin.api.HttpClientHolder;
import com.nadia.app.plugin.api.NadiaPluginContext;

/** Singleton runtime managing the shared {@code HttpClient} and {@link ReliefWebClient} lifecycle. */
public final class ReliefWebRuntime {

    private static final ReliefWebRuntime INSTANCE = new ReliefWebRuntime();
    private final HttpClientHolder<ReliefWebClient> holder = new HttpClientHolder<>(ReliefWebClient::new);

    private ReliefWebRuntime() {}

    public static ReliefWebRuntime getInstance() { return INSTANCE; }
    public void initialize(NadiaPluginContext context) { holder.initialize(context); }
    public ReliefWebClient getClient() { return holder.getClient(); }
    public void shutdown() { holder.shutdown(); }
}
