package com.nadia.plugin.cloudflare;

import com.nadia.app.plugin.api.HttpClientHolder;
import com.nadia.app.plugin.api.NadiaPluginContext;

/** Singleton runtime managing the shared {@code HttpClient} and {@link CloudflareRadarClient} lifecycle. */
public final class CloudflareRadarRuntime {

    private static final CloudflareRadarRuntime INSTANCE = new CloudflareRadarRuntime();
    private final HttpClientHolder<CloudflareRadarClient> holder = new HttpClientHolder<>(CloudflareRadarClient::new);

    private CloudflareRadarRuntime() {}

    public static CloudflareRadarRuntime getInstance() { return INSTANCE; }
    public void initialize(NadiaPluginContext context) { holder.initialize(context); }
    public CloudflareRadarClient getClient() { return holder.getClient(); }
    public void shutdown() { holder.shutdown(); }
}
