package com.nadia.plugin.hue;

import com.nadia.app.annotation.NadiaTool;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaToolExtension;
import org.pf4j.Extension;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * PF4J {@link NadiaToolExtension} exposing Philips Hue smart lighting discovery, pairing,
 * room/light control, and visual alert tools.
 */
@Extension
public class PhilipsHueTool implements NadiaToolExtension {

    private static final Logger logger = LoggerFactory.getLogger(PhilipsHueTool.class);

    private final NadiaPluginContext context;
    private final PhilipsHueService overrideService;

    public PhilipsHueTool() {
        this(null, null);
    }

    public PhilipsHueTool(NadiaPluginContext context) {
        this(context, null);
    }

    PhilipsHueTool(PhilipsHueService overrideService) {
        this(null, overrideService);
    }

    private PhilipsHueTool(NadiaPluginContext context, PhilipsHueService overrideService) {
        this.context = context;
        this.overrideService = overrideService;
    }

    private PhilipsHueService hueService() {
        return overrideService != null ? overrideService : PhilipsHueRuntime.getOrCreate(context).getHueService();
    }

    @NadiaTool(description = "Discovers all Philips Hue Bridges located on the local network using mDNS (_hue._tcp.local) and cloud broker discovery.")
    public String discoverHueBridges() {
        try {
            List<PhilipsHueService.HueBridge> bridges = hueService().discoverBridges();
            if (bridges.isEmpty()) {
                return "No Philips Hue Bridges detected on the local subnet. Please verify that the Hue Bridge is powered on and connected to the same local network.";
            }
            StringBuilder sb = new StringBuilder("💡 Discovered Philips Hue Bridges (" + bridges.size() + "):\n\n");
            for (PhilipsHueService.HueBridge b : bridges) {
                sb.append(String.format("- **%s** (IP: `%s`, ID: `%s`, Model: `%s`, Paired: %s)\n",
                        b.name(), b.ip(), b.id(), b.model(), b.paired() ? "✅ Yes" : "❌ No (Requires Pairing)"));
            }
            if (!hueService().isConfigured()) {
                sb.append("\n👉 **Next Step**: Press the physical link button on top of your Hue Bridge, then call `pairHueBridge(bridgeIp)`.");
            }
            return sb.toString();
        } catch (Exception e) {
            logger.error("[PhilipsHueTool] Error discovering bridges", e);
            return "Error discovering Philips Hue Bridges: " + e.getMessage();
        }
    }

    @NadiaTool(description = "Pairs and authenticates with a Philips Hue Bridge using the physical link button. Call this within 30 seconds after pressing the big circular button on top of the bridge.")
    public String pairHueBridge(String bridgeIp) {
        try {
            PhilipsHueService.HuePairResult result = hueService().pair(bridgeIp);
            if (result.success()) {
                return "🎉 " + result.message() + "\nYou can now inspect and control lights using `listHueLights` and `setHueLightState`.";
            }
            return "⚠️ " + result.message();
        } catch (Exception e) {
            logger.error("[PhilipsHueTool] Error pairing with bridge at {}", bridgeIp, e);
            return "Error pairing with bridge at " + bridgeIp + ": " + e.getMessage();
        }
    }

    @NadiaTool(description = "Lists all connected Philips Hue lights, including light IDs, names, types, power state (ON/OFF), brightness percentages, active colors (Hex/XY), and reachability.")
    public String listHueLights() {
        PhilipsHueService svc = hueService();
        if (!svc.isConfigured()) {
            return "Philips Hue Bridge is not yet configured or paired. Please call `discoverHueBridges` and `pairHueBridge` first.";
        }
        try {
            List<PhilipsHueService.HueLight> lights = svc.getLights();
            if (lights.isEmpty()) {
                return "No lights found on Hue Bridge at " + svc.getBridgeIp() + ".";
            }
            StringBuilder sb = new StringBuilder("💡 Connected Philips Hue Lights (" + lights.size() + "):\n\n");
            for (PhilipsHueService.HueLight l : lights) {
                String stateIcon = l.on() ? "🟢 ON" : "⚪ OFF";
                String reachIcon = l.reachable() ? "📶 Reachable" : "⚠️ Unreachable";
                sb.append(String.format("- **[ID: %s] %s**: %s | Brightness: %d%% | Color: `%s` | %s\n",
                        l.id(), l.name(), stateIcon, l.brightness(), l.colorHex(), reachIcon));
            }
            return sb.toString();
        } catch (Exception e) {
            logger.error("[PhilipsHueTool] Error listing lights", e);
            return "Error listing Hue lights: " + e.getMessage();
        }
    }

