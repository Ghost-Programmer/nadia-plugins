package com.nadia.plugin.hue;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaUiExtension;
import com.nadia.app.plugin.api.PluginDeviceCardDescriptor;
import com.nadia.app.plugin.api.PluginDockableDescriptor;
import com.nadia.plugin.hue.PhilipsHueService.HueBridge;
import com.nadia.plugin.hue.PhilipsHueService.HueLight;
import com.nadia.plugin.hue.PhilipsHueService.HuePairResult;
import com.nadia.plugin.hue.PhilipsHueService.HueRoom;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ColorPicker;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Slider;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import org.pf4j.Extension;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * PF4J {@link NadiaUiExtension} contributing the interactive {@link PhilipsHuePanel}
 * dockable and live per-light device cards (name/room, on/off, dimmer slider, color picker)
 * to Nadia's unified {@code 🏠 Smart Home & Devices} hub.
 */
@Extension
public class PhilipsHueUiExtension implements NadiaUiExtension {

    /**
     * Resolves a localized string via {@link NadiaPluginContext#translate(String, Object...)},
     * falling back to {@code fallback} when no context is bound or the key is undefined.
     *
     * @param ctx      optional host plugin context
     * @param key      i18n message key
     * @param fallback default English label when translation is unavailable
     * @return localized string or fallback
     */
    private static String tr(NadiaPluginContext ctx, String key, String fallback) {
        if (ctx == null) return fallback;
        String resolved = ctx.translate(key);
        return (resolved == null || resolved.equals(key)) ? fallback : resolved;
    }

    @Override
    public Optional<PluginDockableDescriptor> createDockableWindow(NadiaPluginContext context) {
        PhilipsHueRuntime runtime = PhilipsHueRuntime.getOrCreate(context);
        return Optional.of(new PluginDockableDescriptor(
                PhilipsHueRuntime.DOCKABLE_ID,
                tr(context, "plugin.hue.title", "💡 Philips Hue"),
                "center-right",
                () -> {
                    PhilipsHuePanel panel = new PhilipsHuePanel(runtime.getHueService());
                    ScrollPane scroll = new ScrollPane(panel);
                    scroll.setFitToWidth(true);
                    scroll.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
                    return scroll;
                }));
    }

    /**
     * Pushes one interactive device card per paired Philips Hue light directly onto Nadia's
     * Smart Home &amp; Devices Hub with room label, On/Off toggle, brightness dimmer slider,
     * and live RGB color picker.
     *
     * @param context host {@link NadiaPluginContext}
     * @return list of per-light {@link PluginDeviceCardDescriptor} instances
     */
    @Override
    public List<PluginDeviceCardDescriptor> createDeviceCards(NadiaPluginContext context) {
        PhilipsHueRuntime runtime = PhilipsHueRuntime.getOrCreate(context);
        PhilipsHueService hueService = runtime.getHueService();
        if (!hueService.isConfigured()) {
            return List.of(createBridgeConnectCard(context, hueService, "Not paired"));
        }

        List<HueLight> lights;
        List<HueRoom> rooms;
        try {
            lights = hueService.getLights();
            rooms = hueService.getRooms();
        } catch (Exception ex) {
            return List.of(createBridgeConnectCard(context, hueService, "Bridge unreachable (" + hueService.getBridgeIp() + ")"));
        }
        if (lights == null || lights.isEmpty()) {
            return List.of(createBridgeConnectCard(context, hueService, "Bridge paired (" + hueService.getBridgeIp() + ") • No lights found"));
        }

        // Map each light ID to its room name for card subtitle display
        Map<String, String> lightToRoom = new HashMap<>();
        if (rooms != null) {
            for (HueRoom room : rooms) {
                if (room.lightIds() != null) {
                    for (String lid : room.lightIds()) {
                        lightToRoom.put(lid, room.name());
                    }
                }
            }
        }

        List<PluginDeviceCardDescriptor> cards = new ArrayList<>();
        for (HueLight light : lights) {
            String roomName = lightToRoom.getOrDefault(light.id(), "Philips Hue");
            cards.add(new PluginDeviceCardDescriptor(
                    "hue-light-" + light.id(),
                    "💡",
                    light.name(),
                    roomName + (light.reachable() ? "" : " • Offline"),
                    "Lighting",
                    () -> buildHueLightCardBody(hueService, light)
            ));
        }
        return cards;
    }

