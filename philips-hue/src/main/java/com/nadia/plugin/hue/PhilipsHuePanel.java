package com.nadia.plugin.hue;

import com.nadia.plugin.hue.PhilipsHueService;
import com.nadia.plugin.hue.PhilipsHueService.HueBridge;
import com.nadia.plugin.hue.PhilipsHueService.HueLight;
import com.nadia.plugin.hue.PhilipsHueService.HuePairResult;
import com.nadia.plugin.hue.PhilipsHueService.HueRoom;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Interactive JavaFX smart lighting telemetry and control card for Philips Hue Bridges.
 * <p>
 * Displays smart lights organized into distinct room and zone sections based on their Hue group ID,
 * complete with room archetype icons, group names, master room power switches, and individual light controls
 * (brightness slider, power toggle, and CIE color swatches).
 * </p>
 *
 * <p><b>Lifecycle &amp; Threading Model:</b></p>
 * <ul>
 *   <li>API I/O operations are dispatched to virtual threads ({@code Thread.ofVirtual()}).</li>
 *   <li>All UI component hierarchy mutations and state updates are dispatched to the JavaFX Application Thread via {@link Platform#runLater(Runnable)}.</li>
 * </ul>
 */
public class PhilipsHuePanel extends VBox {

    /** SLF4J logger for bridge discovery, pairing, and control diagnostics. */
    private static final Logger logger = LoggerFactory.getLogger(PhilipsHuePanel.class);

    /** Backend service managing Philips Hue Bridge discovery, pairing, and HTTP API calls. */
    private final PhilipsHueService hueService;

    // Header & Status
    /** Header title label displaying the panel name. */
    private final Label titleLabel = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.hue.ui.philips_hue_smart_lighting", "💡 Philips Hue Smart Lighting"));
    /** Live connection status badge showing pairing state, bridge IP, and light count. */
    private final Label statusBadge = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.hue.ui.not_configured", "⚪ Not Configured"));
    /** Button that triggers local network discovery and bridge link-button pairing. */
    private final Button scanPairBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.hue.ui.pair_bridge", "🔗 Pair Bridge"));
    /** Button that manually reloads bridge status, rooms, and light states. */
    private final Button refreshBtn = new Button("🔄");

    // Content Containers
    /** Onboarding instruction card displayed when no Hue Bridge is paired yet. */
    private final VBox onboardingBox = new VBox(8);
    /** Toolbar containing global ambience presets, flash alert, and all-off actions. */
    private final HBox quickActionsBar = new HBox(8);
    /** Vertical container holding grouped room sections and ungrouped light sections. */
    private final VBox groupsContainer = new VBox(14);

    /**
     * Constructs a new {@code PhilipsHuePanel} linked to the specified Philips Hue service.
     *
     * @param hueService the Philips Hue integration service
     */
    public PhilipsHuePanel(PhilipsHueService hueService) {
        this.hueService = hueService;

        setSpacing(12);
        setPadding(new Insets(14, 16, 14, 16));
        getStyleClass().add("network-card");
        setStyle("-fx-background-color: rgba(30, 41, 59, 0.7); -fx-background-radius: 8px; -fx-border-color: rgba(234, 179, 8, 0.35); -fx-border-radius: 8px; -fx-border-width: 1px;");
        setMaxWidth(Double.MAX_VALUE);

        buildUI();
        refreshStatusAsync();
    }

    /**
     * Resolves an appropriate visual icon/emoji for a Philips Hue room or group
     * based on its archetype category (e.g. "Living room", "Office", "Kitchen") or group name.
     *
     * @param roomType the archetype class or type string reported by Hue API (e.g. "Living room", "Office")
     * @param roomName the user-configured name of the group
     * @return emoji icon representing the room archetype
     */
    public static String getRoomTypeIcon(String roomType, String roomName) {
        // Combine Hue's room archetype class and user-defined name for broader keyword matching
        String combined = ((roomType != null ? roomType : "") + " " + (roomName != null ? roomName : "")).toLowerCase().trim();
        if (combined.isEmpty()) {
            return "🏠";
        }

        // Match specific entertainment/activity keywords before generic room categories

        if (combined.contains("theater") || combined.contains("theatre") || combined.contains("cinema") || combined.contains("entertainment") || combined.contains("tv") || combined.contains("media")) {
            return "🎬";
        }
        if (combined.contains("game") || combined.contains("gaming") || combined.contains("arcade")) {
            return "🎮";
        }
        if (combined.contains("music") || combined.contains("studio")) {
            return "🎵";
        }
        if (combined.contains("workshop") || combined.contains("shed") || combined.contains("craft") || combined.contains("tool")) {
            return "🛠️";
        }
        if (combined.contains("kid") || combined.contains("nursery") || combined.contains("child") || combined.contains("playroom") || combined.contains("baby")) {
            return "🧸";
        }
        if (combined.contains("bar") || combined.contains("pub") || combined.contains("cocktail") || combined.contains("tavern")) {
            return "🍸";
        }
        if (combined.contains("pool") || combined.contains("spa") || combined.contains("sauna") || combined.contains("hot tub") || combined.contains("jacuzzi")) {
            return "🏊";
        }
        if (combined.contains("living") || combined.contains("family") || combined.contains("sitting") || combined.contains("parlor") || combined.contains("lounge")) {
            return "🛋️";
        }
        if (combined.contains("bed") || combined.contains("guest room") || combined.contains("master bedroom")) {
            return "🛏️";
        }
        if (combined.contains("office") || combined.contains("study") || combined.contains("desk") || combined.contains("computer") || combined.contains("workstation") || combined.contains("workspace")) {
            return "🖥️";
        }
        if (combined.contains("kitchen") || combined.contains("cook") || combined.contains("pantry")) {
            return "🍳";
        }
        if (combined.contains("dining") || combined.contains("dinette")) {
            return "🍽️";
        }
        if (combined.contains("bath") || combined.contains("shower") || combined.contains("toilet") || combined.contains("washroom") || combined.contains("powder room") || combined.contains("restroom") || combined.contains("lavatory")) {
            return "🚿";
        }
        if (combined.contains("front door") || combined.contains("front entrance") || combined.contains("gate")) {
            return "🔑";
        }
        if (combined.contains("hall") || combined.contains("foyer") || combined.contains("corridor") || combined.contains("entry") || combined.contains("lobby")) {
            return "🚪";
        }
        if (combined.contains("garage") || combined.contains("carport") || combined.contains("driveway")) {
            return "🚗";
        }
        if (combined.contains("garden") || combined.contains("outdoor") || combined.contains("porch") || combined.contains("balcony") || combined.contains("terrace") || combined.contains("patio") || combined.contains("yard") || combined.contains("deck")) {
            return "🌿";
        }
        if (combined.contains("attic") || combined.contains("basement") || combined.contains("storage") || combined.contains("cellar") || combined.contains("utility")) {
            return "📦";
        }
        if (combined.contains("gym") || combined.contains("fitness") || combined.contains("workout") || combined.contains("exercise")) {
            return "🏋️";
        }
        if (combined.contains("stair") || combined.contains("steps")) {
            return "🪜";
        }
        if (combined.contains("closet") || combined.contains("wardrobe")) {
            return "🚪";
        }
        if (combined.contains("bar") || combined.contains("pub") || combined.contains("cocktail") || combined.contains("tavern")) {
            return "🍸";
        }
        if (combined.contains("pool") || combined.contains("spa") || combined.contains("sauna") || combined.contains("hot tub") || combined.contains("jacuzzi")) {
            return "🏊";
        }
        if (combined.contains("laundry") || combined.contains("washer") || combined.contains("dryer")) {
            return "🧺";
        }
        if (combined.contains("library") || combined.contains("reading") || combined.contains("book")) {
            return "📚";
        }

        // Fallback generic home icon when no archetype keyword matches
        return "🏠";
    }

    /**
     * Constructs and lays out the header toolbar, unpaired onboarding card,
     * global quick-ambience bar, and room/light group container.
     */
    private void buildUI() {
        // 1. Header Toolbar
        HBox header = new HBox(10);
        header.setAlignment(Pos.CENTER_LEFT);

        titleLabel.setStyle("-fx-font-size: 14px; -fx-font-weight: bold; -fx-text-fill: -title-color;");

        statusBadge.setStyle("-fx-background-color: rgba(100, 116, 139, 0.2); -fx-text-fill: #94a3b8; -fx-font-size: 10px; -fx-font-weight: bold; -fx-padding: 3 8; -fx-background-radius: 4; -fx-border-color: #64748b; -fx-border-radius: 4;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        scanPairBtn.getStyleClass().add("btn-secondary");
        scanPairBtn.setStyle("-fx-font-size: 11px; -fx-cursor: hand;");
        scanPairBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.hue.tooltip.discover_and_pair_with_a_philips", "Discover and pair with a Philips Hue Bridge on the local network")));
        scanPairBtn.setOnAction(e -> triggerDiscoveryAndPairing());

        refreshBtn.getStyleClass().add("btn-secondary");
        refreshBtn.setStyle("-fx-font-size: 11px; -fx-cursor: hand;");
        refreshBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.hue.tooltip.refresh_philips_hue_bridge_status_rooms", "Refresh Philips Hue bridge status, rooms, and lights")));
        refreshBtn.setOnAction(e -> refreshStatusAsync());

        header.getChildren().addAll(titleLabel, statusBadge, spacer, scanPairBtn, refreshBtn);

        // 2. Onboarding / Unpaired Assistant Card
        onboardingBox.setStyle("-fx-background-color: rgba(15, 23, 42, 0.6); -fx-border-color: rgba(99, 102, 241, 0.3); -fx-border-radius: 6; -fx-background-radius: 6; -fx-padding: 12;");
        Label helpTitle = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.hue.ui.connect_your_philips_hue_bridge", "👋 Connect Your Philips Hue Bridge"));
        helpTitle.setStyle("-fx-font-weight: bold; -fx-font-size: 12px; -fx-text-fill: #38bdf8;");
        Label helpDesc = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.hue.ui.1_ensure_your_hue_bridge_is", "1. Ensure your Hue Bridge is powered on and connected to the same local network.\n2. Press the big circular link button on top of the bridge.\n3. Click 'Pair Bridge' to establish local API communication."));
        helpDesc.setStyle("-fx-font-size: 11px; -fx-text-fill: -text-muted;");
        onboardingBox.getChildren().addAll(helpTitle, helpDesc);

        // 3. Quick Global Presets Bar (hidden and unmanaged until a bridge is paired)
        quickActionsBar.setAlignment(Pos.CENTER_LEFT);
        quickActionsBar.setVisible(false);
        quickActionsBar.setManaged(false);

        Label presetsLabel = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.hue.ui.quick_ambience", "⚡ Quick Ambience:"));
        presetsLabel.setStyle("-fx-font-size: 11px; -fx-font-weight: bold; -fx-text-fill: -text-muted;");

        Button daylightBtn = createPresetBtn("☀️ Daylight", "daylight", 100);
        Button warmBtn = createPresetBtn("☕ Relax Warm", "warm white", 70);
        Button nightBtn = createPresetBtn("🌙 Nightlight", "candlelight", 15);
        Button flashAlertBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.hue.ui.flash_alert", "🚨 Flash Alert"));
        flashAlertBtn.setStyle("-fx-font-size: 10px; -fx-cursor: hand; -fx-background-color: rgba(239, 68, 68, 0.2); -fx-text-fill: #ef4444; -fx-border-color: #ef4444; -fx-border-radius: 4;");
        flashAlertBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.hue.tooltip.briefly_flash_all_philips_hue_lights", "Briefly flash all Philips Hue lights as an alert")));
        flashAlertBtn.setOnAction(e -> {
            // Dispatch alert blink off the FX thread so network I/O never stalls the UI
            Thread.ofVirtual().start(() -> hueService.flashAlert("all", "short"));
        });

        Button allOffBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.hue.ui.all_off", "⏹ All Off"));
        allOffBtn.setStyle("-fx-font-size: 10px; -fx-cursor: hand; -fx-background-color: rgba(100, 116, 139, 0.2); -fx-text-fill: #94a3b8; -fx-border-color: #64748b; -fx-border-radius: 4;");
        allOffBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.hue.tooltip.turn_off_all_philips_hue_lights", "Turn off all Philips Hue lights")));
        allOffBtn.setOnAction(e -> {
            // Group "0" targets every light registered on the Hue Bridge
            Thread.ofVirtual().start(() -> {
                hueService.setRoomState("0", false, null, null);
                Platform.runLater(this::refreshStatusAsync);
            });
        });

        quickActionsBar.getChildren().addAll(presetsLabel, daylightBtn, warmBtn, nightBtn, flashAlertBtn, allOffBtn);

        // 4. Grouped Sections Container
        groupsContainer.setMaxWidth(Double.MAX_VALUE);

        getChildren().addAll(header, onboardingBox, quickActionsBar, groupsContainer);
    }

    /**
     * Creates a global ambience preset button that turns on all bridge lights ("0")
     * with the given color preset and brightness percentage.
     *
     * @param label      display text for the preset button
     * @param color      named color preset accepted by {@link PhilipsHueService#setRoomState}
     * @param brightness target brightness percentage (0–100)
     * @return configured JavaFX preset button
     */
    private Button createPresetBtn(String label, String color, int brightness) {
        Button btn = new Button(label);
        btn.setStyle("-fx-font-size: 10px; -fx-cursor: hand; -fx-background-color: rgba(30, 41, 59, 0.8); -fx-text-fill: -text-color; -fx-border-color: -window-border; -fx-border-radius: 4;");
        btn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t(
                "plugin.hue.tooltip.set_preset_color",
                "Set all Hue lights to {0} at {1}% brightness", color, brightness)));
        btn.setOnAction(e -> {
            // Apply global scene on group "0" asynchronously, then reload UI state on FX thread
            Thread.ofVirtual().start(() -> {
                hueService.setRoomState("0", true, brightness, color);
                Platform.runLater(this::refreshStatusAsync);
            });
        });
        return btn;
    }

    /**
     * Refreshes the Philips Hue Bridge connection status, groups/rooms, and lights inventory asynchronously.
     * Dispatches bridge queries on a virtual thread and applies resulting UI updates on the FX Application Thread.
     */
    public void refreshStatusAsync() {
        // Guard against uninitialized service in design-time or degraded states
        if (hueService == null) return;

        Thread.ofVirtual()
                .name("hue-panel-refresh")
                .start(() -> {
                    boolean configured = hueService.isConfigured();
                    if (!configured) {
                        // Show pairing instructions and collapse light controls when no bridge is configured
                        Platform.runLater(() -> {
                            statusBadge.setText("⚪ Not Paired");
                            statusBadge.setStyle("-fx-background-color: rgba(100, 116, 139, 0.2); -fx-text-fill: #94a3b8; -fx-font-size: 10px; -fx-font-weight: bold; -fx-padding: 3 8; -fx-background-radius: 4; -fx-border-color: #64748b; -fx-border-radius: 4;");
                            onboardingBox.setVisible(true);
                            onboardingBox.setManaged(true);
                            quickActionsBar.setVisible(false);
                            quickActionsBar.setManaged(false);
                            groupsContainer.getChildren().clear();
                        });
                        return;
                    }

                    // Fetch current lights and room groups from the paired bridge
                    List<HueLight> lights = hueService.getLights();
                    List<HueRoom> rooms = hueService.getRooms();

                    Platform.runLater(() -> {
                        statusBadge.setText("🟢 Connected (" + hueService.getBridgeIp() + " - " + lights.size() + " Lights)");
                        statusBadge.setStyle("-fx-background-color: rgba(16, 185, 129, 0.2); -fx-text-fill: #10b981; -fx-font-size: 10px; -fx-font-weight: bold; -fx-padding: 3 8; -fx-background-radius: 4; -fx-border-color: #10b981; -fx-border-radius: 4;");

                        onboardingBox.setVisible(false);
                        onboardingBox.setManaged(false);
                        quickActionsBar.setVisible(true);
                        quickActionsBar.setManaged(true);

                        renderGroupedSections(rooms, lights);
                    });
                });
    }

    /**
     * Renders light cards grouped into distinct sections by room/group ID,
     * including room type icons, group names, room-level master switches, and individual light cards.
     *
     * @param rooms  list of configured rooms/groups from the Hue Bridge
     * @param lights list of all lights reported by the Hue Bridge
     */
    public void renderGroupedSections(List<HueRoom> rooms, List<HueLight> lights) {
        groupsContainer.getChildren().clear();

        if (lights == null || lights.isEmpty()) {
            Label noLights = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.hue.ui.no_lights_reported_by_philips_hue", "No lights reported by Philips Hue Bridge."));
            noLights.setStyle("-fx-font-size: 11px; -fx-text-fill: -text-muted; -fx-font-style: italic;");
            groupsContainer.getChildren().add(noLights);
            return;
        }

        // Preserve bridge light ordering while indexing by ID for O(1) room lookup
        Map<String, HueLight> lightMap = lights.stream()
                .collect(Collectors.toMap(HueLight::id, l -> l, (a, b) -> a, LinkedHashMap::new));

        // Track assigned IDs so lights outside any room/zone can be surfaced separately
        Set<String> assignedLightIds = new HashSet<>();

        // Render each configured Room / Group Section
        if (rooms != null && !rooms.isEmpty()) {
            for (HueRoom room : rooms) {
                List<HueLight> roomLights = new ArrayList<>();
                if (room.lightIds() != null) {
                    for (String lid : room.lightIds()) {
                        HueLight light = lightMap.get(lid);
                        if (light != null) {
                            roomLights.add(light);
                            assignedLightIds.add(lid);
                        }
                    }
                }

                VBox roomSection = createRoomSection(room, roomLights);
                groupsContainer.getChildren().add(roomSection);
            }
        }

        // Render Ungrouped / Other lights if any lights were not in any group
        List<HueLight> ungroupedLights = lights.stream()
                .filter(l -> !assignedLightIds.contains(l.id()))
                .toList();

        if (!ungroupedLights.isEmpty()) {
            if (rooms == null || rooms.isEmpty()) {
                // If there were no rooms at all, display clean "All Lights" section
                VBox allLightsSection = createUngroupedSection("All Lights", "Ungrouped", "💡", ungroupedLights);
                groupsContainer.getChildren().add(allLightsSection);
            } else {
                // Distinguish orphan bulbs when other rooms already exist
                VBox ungroupedSection = createUngroupedSection("Other / Ungrouped Lights", "Unassigned", "💡", ungroupedLights);
                groupsContainer.getChildren().add(ungroupedSection);
            }
        }
    }

    /**
     * Builds a section card for a single Hue room/group.
     *
     * @param room       the Hue room metadata
     * @param roomLights list of light objects in this room
     * @return JavaFX VBox container representing the room section
     */
    private VBox createRoomSection(HueRoom room, List<HueLight> roomLights) {
        VBox section = new VBox(10);
        section.setStyle("-fx-background-color: rgba(15, 23, 42, 0.7); -fx-background-radius: 8px; -fx-border-color: rgba(100, 116, 139, 0.35); -fx-border-radius: 8px; -fx-padding: 12px;");
        section.setMaxWidth(Double.MAX_VALUE);

        // 1. Room Section Header
        HBox header = new HBox(8);
        header.setAlignment(Pos.CENTER_LEFT);

        // Room Archetype Icon
        String icon = getRoomTypeIcon(room.type(), room.name());
        Label iconLabel = new Label(icon);
        iconLabel.setStyle("-fx-font-size: 16px;");

        // Room Name
        Label nameLabel = new Label(room.name());
        nameLabel.setStyle("-fx-font-size: 13px; -fx-font-weight: bold; -fx-text-fill: -title-color;");

        // Group ID & Room Type Badge
        String badgeText = "Group #" + room.id() + (room.type() != null && !room.type().isBlank() ? " • " + room.type() : "");
        Label badgeLabel = new Label(badgeText);
        badgeLabel.setStyle("-fx-background-color: rgba(51, 65, 85, 0.6); -fx-text-fill: #94a3b8; -fx-font-size: 10px; -fx-font-weight: bold; -fx-padding: 2 6; -fx-background-radius: 4; -fx-border-color: rgba(100, 116, 139, 0.4); -fx-border-radius: 4;");

        // Light Count & State Summary
        String stateText = "(" + roomLights.size() + " " + (roomLights.size() == 1 ? "light" : "lights") + (room.anyOn() ? " • " + room.brightness() + "%" : " • Off") + ")";
        Label stateLabel = new Label(stateText);
        stateLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: -text-muted;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // Room Master Power Switch
        ToggleButton roomToggle = new ToggleButton(room.anyOn() ? "ROOM ON" : "ROOM OFF");
        roomToggle.setSelected(room.anyOn());
        roomToggle.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t(
                "plugin.hue.tooltip.toggle_room_power",
                "Toggle power for all lights in {0}", room.name())));
        roomToggle.setStyle(room.anyOn()
                ? "-fx-background-color: rgba(16, 185, 129, 0.25); -fx-text-fill: #10b981; -fx-font-size: 10px; -fx-font-weight: bold; -fx-padding: 3 8; -fx-cursor: hand; -fx-border-color: #10b981; -fx-border-radius: 4;"
                : "-fx-background-color: rgba(100, 116, 139, 0.2); -fx-text-fill: #94a3b8; -fx-font-size: 10px; -fx-font-weight: bold; -fx-padding: 3 8; -fx-cursor: hand; -fx-border-color: #64748b; -fx-border-radius: 4;");

        roomToggle.setOnAction(e -> {
            // Update toggle label optimistically before sending async group command
            boolean newState = roomToggle.isSelected();
            roomToggle.setText(newState ? "ROOM ON" : "ROOM OFF");
            Thread.ofVirtual().start(() -> {
                hueService.setRoomState(room.id(), newState, null, null);
                Platform.runLater(this::refreshStatusAsync);
            });
        });

        header.getChildren().addAll(iconLabel, nameLabel, badgeLabel, stateLabel, spacer, roomToggle);

        // 2. Light Cards Grid (FlowPane wraps cards responsively across available width)
        FlowPane lightCardsGrid = new FlowPane();
        lightCardsGrid.setHgap(10);
        lightCardsGrid.setVgap(10);
        lightCardsGrid.setAlignment(Pos.TOP_LEFT);
        lightCardsGrid.setMaxWidth(Double.MAX_VALUE);

        if (roomLights.isEmpty()) {
            Label emptyMsg = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.hue.ui.no_lights_currently_assigned_to_this", "No lights currently assigned to this room."));
            emptyMsg.setStyle("-fx-font-size: 11px; -fx-text-fill: -text-muted; -fx-font-style: italic;");
            lightCardsGrid.getChildren().add(emptyMsg);
        } else {
            for (HueLight light : roomLights) {
                lightCardsGrid.getChildren().add(createLightCard(light));
            }
        }

        section.getChildren().addAll(header, lightCardsGrid);
        return section;
    }

    /**
     * Builds a section card for ungrouped or unassigned lights.
     *
     * @param title           section title
     * @param badgeText       badge text (e.g., "Unassigned")
     * @param icon            emoji icon
     * @param ungroupedLights list of ungrouped lights
     * @return JavaFX VBox container
     */
    private VBox createUngroupedSection(String title, String badgeText, String icon, List<HueLight> ungroupedLights) {
        VBox section = new VBox(10);
        section.setStyle("-fx-background-color: rgba(15, 23, 42, 0.7); -fx-background-radius: 8px; -fx-border-color: rgba(100, 116, 139, 0.35); -fx-border-radius: 8px; -fx-padding: 12px;");
        section.setMaxWidth(Double.MAX_VALUE);

        HBox header = new HBox(8);
        header.setAlignment(Pos.CENTER_LEFT);

        Label iconLabel = new Label(icon);
        iconLabel.setStyle("-fx-font-size: 16px;");

        Label nameLabel = new Label(title);
        nameLabel.setStyle("-fx-font-size: 13px; -fx-font-weight: bold; -fx-text-fill: -title-color;");

        Label badgeLabel = new Label(badgeText);
        badgeLabel.setStyle("-fx-background-color: rgba(51, 65, 85, 0.6); -fx-text-fill: #94a3b8; -fx-font-size: 10px; -fx-font-weight: bold; -fx-padding: 2 6; -fx-background-radius: 4; -fx-border-color: rgba(100, 116, 139, 0.4); -fx-border-radius: 4;");

        Label stateLabel = new Label("(" + ungroupedLights.size() + " " + (ungroupedLights.size() == 1 ? "light" : "lights") + ")");
        stateLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: -text-muted;");

        header.getChildren().addAll(iconLabel, nameLabel, badgeLabel, stateLabel);

        FlowPane lightCardsGrid = new FlowPane();
        lightCardsGrid.setHgap(10);
        lightCardsGrid.setVgap(10);
        lightCardsGrid.setAlignment(Pos.TOP_LEFT);
        lightCardsGrid.setMaxWidth(Double.MAX_VALUE);

        for (HueLight light : ungroupedLights) {
            lightCardsGrid.getChildren().add(createLightCard(light));
        }

        section.getChildren().addAll(header, lightCardsGrid);
        return section;
    }

    /**
     * Builds an individual interactive light card with status indicator, power switch, brightness slider, and color palette.
     *
     * @param light the Hue light model
     * @return VBox card component
     */
    private VBox createLightCard(HueLight light) {
        VBox card = new VBox(6);
        card.setPadding(new Insets(10));
        card.setPrefWidth(260);
        card.setMaxWidth(300);
        card.setStyle("-fx-background-color: rgba(15, 23, 42, 0.85); -fx-background-radius: 6px; -fx-border-color: rgba(234, 179, 8, 0.3); -fx-border-radius: 6px; -fx-border-width: 1px;");

        // 1. Top row: Status icon, Name, Power toggle
        HBox topRow = new HBox(8);
        topRow.setAlignment(Pos.CENTER_LEFT);

        // Fall back to warm amber when the bulb does not report a hex color (e.g. dimmable-only bulbs)
        Color lightCol = Color.web(light.colorHex() != null ? light.colorHex() : "#eab308");
        Circle bulbIndicator = new Circle(6, light.on() ? lightCol : Color.web("#475569"));
        if (light.on()) {
            bulbIndicator.setStroke(Color.WHITE);
            bulbIndicator.setStrokeWidth(1);
        }

        Label nameLabel = new Label(light.name());
        nameLabel.setStyle("-fx-font-weight: bold; -fx-font-size: 11px; -fx-text-fill: -text-color;");
        nameLabel.setMaxWidth(130);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        ToggleButton powerToggle = new ToggleButton(light.on() ? "ON" : "OFF");
        powerToggle.setSelected(light.on());
        powerToggle.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t(
                "plugin.hue.tooltip.toggle_light_power",
                "Toggle power for {0}", light.name())));
        powerToggle.setStyle(light.on()
                ? "-fx-background-color: rgba(16, 185, 129, 0.25); -fx-text-fill: #10b981; -fx-font-size: 9px; -fx-font-weight: bold; -fx-padding: 2 6; -fx-cursor: hand; -fx-border-color: #10b981; -fx-border-radius: 3;"
                : "-fx-background-color: rgba(100, 116, 139, 0.2); -fx-text-fill: #94a3b8; -fx-font-size: 9px; -fx-font-weight: bold; -fx-padding: 2 6; -fx-cursor: hand; -fx-border-color: #64748b; -fx-border-radius: 3;");

        powerToggle.setOnAction(e -> {
            // Reflect toggle optimistically and refresh full panel after bridge state settles
            boolean newState = powerToggle.isSelected();
            powerToggle.setText(newState ? "ON" : "OFF");
            Thread.ofVirtual().start(() -> {
                hueService.setLightState(light.id(), newState, null, null, null, null);
                Platform.runLater(this::refreshStatusAsync);
            });
        });

        topRow.getChildren().addAll(bulbIndicator, nameLabel, spacer, powerToggle);

        // 2. Brightness Slider Row
        HBox briRow = new HBox(6);
        briRow.setAlignment(Pos.CENTER_LEFT);
        Label briIcon = new Label("🔆");
        briIcon.setStyle("-fx-font-size: 10px;");

        Slider briSlider = new Slider(0, 100, light.brightness());
        briSlider.setPrefWidth(140);
        HBox.setHgrow(briSlider, Priority.ALWAYS);

        Label briLabel = new Label(light.brightness() + "%");
        briLabel.setStyle("-fx-font-size: 10px; -fx-text-fill: -text-muted; -fx-font-family: monospace;");
        briLabel.setPrefWidth(32);

        briSlider.valueProperty().addListener((obs, oldVal, newVal) -> {
            // Update numeric readout immediately during drag without sending HTTP requests per tick
            briLabel.setText(newVal.intValue() + "%");
        });

        briSlider.setOnMouseReleased(e -> {
            // Commit final brightness to bridge only on mouse release to avoid flooding the Hue API
            int briVal = (int) briSlider.getValue();
            Thread.ofVirtual().start(() -> {
                hueService.setLightState(light.id(), true, briVal, null, null, null);
            });
        });

        briRow.getChildren().addAll(briIcon, briSlider, briLabel);

        // 3. Color Swatches Row
        HBox colorPalette = new HBox(4);
        colorPalette.setAlignment(Pos.CENTER_LEFT);
        colorPalette.getChildren().addAll(
                createColorSwatch(light.id(), "#ffffff", "Daylight"),
                createColorSwatch(light.id(), "#ffb74d", "Warm"),
                createColorSwatch(light.id(), "#ef4444", "Red"),
                createColorSwatch(light.id(), "#22c55e", "Green"),
                createColorSwatch(light.id(), "#38bdf8", "Blue"),
                createColorSwatch(light.id(), "#a855f7", "Purple")
        );

        card.getChildren().addAll(topRow, briRow, colorPalette);
        return card;
    }

    /**
     * Creates a circular color swatch button that turns on the target light and applies the given hex color.
     *
     * @param lightId Hue light identifier
     * @param hex     target hex color string (e.g., {@code "#38bdf8"})
     * @param tooltip descriptive tooltip shown on hover
     * @return configured swatch button
     */
    private Button createColorSwatch(String lightId, String hex, String tooltip) {
        Button swatch = new Button();
        swatch.setPrefSize(14, 14);
        swatch.setMinSize(14, 14);
        swatch.setMaxSize(14, 14);
        swatch.setStyle("-fx-background-color: " + hex + "; -fx-background-radius: 7px; -fx-border-color: rgba(255,255,255,0.4); -fx-border-radius: 7px; -fx-cursor: hand;");
        swatch.setTooltip(new Tooltip(tooltip));
        swatch.setOnAction(e -> {
            // Send color update off the FX thread and refresh bulb indicator color afterward
            Thread.ofVirtual().start(() -> {
                hueService.setLightState(lightId, true, null, hex, null, null);
                Platform.runLater(this::refreshStatusAsync);
            });
        });
        return swatch;
    }

    /**
     * Discovers Philips Hue Bridges on the local network and attempts API pairing with the first bridge found.
     * Disables the pair button during the operation and displays guidance dialogs if no bridge is found
     * or if the physical link button on the bridge has not been pressed.
     */
    private void triggerDiscoveryAndPairing() {
        // Lock button to prevent overlapping discovery/pairing attempts
        scanPairBtn.setDisable(true);
        scanPairBtn.setText("🔍 Scanning Bridges...");
        statusBadge.setText("🔍 Discovering...");

        Thread.ofVirtual().start(() -> {
            try {
                List<HueBridge> bridges = hueService.discoverBridges();
                if (bridges.isEmpty()) {
                    // Abort early and guide user to verify local network connectivity
                    Platform.runLater(() -> {
                        scanPairBtn.setDisable(false);
                        scanPairBtn.setText("🔗 Pair Bridge");
                        statusBadge.setText("⚠️ No Bridge Found");
                        showAlert("No Philips Hue Bridges Found",
                                "No Philips Hue Bridges could be discovered on the local network.\nPlease verify that your Hue Bridge is plugged into your router and on the same subnet.");
                    });
                    return;
                }

                // Pair with the primary discovered bridge on the subnet
                HueBridge target = bridges.get(0);
                Platform.runLater(() -> {
                    scanPairBtn.setText("Pairing with " + target.ip() + "...");
                });

                // Attempt pairing handshake (requires physical link button press within ~30s)
                HuePairResult pairResult = hueService.pair(target.ip());
                Platform.runLater(() -> {
                    scanPairBtn.setDisable(false);
                    scanPairBtn.setText("🔗 Pair Bridge");
                    if (pairResult.success()) {
                        refreshStatusAsync();
                    } else {
                        statusBadge.setText("⚠️ Press Link Button");
                        showAlert("Philips Hue Link Button", pairResult.message());
                    }
                });
            } catch (Exception ex) {
                logger.error("[PhilipsHuePanel] Error during bridge discovery/pairing", ex);
                // Always restore pair button state on unexpected network/API errors
                Platform.runLater(() -> {
                    scanPairBtn.setDisable(false);
                    scanPairBtn.setText("🔗 Pair Bridge");
                    statusBadge.setText("⚠️ Error");
                });
            }
        });
    }

    /**
     * Displays a blocking informational JavaFX alert dialog with the specified title and body text.
     * Must be invoked on the JavaFX Application Thread.
     *
     * @param title   alert window title and header text
     * @param content detailed informational message
     */
    private void showAlert(String title, String content) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle(title);
        alert.setHeaderText(title);
        alert.setContentText(content);
        alert.showAndWait();
    }
}