    @NadiaTool(description = "Controls the power, brightness, color, and color temperature of a specific Philips Hue light. Parameters: lightId (e.g. '1', '2'), on (true/false), brightnessPercent (1-100), color (e.g. 'red', 'blue', 'warm white', 'cyan', 'relax', or hex '#FF00AA'), colorTempMirek (153-500).")
    public String setHueLightState(String lightId, Boolean on, Integer brightnessPercent, String color, Integer colorTempMirek) {
        PhilipsHueService svc = hueService();
        if (!svc.isConfigured()) {
            return "Philips Hue Bridge is not yet configured or paired.";
        }
        try {
            boolean ok = svc.setLightState(lightId, on, brightnessPercent, color, colorTempMirek, null);
            if (ok) {
                StringBuilder sb = new StringBuilder("✅ Light " + lightId + " updated: ");
                if (on != null) sb.append("Power=").append(on ? "ON " : "OFF ");
                if (brightnessPercent != null) sb.append("Brightness=").append(brightnessPercent).append("% ");
                if (color != null) sb.append("Color=").append(color).append(" ");
                if (colorTempMirek != null) sb.append("ColorTemp=").append(colorTempMirek).append("K ");
                return sb.toString().trim();
            }
            return "Failed to update light " + lightId + ". Please check if the light is reachable.";
        } catch (Exception e) {
            logger.error("[PhilipsHueTool] Error setting light state for {}", lightId, e);
            return "Error updating light " + lightId + ": " + e.getMessage();
        }
    }

    @NadiaTool(description = "Lists all rooms and group zones configured on the Philips Hue Bridge with member lights and on/off status.")
    public String listHueRooms() {
        PhilipsHueService svc = hueService();
        if (!svc.isConfigured()) {
            return "Philips Hue Bridge is not yet configured or paired.";
        }
        try {
            List<PhilipsHueService.HueRoom> rooms = svc.getRooms();
            if (rooms.isEmpty()) {
                return "No rooms configured on Hue Bridge at " + svc.getBridgeIp() + ".";
            }
            StringBuilder sb = new StringBuilder("🏠 Philips Hue Rooms & Zones (" + rooms.size() + "):\n\n");
            for (PhilipsHueService.HueRoom r : rooms) {
                String state = r.allOn() ? "🟢 All On" : (r.anyOn() ? "🟡 Some On" : "⚪ Off");
                sb.append(String.format("- **[ID: %s] %s** (%s): %s | Brightness: %d%% | Lights: %s\n",
                        r.id(), r.name(), r.type(), state, r.brightness(), String.join(", ", r.lightIds())));
            }
            return sb.toString();
        } catch (Exception e) {
            logger.error("[PhilipsHueTool] Error listing rooms", e);
            return "Error listing Hue rooms: " + e.getMessage();
        }
    }

    @NadiaTool(description = "Controls all lights inside an entire room or group zone simultaneously. Parameters: roomNameOrId (e.g. 'Living Room', 'Office', or group ID '1'), on (true/false), brightnessPercent (1-100), color (e.g. 'warm white', 'blue', '#00FF88').")
    public String setHueRoomState(String roomNameOrId, Boolean on, Integer brightnessPercent, String color) {
        PhilipsHueService svc = hueService();
        if (!svc.isConfigured()) {
            return "Philips Hue Bridge is not yet configured or paired.";
        }
        try {
            boolean ok = svc.setRoomState(roomNameOrId, on, brightnessPercent, color);
            if (ok) {
                return String.format("✅ Room '%s' updated (Power: %s, Brightness: %s, Color: %s).",
                        roomNameOrId,
                        on != null ? (on ? "ON" : "OFF") : "Unchanged",
                        brightnessPercent != null ? brightnessPercent + "%" : "Unchanged",
                        color != null ? color : "Unchanged");
            }
            return "Failed to update room '" + roomNameOrId + "'. Please check room name or ID.";
        } catch (Exception e) {
            logger.error("[PhilipsHueTool] Error setting room state for {}", roomNameOrId, e);
            return "Error updating room '" + roomNameOrId + "': " + e.getMessage();
        }
    }

    @NadiaTool(description = "Flashes or pulses Philips Hue lights as a visual alert for system notifications, task completions, build status, or alarms. Parameters: lightIdOrAll ('all' for all lights, or specific light ID like '1'), alertDuration ('short' for 1 pulse, 'long' for 15s pulse).")
    public String flashHueAlert(String lightIdOrAll, String alertDuration) {
        PhilipsHueService svc = hueService();
        if (!svc.isConfigured()) {
            return "Philips Hue Bridge is not yet configured or paired.";
        }
        try {
            boolean ok = svc.flashAlert(lightIdOrAll, alertDuration);
            if (ok) {
                return "🚨 Visual alert triggered on " + (lightIdOrAll != null ? lightIdOrAll : "all lights")
                        + " (" + (alertDuration != null ? alertDuration : "short") + ").";
            }
            return "Failed to trigger visual alert.";
        } catch (Exception e) {
            logger.error("[PhilipsHueTool] Error triggering flash alert", e);
            return "Error triggering visual alert: " + e.getMessage();
        }
    }
}
