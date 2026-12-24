package com.nadia.plugin.eurepoc;

import com.nadia.app.plugin.api.HttpClientHolder;
import com.nadia.app.plugin.api.NadiaPluginContext;

/** Singleton runtime managing the shared {@code HttpClient} and {@link EuRepoCClient} lifecycle. */
public final class EuRepoCRuntime {

    private static final EuRepoCRuntime INSTANCE = new EuRepoCRuntime();
    private final HttpClientHolder<EuRepoCClient> holder = new HttpClientHolder<>(EuRepoCClient::new);

    private EuRepoCRuntime() {}

    public static EuRepoCRuntime getInstance() { return INSTANCE; }
    public void initialize(NadiaPluginContext context) { holder.initialize(context); }
    public EuRepoCClient getClient() { return holder.getClient(); }
    public void shutdown() { holder.shutdown(); }
}
