package com.nadia.plugin.cisa;

import com.nadia.app.plugin.api.HttpClientHolder;
import com.nadia.app.plugin.api.NadiaPluginContext;

/** Singleton runtime managing the shared {@code HttpClient} and {@link CisaKevClient} lifecycle. */
public final class CisaKevRuntime {

    private static final CisaKevRuntime INSTANCE = new CisaKevRuntime();
    private final HttpClientHolder<CisaKevClient> holder = new HttpClientHolder<>(CisaKevClient::new);

    private CisaKevRuntime() {}

    public static CisaKevRuntime getInstance() { return INSTANCE; }
    public void initialize(NadiaPluginContext context) { holder.initialize(context); }
    public CisaKevClient getClient() { return holder.getClient(); }
    public void shutdown() { holder.shutdown(); }
}
