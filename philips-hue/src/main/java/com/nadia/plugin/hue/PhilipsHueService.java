package com.nadia.plugin.hue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nadia.app.plugin.api.NadiaPluginContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Service for discovery, pairing, and real-time control of local Philips Hue Bridges.
 * Uses the local Hue REST API (CLIP v1/v2) and CIE 1931 xy color math.
 */
public class PhilipsHueService {

    private static final Logger logger = LoggerFactory.getLogger(PhilipsHueService.class);

    public record HueBridge(String id, String ip, String name, String model, boolean paired) {}

    public record HueLight(
            String id,
            String name,
            String type,
            String modelId,
            boolean on,
            int brightness,
            String colorHex,
            double[] xy,
            Integer colorTemp,
            boolean reachable,
            String uniqueId
    ) {}

    public record HueRoom(
            String id,
            String name,
            String type,
            List<String> lightIds,
            boolean anyOn,
            boolean allOn,
            int brightness
    ) {}

    public record HuePairResult(boolean success, String username, String message) {}

    private final NadiaPluginContext context;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3))
            .build();

    private volatile String cachedBridgeIp;
    private volatile String cachedUsername;

    public PhilipsHueService(NadiaPluginContext context) {
        this.context = context;
        loadConfig();
    }

    private void loadConfig() {
        if (context != null) {
            String ip = context.getProperty(PhilipsHueRuntime.PROP_BRIDGE_IP, "");
            String user = context.getProperty(PhilipsHueRuntime.PROP_USERNAME, "");
            if (ip != null && !ip.isBlank()) {
                this.cachedBridgeIp = ip.trim();
            }
            if (user != null && !user.isBlank()) {
                this.cachedUsername = user.trim();
            }
        }
    }

    public synchronized void saveConfig(String bridgeIp, String username) {
        this.cachedBridgeIp = bridgeIp;
        this.cachedUsername = username;
        if (context != null) {
            if (bridgeIp != null) {
                context.setProperty(PhilipsHueRuntime.PROP_BRIDGE_IP, bridgeIp);
            }
            if (username != null) {
                context.setProperty(PhilipsHueRuntime.PROP_USERNAME, username);
            }
        }
    }

    public String getBridgeIp() {
        return cachedBridgeIp;
    }

    public String getUsername() {
        return cachedUsername;
    }

    public boolean isConfigured() {
        return cachedBridgeIp != null && !cachedBridgeIp.isBlank()
                && cachedUsername != null && !cachedUsername.isBlank();
    }

    public List<HueBridge> discoverBridges() {
        Map<String, HueBridge> discovered = new ConcurrentHashMap<>();
        ExecutorService pool = Executors.newFixedThreadPool(2);

        // 1. Cloud discovery broker (meethue)
        pool.submit(() -> {
            try {
                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create("https://discovery.meethue.com/"))
                        .timeout(Duration.ofSeconds(4))
                        .GET()
                        .build();
                HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
                if (resp.statusCode() == 200) {
                    JsonNode array = objectMapper.readTree(resp.body());
                    if (array.isArray()) {
                        for (JsonNode item : array) {
                            String id = item.path("id").asText("Unknown");
                            String ip = item.path("internalipaddress").asText();
                            if (ip != null && !ip.isBlank()) {
                                HueBridge bridge = probeBridge(ip, id);
                                if (bridge != null) discovered.put(ip, bridge);
                            }
                        }
                    }
                }
            } catch (Exception e) {
                logger.debug("[PhilipsHueService] Meethue cloud discovery skipped: {}", e.getMessage());
            }
        });

        // 2. mDNS discovery for _hue._tcp.local
        pool.submit(() -> {
            try {
                for (String ip : discoverMdnsHue()) {
                    HueBridge bridge = probeBridge(ip, "hue-" + ip.replace(".", "-"));
                    if (bridge != null) discovered.put(ip, bridge);
                }
            } catch (Exception e) {
                logger.debug("[PhilipsHueService] mDNS discovery skipped: {}", e.getMessage());
            }
        });

        pool.shutdown();
        try {
            pool.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }

        if (cachedBridgeIp != null && !discovered.containsKey(cachedBridgeIp)) {
            HueBridge configured = probeBridge(cachedBridgeIp, "configured-bridge");
            if (configured != null) {
                discovered.put(cachedBridgeIp, configured);
            }
        }

        List<HueBridge> result = new ArrayList<>(discovered.values());
        result.sort(Comparator.comparing(HueBridge::ip));
        return result;
    }

    private HueBridge probeBridge(String ip, String fallbackId) {
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create("http://" + ip + "/api/config"))
                    .timeout(Duration.ofSeconds(2))
                    .GET()
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() == 200) {
                JsonNode config = objectMapper.readTree(resp.body());
                String name = config.path("name").asText("Philips Hue Bridge");
                String bridgeId = config.path("bridgeid").asText(fallbackId);
                String modelId = config.path("modelid").asText("BSB002");
                boolean isPaired = (cachedBridgeIp != null && cachedBridgeIp.equals(ip) && cachedUsername != null);
                return new HueBridge(bridgeId, ip, name, modelId, isPaired);
            }
        } catch (Exception ignored) {}
        return null;
    }

    private List<String> discoverMdnsHue() {
        List<String> ips = new ArrayList<>();
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setSoTimeout(300);
            byte[] query = buildDnsPtrQuery("_hue._tcp.local");
            InetAddress group = InetAddress.getByName("224.0.0.251");
            DatagramPacket packet = new DatagramPacket(query, query.length, group, 5353);
            socket.send(packet);

            byte[] buf = new byte[2048];
            long deadline = System.currentTimeMillis() + 350;
            while (System.currentTimeMillis() < deadline) {
                try {
                    DatagramPacket response = new DatagramPacket(buf, buf.length);
                    socket.receive(response);
                    String respIp = response.getAddress().getHostAddress();
                    if (!ips.contains(respIp)) {
                        ips.add(respIp);
                    }
                } catch (SocketTimeoutException e) {
                    break;
                }
            }
        } catch (Exception ignored) {}
        return ips;
    }

    private byte[] buildDnsPtrQuery(String domain) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(baos);
        dos.writeShort(0);
        dos.writeShort(0);
        dos.writeShort(1);
        dos.writeShort(0);
        dos.writeShort(0);
        dos.writeShort(0);
        for (String part : domain.split("\\.")) {
            byte[] bytes = part.getBytes(StandardCharsets.UTF_8);
            dos.writeByte(bytes.length);
            dos.write(bytes);
        }
        dos.writeByte(0);
        dos.writeShort(12);
        dos.writeShort(1);
        dos.flush();
        return baos.toByteArray();
    }

    public HuePairResult pair(String bridgeIp) {
        if (bridgeIp == null || bridgeIp.isBlank()) {
            return new HuePairResult(false, null, "Bridge IP address is required.");
        }
        try {
            String json = objectMapper.writeValueAsString(Map.of("devicetype", "nadia_assistant#desktop"));
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create("http://" + bridgeIp + "/api"))
                    .timeout(Duration.ofSeconds(4))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json))
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() == 200) {
                JsonNode array = objectMapper.readTree(resp.body());
                if (array.isArray() && !array.isEmpty()) {
                    JsonNode first = array.get(0);
                    if (first.has("success")) {
                        String username = first.path("success").path("username").asText();
                        saveConfig(bridgeIp, username);
                        return new HuePairResult(true, username, "Successfully paired with Philips Hue Bridge at " + bridgeIp + "!");
                    } else if (first.has("error")) {
                        int errorType = first.path("error").path("type").asInt();
                        String desc = first.path("error").path("description").asText();
                        if (errorType == 101) {
                            return new HuePairResult(false, null, "Link button not pressed. Please press the big physical button on top of your Philips Hue Bridge and try again.");
                        }
                        return new HuePairResult(false, null, "Hue Error: " + desc);
                    }
                }
            }
        } catch (Exception e) {
            logger.error("[PhilipsHueService] Error pairing with bridge at {}", bridgeIp, e);
            return new HuePairResult(false, null, "Failed to connect to Hue Bridge at " + bridgeIp + ": " + e.getMessage());
        }
        return new HuePairResult(false, null, "Unexpected response from Hue Bridge.");
    }

    public List<HueLight> getLights() {
        List<HueLight> lights = new ArrayList<>();
        if (!isConfigured()) {
            return lights;
        }
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create("http://" + cachedBridgeIp + "/api/" + cachedUsername + "/lights"))
                    .timeout(Duration.ofSeconds(4))
                    .GET()
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() == 200) {
                JsonNode root = objectMapper.readTree(resp.body());
                Iterator<Map.Entry<String, JsonNode>> fields = root.fields();
                while (fields.hasNext()) {
                    Map.Entry<String, JsonNode> entry = fields.next();
                    String id = entry.getKey();
                    JsonNode lNode = entry.getValue();
                    String name = lNode.path("name").asText("Light " + id);
                    String type = lNode.path("type").asText("Extended color light");
                    String modelId = lNode.path("modelid").asText("Unknown");
                    String uniqueId = lNode.path("uniqueid").asText("");
                    JsonNode state = lNode.path("state");
                    boolean on = state.path("on").asBoolean(false);
                    int rawBri = state.path("bri").asInt(254);
                    int brightnessPct = (int) Math.round((rawBri / 254.0) * 100);
                    double[] xy = new double[]{0.3127, 0.3290};
                    JsonNode xyNode = state.path("xy");
                    if (xyNode.isArray() && xyNode.size() >= 2) {
                        xy[0] = xyNode.get(0).asDouble();
                        xy[1] = xyNode.get(1).asDouble();
                    }
                    Integer ct = state.has("ct") ? state.path("ct").asInt() : null;
                    boolean reachable = state.path("reachable").asBoolean(true);
                    String colorHex = xyToRgbHex(xy[0], xy[1], on ? rawBri : 0);
                    lights.add(new HueLight(id, name, type, modelId, on, brightnessPct, colorHex, xy, ct, reachable, uniqueId));
                }
            }
        } catch (Exception e) {
            logger.error("[PhilipsHueService] Error fetching lights from bridge {}", cachedBridgeIp, e);
        }
        lights.sort(Comparator.comparing(HueLight::id));
        return lights;
    }

    public List<HueRoom> getRooms() {
        List<HueRoom> rooms = new ArrayList<>();
        if (!isConfigured()) {
            return rooms;
        }
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create("http://" + cachedBridgeIp + "/api/" + cachedUsername + "/groups"))
                    .timeout(Duration.ofSeconds(4))
                    .GET()
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() == 200) {
                JsonNode root = objectMapper.readTree(resp.body());
                Iterator<Map.Entry<String, JsonNode>> fields = root.fields();
                while (fields.hasNext()) {
                    Map.Entry<String, JsonNode> entry = fields.next();
                    String id = entry.getKey();
                    JsonNode gNode = entry.getValue();
                    String name = gNode.path("name").asText("Room " + id);
                    String type = (gNode.has("class") && !gNode.path("class").asText().isBlank())
                            ? gNode.path("class").asText()
                            : gNode.path("type").asText("Room");
                    List<String> lightIds = new ArrayList<>();
                    JsonNode lightsArray = gNode.path("lights");
                    if (lightsArray.isArray()) {
                        for (JsonNode lid : lightsArray) {
                            lightIds.add(lid.asText());
                        }
                    }
                    JsonNode stateNode = gNode.path("state");
                    boolean anyOn = stateNode.path("any_on").asBoolean(false);
                    boolean allOn = stateNode.path("all_on").asBoolean(false);
                    JsonNode actionNode = gNode.path("action");
                    int bri = (int) Math.round((actionNode.path("bri").asInt(254) / 254.0) * 100);
                    rooms.add(new HueRoom(id, name, type, lightIds, anyOn, allOn, bri));
                }
            }
        } catch (Exception e) {
            logger.error("[PhilipsHueService] Error fetching rooms from bridge {}", cachedBridgeIp, e);
        }
        rooms.sort(Comparator.comparing(HueRoom::name));
        return rooms;
    }

    public boolean setLightState(String lightId, Boolean on, Integer brightnessPct, String colorHexOrName, Integer colorTempMirek, String alert) {
        if (!isConfigured() || lightId == null || lightId.isBlank()) {
            return false;
        }
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            if (on != null) body.put("on", on);
            if (brightnessPct != null) {
                int bri = Math.max(1, Math.min(254, (int) Math.round((brightnessPct / 100.0) * 254)));
                body.put("bri", bri);
            }
            if (colorHexOrName != null && !colorHexOrName.isBlank()) {
                double[] xy = resolveColorToXy(colorHexOrName);
                if (xy != null) body.put("xy", xy);
            }
            if (colorTempMirek != null) {
                body.put("ct", Math.max(153, Math.min(500, colorTempMirek)));
            }
            if (alert != null && !alert.isBlank()) body.put("alert", alert);

            String json = objectMapper.writeValueAsString(body);
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create("http://" + cachedBridgeIp + "/api/" + cachedUsername + "/lights/" + lightId + "/state"))
                    .timeout(Duration.ofSeconds(3))
                    .header("Content-Type", "application/json")
                    .PUT(HttpRequest.BodyPublishers.ofString(json))
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            return resp.statusCode() == 200 && resp.body().contains("success");
        } catch (Exception e) {
            logger.error("[PhilipsHueService] Error setting light {} state", lightId, e);
            return false;
        }
    }

    public boolean setRoomState(String roomIdOrName, Boolean on, Integer brightnessPct, String colorHexOrName) {
        return setRoomState(roomIdOrName, on, brightnessPct, colorHexOrName, null);
    }

    public boolean setRoomState(String roomIdOrName, Boolean on, Integer brightnessPct, String colorHexOrName, String alert) {
        if (!isConfigured() || roomIdOrName == null || roomIdOrName.isBlank()) {
            return false;
        }
        String targetGroupId = roomIdOrName;
        if (!Character.isDigit(roomIdOrName.charAt(0))) {
            for (HueRoom r : getRooms()) {
                if (r.name().equalsIgnoreCase(roomIdOrName) || r.name().toLowerCase().contains(roomIdOrName.toLowerCase())) {
                    targetGroupId = r.id();
                    break;
                }
            }
        }
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            if (on != null) body.put("on", on);
            if (brightnessPct != null) {
                int bri = Math.max(1, Math.min(254, (int) Math.round((brightnessPct / 100.0) * 254)));
                body.put("bri", bri);
            }
            if (colorHexOrName != null && !colorHexOrName.isBlank()) {
                double[] xy = resolveColorToXy(colorHexOrName);
                if (xy != null) body.put("xy", xy);
            }
            if (alert != null && !alert.isBlank()) body.put("alert", alert);

            String json = objectMapper.writeValueAsString(body);
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create("http://" + cachedBridgeIp + "/api/" + cachedUsername + "/groups/" + targetGroupId + "/action"))
                    .timeout(Duration.ofSeconds(3))
                    .header("Content-Type", "application/json")
                    .PUT(HttpRequest.BodyPublishers.ofString(json))
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            return resp.statusCode() == 200 && resp.body().contains("success");
        } catch (Exception e) {
            logger.error("[PhilipsHueService] Error setting room {} state", roomIdOrName, e);
            return false;
        }
    }

    public boolean flashAlert(String lightIdOrAll, String alertType) {
        String alert = (alertType != null && alertType.equalsIgnoreCase("long")) ? "lselect" : "select";
        if (lightIdOrAll == null || lightIdOrAll.equalsIgnoreCase("all") || lightIdOrAll.isBlank()) {
            boolean r1 = setRoomState("0", true, null, null, alert);
            boolean r2 = setLightState("0", null, null, null, null, alert);
            return r1 || r2;
        }
        return setLightState(lightIdOrAll, true, null, null, null, alert);
    }

    public boolean stopAlert(String lightIdOrAll) {
        if (lightIdOrAll == null || lightIdOrAll.equalsIgnoreCase("all") || lightIdOrAll.isBlank()) {
            boolean r1 = setRoomState("0", null, null, null, "none");
            boolean r2 = setLightState("0", null, null, null, null, "none");
            return r1 || r2;
        }
        return setLightState(lightIdOrAll, null, null, null, null, "none");
    }

    public static double[] rgbToXy(int red, int green, int blue) {
        double r = red / 255.0;
        double g = green / 255.0;
        double b = blue / 255.0;
        r = (r > 0.04045) ? Math.pow((r + 0.055) / 1.055, 2.4) : (r / 12.92);
        g = (g > 0.04045) ? Math.pow((g + 0.055) / 1.055, 2.4) : (g / 12.92);
        b = (b > 0.04045) ? Math.pow((b + 0.055) / 1.055, 2.4) : (b / 12.92);
        double X = r * 0.664511 + g * 0.154324 + b * 0.162028;
        double Y = r * 0.283881 + g * 0.668433 + b * 0.047685;
        double Z = r * 0.000088 + g * 0.072310 + b * 0.986039;
        double sum = X + Y + Z;
        if (sum == 0) return new double[]{0.3127, 0.3290};
        return new double[]{Math.round((X / sum) * 10000.0) / 10000.0, Math.round((Y / sum) * 10000.0) / 10000.0};
    }

    public static String xyToRgbHex(double x, double y, int bri) {
        if (bri <= 0) return "#000000";
        double z = 1.0 - x - y;
        double Y = bri / 254.0;
        double X = (Y / y) * x;
        double Z = (Y / y) * z;
        double r = X * 3.2406 - Y * 1.5372 - Z * 0.4986;
        double g = -X * 0.9689 + Y * 1.8758 + Z * 0.0415;
        double b = X * 0.0557 - Y * 0.2040 + Z * 1.0570;
        r = (r <= 0.0031308) ? 12.92 * r : 1.055 * Math.pow(r, 1.0 / 2.4) - 0.055;
        g = (g <= 0.0031308) ? 12.92 * g : 1.055 * Math.pow(g, 1.0 / 2.4) - 0.055;
        b = (b <= 0.0031308) ? 12.92 * b : 1.055 * Math.pow(b, 1.0 / 2.4) - 0.055;
        int ir = Math.max(0, Math.min(255, (int) Math.round(r * 255)));
        int ig = Math.max(0, Math.min(255, (int) Math.round(g * 255)));
        int ib = Math.max(0, Math.min(255, (int) Math.round(b * 255)));
        return String.format("#%02X%02X%02X", ir, ig, ib);
    }

    public static double[] resolveColorToXy(String colorStr) {
        if (colorStr == null || colorStr.isBlank()) return null;
        String lower = colorStr.trim().toLowerCase();
        return switch (lower) {
            case "red", "crimson" -> rgbToXy(255, 0, 0);
            case "green", "lime" -> rgbToXy(0, 255, 0);
            case "blue" -> rgbToXy(0, 0, 255);
            case "cyan", "aqua" -> rgbToXy(0, 255, 255);
            case "magenta", "pink" -> rgbToXy(255, 0, 255);
            case "yellow" -> rgbToXy(255, 255, 0);
            case "orange" -> rgbToXy(255, 140, 0);
            case "purple", "violet" -> rgbToXy(138, 43, 226);
            case "warm white", "warm" -> new double[]{0.4578, 0.4100};
            case "cool white", "cold white" -> new double[]{0.3127, 0.3290};
            case "daylight" -> new double[]{0.3457, 0.3585};
            case "candlelight", "relax" -> new double[]{0.5267, 0.4133};
            case "concentrate" -> new double[]{0.3695, 0.3723};
            default -> {
                if (lower.startsWith("#") && (lower.length() == 7 || lower.length() == 4)) {
                    try {
                        int r, g, b;
                        if (lower.length() == 7) {
                            r = Integer.parseInt(lower.substring(1, 3), 16);
                            g = Integer.parseInt(lower.substring(3, 5), 16);
                            b = Integer.parseInt(lower.substring(5, 7), 16);
                        } else {
                            r = Integer.parseInt(lower.substring(1, 2) + lower.substring(1, 2), 16);
                            g = Integer.parseInt(lower.substring(2, 3) + lower.substring(2, 3), 16);
                            b = Integer.parseInt(lower.substring(3, 4) + lower.substring(3, 4), 16);
                        }
                        yield rgbToXy(r, g, b);
                    } catch (Exception ignored) {}
                }
                yield null;
            }
        };
    }
}