    /**
     * Builds the interactive control body for an individual Philips Hue light card.
     *
     * @param hueService Hue bridge API service
     * @param light      light snapshot
     * @return JavaFX {@link VBox} with power toggle, dimmer slider, and color picker
     */
    private static VBox buildHueLightCardBody(PhilipsHueService hueService, HueLight light) {
        ToggleButton powerBtn = new ToggleButton(light.on() ? "💡 ON" : "⚫ OFF");
        powerBtn.setSelected(light.on());
        stylePowerBtn(powerBtn, light.on());

        Label briValueLbl = new Label(light.brightness() + "%");
        briValueLbl.setStyle("-fx-text-fill: #cbd5e1; -fx-font-size: 11px; -fx-font-weight: bold; -fx-min-width: 34;");

        Slider briSlider = new Slider(1, 100, Math.max(1, light.brightness()));
        HBox.setHgrow(briSlider, Priority.ALWAYS);

        Color initialColor = Color.GOLD;
        if (light.colorHex() != null && !light.colorHex().isBlank()) {
            try {
                initialColor = Color.web(light.colorHex());
            } catch (Exception ignored) {
                initialColor = Color.GOLD;
            }
        }
        ColorPicker colorPicker = new ColorPicker(initialColor);
        colorPicker.setPrefWidth(105);

        Label feedbackLbl = new Label(light.reachable() ? "Ready" : "Unreachable");
        feedbackLbl.setStyle("-fx-text-fill: #94a3b8; -fx-font-size: 10.5px;");

        powerBtn.setOnAction(e -> {
            boolean turnOn = powerBtn.isSelected();
            stylePowerBtn(powerBtn, turnOn);
            powerBtn.setText(turnOn ? "💡 ON" : "⚫ OFF");
            Thread.ofVirtual().name("hue-card-power").start(() -> {
                boolean ok = hueService.setLightState(light.id(), turnOn, null, null, null, null);
                Platform.runLater(() -> feedbackLbl.setText(ok ? (turnOn ? "Turned on" : "Turned off") : "Bridge error"));
            });
        });

        briSlider.valueProperty().addListener((obs, o, n) -> briValueLbl.setText((int) Math.round(n.doubleValue()) + "%"));
        briSlider.valueChangingProperty().addListener((obs, wasChanging, isChanging) -> {
            if (!isChanging) {
                int pct = (int) Math.round(briSlider.getValue());
                powerBtn.setSelected(true);
                stylePowerBtn(powerBtn, true);
                powerBtn.setText("💡 ON");
                Thread.ofVirtual().name("hue-card-dim").start(() -> {
                    boolean ok = hueService.setLightState(light.id(), true, pct, null, null, null);
                    Platform.runLater(() -> feedbackLbl.setText(ok ? "Brightness " + pct + "%" : "Bridge error"));
                });
            }
        });

        colorPicker.setOnAction(e -> {
            Color c = colorPicker.getValue();
            String hex = String.format("#%02X%02X%02X",
                    (int) Math.round(c.getRed() * 255),
                    (int) Math.round(c.getGreen() * 255),
                    (int) Math.round(c.getBlue() * 255));
            powerBtn.setSelected(true);
            stylePowerBtn(powerBtn, true);
            powerBtn.setText("💡 ON");
            Thread.ofVirtual().name("hue-card-color").start(() -> {
                boolean ok = hueService.setLightState(light.id(), true, null, hex, null, null);
                Platform.runLater(() -> feedbackLbl.setText(ok ? "Color " + hex : "Bridge error"));
            });
        });

        HBox topControls = new HBox(8, powerBtn, colorPicker);
        topControls.setAlignment(Pos.CENTER_LEFT);

        Label dimLbl = new Label("Dim:");
        dimLbl.setStyle("-fx-text-fill: #94a3b8; -fx-font-size: 11px;");
        HBox dimRow = new HBox(8, dimLbl, briSlider, briValueLbl);
        dimRow.setAlignment(Pos.CENTER_LEFT);

        return new VBox(8, topControls, dimRow, feedbackLbl);
    }

    /**
     * Creates a Hue Bridge onboarding/connection card displayed in the Smart Home &amp; Devices Hub
     * when no bridge is paired yet (or when the configured bridge is unreachable), allowing one-click
     * bridge discovery and link-button pairing directly from the Hub.
     *
     * @param context    host {@link NadiaPluginContext} used to refresh the Hub after pairing
     * @param hueService Hue bridge API service
     * @param subtitle   current bridge status subtitle
     * @return bridge connection {@link PluginDeviceCardDescriptor}
     */
    private static PluginDeviceCardDescriptor createBridgeConnectCard(
            NadiaPluginContext context, PhilipsHueService hueService, String subtitle) {
        return new PluginDeviceCardDescriptor(
                "hue-bridge-connect",
                "🌉",
                "Philips Hue Bridge",
                subtitle,
                "Lighting",
                () -> buildBridgeConnectCardBody(context, hueService)
        );
    }

