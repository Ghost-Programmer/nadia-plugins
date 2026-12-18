package com.nadia.plugin.hue;

import com.nadia.app.plugin.api.NadiaPluginContext;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Shared singleton runtime holder for the {@code philips-hue} PF4J plugin.
 */
public final class PhilipsHueRuntime {

    public static final String PLUGIN_ID = "philips-hue";
    public static final String DOCKABLE_ID = "philips-hue";

    public static final String PROP_BRIDGE_IP = "nadia.prop.hue.bridgeIp";
    public static final String PROP_USERNAME = "nadia.prop.hue.username";

    private static volatile PhilipsHueRuntime instance;

    private final NadiaPluginContext context;
    private final PhilipsHueService hueService;

    private PhilipsHueRuntime(NadiaPluginContext context) {
        this.context = context;
        if (context != null) {
            Map<String, String> props = new LinkedHashMap<>();
            props.put(PROP_BRIDGE_IP, "Local IP address of the paired Philips Hue Bridge (e.g., 192.168.1.50).");
            props.put(PROP_USERNAME, "Paired Philips Hue Bridge local API username token.");
            context.registerPropertiesWithDescriptions(props, "Plugin: Philips Hue");
        }
        this.hueService = new PhilipsHueService(context);
    }

    public static synchronized PhilipsHueRuntime getOrCreate(NadiaPluginContext context) {
        if (instance == null) {
            instance = new PhilipsHueRuntime(context);
        }
        return instance;
    }

    public static synchronized void shutdownCurrent() {
        instance = null;
    }

    public NadiaPluginContext getContext() {
        return context;
    }

    public PhilipsHueService getHueService() {
        return hueService;
    }
}
