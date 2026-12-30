package com.nadia.plugin.network;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.plugin.network.service.DockerMonitorService;
import com.nadia.plugin.network.service.NetworkScannerService;
import com.nadia.plugin.network.service.NetworkScannerServiceImpl;
import com.nadia.plugin.network.service.NocEventBus;
import com.nadia.plugin.network.service.PassiveNetworkListenerService;
import com.nadia.plugin.network.service.PassiveNetworkListenerServiceImpl;
import com.nadia.plugin.network.service.SpringDiscoveryService;
import com.nadia.plugin.network.store.ApprovedNetworkStore;
import com.nadia.plugin.network.store.DirectSpringServerStore;
import com.nadia.plugin.network.store.MacVendorStore;
import com.nadia.plugin.network.store.NetworkDeviceMetadataStore;
import com.nadia.plugin.network.store.SpringDiscoveryStore;

/**
 * Shared singleton runtime for {@code network-ops-center}, owning LAN discovery stores,
 * zero-trust approval state, passive mDNS/SSDP listeners, and Spring Discovery/Actuator services.
 */
public final class NetworkOpsRuntime {

    /** BentoFX dockable identifier for the Network Operations Center workspace. */
    public static final String DOCKABLE_ID = "network-ops-center";

    /** Active singleton runtime instance. */
    private static volatile NetworkOpsRuntime instance;

    /** Host plugin context provided by Nadia. */
    private final NadiaPluginContext context;
    /** Store for zero-trust approved LAN subnets. */
    private final ApprovedNetworkStore approvedNetworkStore;
    /** Store for MAC OUI hardware vendor prefixes. */
    private final MacVendorStore macVendorStore;
    /** Store for operator-assigned device nicknames and trust flags. */
    private final NetworkDeviceMetadataStore deviceMetadataStore;
    /** Store for configured Spring Discovery Servers and Actuator credentials. */
    private final SpringDiscoveryStore springDiscoveryStore;
    /** Store for directly configured standalone Spring Actuator servers. */
    private final DirectSpringServerStore directSpringServerStore;
    /** Active LAN scanner and zero-trust guard service. */
    private final NetworkScannerService networkScannerService;
    /** Passive mDNS/SSDP network event listener. */
    private final PassiveNetworkListenerService passiveListenerService;
    /** Spring service discovery and Actuator telemetry client service. */
    private final SpringDiscoveryService springDiscoveryService;
    /** Local Docker CLI container discovery and telemetry service. */
    private final DockerMonitorService dockerMonitorService;
    /** Centralized NOC event bus forwarding events to UI listeners and Nadia's staff event bus. */
    private final NocEventBus nocEventBus;

    /**
     * Initializes the shared NOC runtime and all plugin-local stores and services.
     *
     * @param context optional host plugin context
     */
    private NetworkOpsRuntime(NadiaPluginContext context) {
        this.context = context;
        this.approvedNetworkStore = new ApprovedNetworkStore(context);
        this.macVendorStore = new MacVendorStore(context);
        this.deviceMetadataStore = new NetworkDeviceMetadataStore(context);
        this.springDiscoveryStore = new SpringDiscoveryStore(context);
        this.directSpringServerStore = new DirectSpringServerStore(context);
        this.networkScannerService = new NetworkScannerServiceImpl(macVendorStore, approvedNetworkStore, context);
        this.passiveListenerService = new PassiveNetworkListenerServiceImpl(context, networkScannerService, approvedNetworkStore);
        this.nocEventBus = new NocEventBus(context);
        this.springDiscoveryService = new SpringDiscoveryService(springDiscoveryStore, directSpringServerStore);
        this.springDiscoveryService.setEventBus(nocEventBus);
        this.dockerMonitorService = new DockerMonitorService();
        this.dockerMonitorService.setEventBus(nocEventBus);
        this.nocEventBus.bindMonitoredSystemsSources(this.springDiscoveryService, this.dockerMonitorService);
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

    /**
     * Returns the passive mDNS/SSDP network listener service.
     *
     * @return passive listener service
     */
    public PassiveNetworkListenerService getPassiveListenerService() {
        return passiveListenerService;
    }

    /**
     * Returns the Spring Discovery Server configuration store.
     *
     * @return Spring discovery store
     */
    public SpringDiscoveryStore getSpringDiscoveryStore() {
        return springDiscoveryStore;
    }

    /**
     * Returns the Spring Discovery and Actuator telemetry service.
     *
     * @return Spring discovery service
     */
    public SpringDiscoveryService getSpringDiscoveryService() {
        return springDiscoveryService;
    }

    /**
     * Returns the local Docker CLI container monitor service.
     *
     * @return Docker monitor service
     */
    public DockerMonitorService getDockerMonitorService() {
        return dockerMonitorService;
    }

    /**
     * Returns the shared {@link NocEventBus} for NOC lifecycle, action, deployment, and telemetry events.
     *
     * @return NOC event bus
     */
    public NocEventBus getNocEventBus() {
        return nocEventBus;
    }
}