    /**
     * Builds the interactive Philips Hue Bridge discovery and pairing card body.
     *
     * @param context    optional host plugin context for triggering a Hub refresh on pair success
     * @param hueService Hue bridge API service
     * @return JavaFX {@link VBox} with Bridge IP field, Discover button, and Connect Bridge button
     */
    private static VBox buildBridgeConnectCardBody(NadiaPluginContext context, PhilipsHueService hueService) {
        TextField ipField = new TextField(hueService.getBridgeIp() != null ? hueService.getBridgeIp() : "");
        ipField.setPromptText("Bridge IP (e.g. 192.168.1.50)");
        HBox.setHgrow(ipField, Priority.ALWAYS);

        Label statusLbl = new Label("Discover your Hue Bridge or enter its IP, press the link button on the bridge, then click Connect.");
        statusLbl.setWrapText(true);
        statusLbl.setStyle("-fx-text-fill: #94a3b8; -fx-font-size: 11px;");

        Button discoverBtn = new Button("🔍 Discover");
        discoverBtn.setStyle("-fx-background-color: #38bdf833; -fx-text-fill: #f8fafc; -fx-border-color: #38bdf888; "
                + "-fx-border-radius: 6; -fx-background-radius: 6; -fx-font-size: 11px; -fx-font-weight: bold; "
                + "-fx-padding: 5 10; -fx-cursor: hand;");

        Button connectBtn = new Button("🔗 Connect Hue Bridge");
        connectBtn.setStyle("-fx-background-color: #f59e0b; -fx-text-fill: #1c1917; -fx-font-weight: bold; "
                + "-fx-background-radius: 6; -fx-font-size: 11.5px; -fx-padding: 5 12; -fx-cursor: hand;");

        discoverBtn.setOnAction(e -> {
            discoverBtn.setDisable(true);
            statusLbl.setText("🔍 Searching network for Philips Hue Bridges...");
            statusLbl.setStyle("-fx-text-fill: #38bdf8; -fx-font-size: 11px;");
            Thread.ofVirtual().name("hue-hub-discover").start(() -> {
                List<HueBridge> bridges = hueService.discoverBridges();
                Platform.runLater(() -> {
                    discoverBtn.setDisable(false);
                    if (bridges != null && !bridges.isEmpty()) {
                        HueBridge first = bridges.get(0);
                        ipField.setText(first.ip());
                        statusLbl.setText("✅ Found " + first.name() + " at " + first.ip()
                                + ". Press the link button on top of the bridge, then click Connect Hue Bridge.");
                        statusLbl.setStyle("-fx-text-fill: #6ee7b7; -fx-font-size: 11px;");
                    } else {
                        statusLbl.setText("⚠️ No Hue Bridge auto-discovered. Enter its IP address manually.");
                        statusLbl.setStyle("-fx-text-fill: #fbbf24; -fx-font-size: 11px;");
                    }
                });
            });
        });

        connectBtn.setOnAction(e -> {
            String ip = ipField.getText() != null ? ipField.getText().trim() : "";
            if (ip.isBlank()) {
                statusLbl.setText("⚠️ Enter a Bridge IP or click Discover first.");
                statusLbl.setStyle("-fx-text-fill: #fbbf24; -fx-font-size: 11px;");
                return;
            }
            connectBtn.setDisable(true);
            statusLbl.setText("⏳ Pairing with Hue Bridge at " + ip + "...");
            statusLbl.setStyle("-fx-text-fill: #38bdf8; -fx-font-size: 11px;");
            Thread.ofVirtual().name("hue-hub-pair").start(() -> {
                HuePairResult res = hueService.pair(ip);
                Platform.runLater(() -> {
                    connectBtn.setDisable(false);
                    if (res != null && res.success()) {
                        statusLbl.setText("✅ " + res.message() + " Loading lights...");
                        statusLbl.setStyle("-fx-text-fill: #6ee7b7; -fx-font-size: 11px; -fx-font-weight: bold;");
                        if (context != null) {
                            context.requestDeviceHubRefresh();
                        }
                    } else {
                        statusLbl.setText("⚠️ " + (res != null ? res.message() : "Pairing failed."));
                        statusLbl.setStyle("-fx-text-fill: #fbbf24; -fx-font-size: 11px;");
                    }
                });
            });
        });

        HBox ipRow = new HBox(6, ipField, discoverBtn);
        ipRow.setAlignment(Pos.CENTER_LEFT);

        HBox btnRow = new HBox(8, connectBtn);
        btnRow.setAlignment(Pos.CENTER_LEFT);

        return new VBox(8, ipRow, btnRow, statusLbl);
    }

    /**
     * Styles the Hue light power toggle button for active/inactive states.
     *
     * @param btn power toggle button
     * @param on  {@code true} when light is on
     */
    private static void stylePowerBtn(ToggleButton btn, boolean on) {
        btn.setStyle(on
                ? "-fx-background-color: #f59e0b; -fx-text-fill: #1c1917; -fx-font-weight: bold; -fx-background-radius: 6; -fx-padding: 4 10; -fx-cursor: hand;"
                : "-fx-background-color: #334155; -fx-text-fill: #cbd5e1; -fx-font-weight: bold; -fx-background-radius: 6; -fx-padding: 4 10; -fx-cursor: hand;");
    }
}
