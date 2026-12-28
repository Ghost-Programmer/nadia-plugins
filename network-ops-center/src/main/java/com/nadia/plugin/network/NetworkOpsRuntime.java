package com.nadia.plugin.network;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.plugin.network.service.NetworkScannerService;
import com.nadia.plugin.network.service.NetworkScannerServiceImpl;
import com.nadia.plugin.network.service.PassiveNetworkListenerService;
import com.nadia.plugin.network.service.PassiveNetworkListenerServiceImpl;
import com.nadia.plugin.network.store.ApprovedNetworkStore;
import com.nadia.plugin.network.store.MacVendorStore;
import com.nadia.plugin.network.store.NetworkDeviceMetadataStore;

/**
 * Shared singleton runtime for {@code network-ops-center}.
 */
public final class NetworkOpsRuntime {

    public static final String DOCKABLE_ID = "network-ops-center";

    private static volatile NetworkOpsRuntime instance;

    private final NadiaPluginContext context;
    private final ApprovedNetworkStore approvedNetworkStore;
    private final MacVendorStore macVendorStore;
    private final NetworkDeviceMetadataStore deviceMetadataStore;
    private final NetworkScannerService networkScannerService;
    private final PassiveNetworkListenerService passiveListenerService;

    private NetworkOpsRuntime(NadiaPluginContext context) {
        this.context = context;
        this.approvedNetworkStore = new ApprovedNetworkStore(context);
        this.macVendorStore = new MacVendorStore(context);
        this.deviceMetadataStore = new NetworkDeviceMetadataStore(context);
        this.networkScannerService = new NetworkScannerServiceImpl(macVendorStore, approvedNetworkStore, context);
        this.passiveListenerService = new PassiveNetworkListenerServiceImpl(context, networkScannerService, approvedNetworkStore);
    }

    public static synchronized NetworkOpsRuntime getOrCreate(NadiaPluginContext context) {
        if (instance == null) {
            instance = new NetworkOpsRuntime(context);
        }
        return instance;
    }

    public static synchronized void shutdownCurrent() {
        if (instance != null) {
            try {
                instance.passiveListenerService.stop();
            } catch (Exception _) {}
            instance = null;
        }
    }

    public NadiaPluginContext getContext() {
        return context;
    }

    public ApprovedNetworkStore getApprovedNetworkStore() {
        return approvedNetworkStore;
    }

    public MacVendorStore getMacVendorStore() {
        return macVendorStore;
    }

    public NetworkDeviceMetadataStore getDeviceMetadataStore() {
        return deviceMetadataStore;
    }

    public NetworkScannerService getNetworkScannerService() {
        return networkScannerService;
    }

    public PassiveNetworkListenerService getPassiveListenerService() {
        return passiveListenerService;
    }
}
