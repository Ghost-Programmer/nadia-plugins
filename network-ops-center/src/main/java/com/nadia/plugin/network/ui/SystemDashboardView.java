package com.nadia.plugin.network.ui;

import com.nadia.app.plugin.api.PluginI18n;
import com.nadia.plugin.network.model.ActuatorSnapshot;
import com.nadia.plugin.network.model.DiscoveredSpringServer;
import com.nadia.plugin.network.model.DiscoveredSpringServer.ConnectivityStatus;
import com.nadia.plugin.network.model.DockerContainerInfo;
import com.nadia.plugin.network.model.DockerContainerStats;
import com.nadia.plugin.network.service.DockerMonitorService;
import com.nadia.plugin.network.service.SpringDiscoveryService;
import eu.hansolo.tilesfx.Tile;
import eu.hansolo.tilesfx.Tile.SkinType;
import eu.hansolo.tilesfx.TileBuilder;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.util.Duration;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Primary <b>System Dashboard</b> tab view displaying live Spring Boot Actuator telemetry via
 * <b>TilesFX</b> gauges, progress dials, and metric cards, paired with a top server-switcher
 * toolbar listing every discovered Spring server.
 *
 * <p><b>Threading Model:</b> All JavaFX and TilesFX mutations execute on the JavaFX Application
 * Thread; Actuator HTTP telemetry refreshes run on virtual threads or a daemon scheduler that shuts
 * down automatically when the view is detached from the scene.</p>
 */
public class SystemDashboardView extends BorderPane {

    /** Tile surface background color harmonized with Nadia's dark theme. */
    private static final Color TILE_BG = Color.web("#1e293b");
    /** Primary tile text color. */
    private static final Color TILE_FG = Color.web("#f8fafc");
    /** Secondary muted tile text color. */
    private static final Color TILE_SUB = Color.web("#94a3b8");
    /** Accent green color for healthy / UP telemetry. */
    private static final Color ACCENT_GREEN = Color.web("#10b981");
    /** Accent amber color for warning / Yellow telemetry. */
    private static final Color ACCENT_AMBER = Color.web("#f59e0b");
    /** Accent red color for error / DOWN / Red telemetry. */
    private static final Color ACCENT_RED = Color.web("#ef4444");
    /** Accent cyan color for CPU/HTTP metrics. */
    private static final Color ACCENT_CYAN = Color.web("#38bdf8");
    /** Accent indigo color for JVM memory/threads. */
    private static final Color ACCENT_INDIGO = Color.web("#818cf8");

    /** Formatter for last-updated telemetry timestamps. */
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss")
            .withZone(ZoneId.systemDefault());

    /** Backing Spring discovery &amp; Actuator service. */
    private final SpringDiscoveryService discoveryService;
    /** Backing Docker CLI monitor service for Docker container telemetry. */
    private final DockerMonitorService dockerMonitorService;
    /** Optional callback notifying the left discovery panel when a server is switched via the toolbar. */
    private final Consumer<DiscoveredSpringServer> onServerSwitched;

    /** Horizontal server switcher container inside the top toolbar. */
    private final HBox serverSwitcherBar = new HBox(6);
    /** Start/Stop button controlling automatic 5-second rotation across discovered systems. */
    private final Button cycleToggleBtn = new Button();
    /** Whether 5-second automatic server cycling is currently active (enabled by default). */
    private final AtomicBoolean autoCycleRunning = new AtomicBoolean(true);
    /** Auto-refresh checkbox (15s cadence). */
    private final CheckBox autoRefreshCheck = new CheckBox(PluginI18n.t("plugin.network.ui.auto_refresh_15s", "Auto 15s"));
    /** Last telemetry refresh timestamp label. */
    private final Label updatedLbl = new Label("");
    /** Banner showing the active server's connectivity status &amp; diagnostic detail. */
    private final Label statusBanner = new Label("");

    /** TilesFX responsive tile grid. */
    private final FlowPane tilesPane = new FlowPane(12, 12);
    /** Placeholder shown when no Spring servers have been discovered yet. */
    private final VBox emptyStateBox = new VBox(8);

    /** TilesFX tiles for live Spring Boot Actuator metrics. */
    private final Tile healthTile;
    private final Tile systemCpuTile;
    private final Tile processCpuTile;
    private final Tile jvmMemoryTile;
    private final Tile jvmThreadsTile;
    private final Tile uptimeTile;
    private final Tile httpRequestsTile;
    private final Tile diskSpaceTile;
    private final Tile componentsTile;
    private final Tile infoEndpointsTile;
    private final Tile securityPostureTile;

    /** Current flattened list of discovered servers displayed in the top toolbar. */
    private List<DiscoveredSpringServer> discoveredServers = List.of();
    /** Currently active server shown in the TilesFX dashboard. */
    private volatile DiscoveredSpringServer activeServer;

    /** JavaFX Timeline driving automatic 5-second rotation across monitored systems. */
    private final Timeline cycleTimeline;
    /** JavaFX Timeline driving optional 15-second telemetry auto-refresh. */
    private final Timeline autoRefreshTimeline;

    /**
     * Constructs a {@code SystemDashboardView} with a default {@link DockerMonitorService}.
     *
     * @param discoveryService Spring discovery &amp; Actuator service
     * @param onServerSwitched callback invoked when the operator switches servers from the top toolbar
     */
    public SystemDashboardView(SpringDiscoveryService discoveryService,
                               Consumer<DiscoveredSpringServer> onServerSwitched) {
        this(discoveryService, new DockerMonitorService(), onServerSwitched);
    }

    /**
     * Constructs a {@code SystemDashboardView} with TilesFX tiles for both Spring Boot Actuator
     * servers and Docker CLI containers, paired with a top server switcher toolbar.
     *
     * @param discoveryService     Spring discovery &amp; Actuator service
     * @param dockerMonitorService local Docker CLI container monitor service
     * @param onServerSwitched     callback invoked when the operator switches servers from the top toolbar
     */
    public SystemDashboardView(SpringDiscoveryService discoveryService,
                               DockerMonitorService dockerMonitorService,
                               Consumer<DiscoveredSpringServer> onServerSwitched) {
        this.discoveryService = discoveryService;
        this.dockerMonitorService = dockerMonitorService != null ? dockerMonitorService : new DockerMonitorService();
        this.onServerSwitched = onServerSwitched;

        setPadding(new Insets(10, 0, 0, 0));
        setStyle("-fx-background-color: transparent;");

        // Initialize TilesFX metric tiles
        healthTile = buildTextTile(
                PluginI18n.t("plugin.network.ui.tile_health", "Actuator Health"),
                "--", "Waiting for server");
        systemCpuTile = buildCircularTile(
                PluginI18n.t("plugin.network.ui.tile_system_cpu", "System CPU"),
                "%", ACCENT_CYAN);
        processCpuTile = buildCircularTile(
                PluginI18n.t("plugin.network.ui.tile_process_cpu", "Process CPU"),
                "%", ACCENT_INDIGO);
        jvmMemoryTile = buildPercentageTile(
                PluginI18n.t("plugin.network.ui.tile_jvm_memory", "JVM Memory"),
                ACCENT_INDIGO);
        jvmThreadsTile = buildNumberTile(
                PluginI18n.t("plugin.network.ui.tile_jvm_threads", "JVM Threads"),
                "live", ACCENT_CYAN);
        uptimeTile = buildTextTile(
                PluginI18n.t("plugin.network.ui.tile_uptime", "Process Uptime"),
                "--", "process.uptime");
        httpRequestsTile = buildNumberTile(
                PluginI18n.t("plugin.network.ui.tile_http_requests", "HTTP Requests"),
                "total", ACCENT_GREEN);
        diskSpaceTile = buildPercentageTile(
                PluginI18n.t("plugin.network.ui.tile_disk_space", "Disk Used"),
                ACCENT_AMBER);
        componentsTile = buildTextTile(
                PluginI18n.t("plugin.network.ui.tile_components", "Health Components"),
                "--", "/actuator/health");
        infoEndpointsTile = buildTextTile(
                PluginI18n.t("plugin.network.ui.tile_app_info", "App Info & Endpoints"),
                "--", "/actuator/info");
        securityPostureTile = buildTextTile(
                PluginI18n.t("plugin.network.ui.tile_security_posture", "Security Posture"),
                "--", "Actuator / Container Audit");

        tilesPane.setPadding(new Insets(10));
        tilesPane.getChildren().addAll(
                healthTile, systemCpuTile, processCpuTile, jvmMemoryTile, jvmThreadsTile,
                uptimeTile, httpRequestsTile, diskSpaceTile, componentsTile, infoEndpointsTile, securityPostureTile);

        buildEmptyState();

        setTop(buildTopToolbar());
        setCenter(buildDashboardBody());

        // JavaFX Timelines pause cleanly when detached (e.g. tab switch / re-dock) and resume when re-attached
        autoRefreshTimeline = new Timeline(new KeyFrame(Duration.seconds(15), e -> {
            if (activeServer != null && autoRefreshCheck.isSelected()) {
                refreshActiveServerTelemetry();
            }
        }));
        autoRefreshTimeline.setCycleCount(Animation.INDEFINITE);

        cycleTimeline = new Timeline(new KeyFrame(Duration.seconds(5), e -> advanceToNextServerIfCycling()));
        cycleTimeline.setCycleCount(Animation.INDEFINITE);

        sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene == null) {
                cycleTimeline.pause();
                autoRefreshTimeline.pause();
            } else {
                autoRefreshTimeline.play();
                if (autoCycleRunning.get()) {
                    cycleTimeline.play();
                }
            }
        });

        autoRefreshTimeline.play();
        if (autoCycleRunning.get()) {
            cycleTimeline.play();
        }

        // Seed initial list with both Spring servers and cached Docker containers
        List<DiscoveredSpringServer> initial = new ArrayList<>(discoveryService.getAllCachedServers());
        for (DockerContainerInfo c : this.dockerMonitorService.getCachedContainers()) {
            initial.add(c.toMonitoredSystem());
        }
        updateDiscoveredServers(initial);
    }

    /**
     * Advances the active dashboard view to the next monitored system in {@link #discoveredServers}
     * when automatic 5-second cycling is enabled and at least two systems are available.
     */
    private void advanceToNextServerIfCycling() {
        if (!autoCycleRunning.get() || discoveredServers.size() < 2) {
            return;
        }
        int currentIdx = -1;
        String activeId = activeServer != null ? activeServer.instanceId() : "";
        for (int i = 0; i < discoveredServers.size(); i++) {
            if (discoveredServers.get(i).instanceId().equals(activeId)) {
                currentIdx = i;
                break;
            }
        }
        int nextIdx = (currentIdx + 1) % discoveredServers.size();
        DiscoveredSpringServer next = discoveredServers.get(nextIdx);
        selectServer(next);
        if (onServerSwitched != null) {
            onServerSwitched.accept(next);
        }
    }

    /**
     * Updates the Start/Stop auto-cycle button label and styling to reflect {@link #autoCycleRunning}.
     */
    private void updateCycleToggleButtonStyle() {
        if (autoCycleRunning.get()) {
            cycleToggleBtn.setText(PluginI18n.t("plugin.network.ui.stop_cycle", "⏹ Stop (5s)"));
            cycleToggleBtn.setStyle("-fx-background-color: rgba(239, 68, 68, 0.20); -fx-text-fill: #fca5a5; "
                    + "-fx-border-color: rgba(239, 68, 68, 0.55); -fx-border-radius: 6px; -fx-background-radius: 6px; "
                    + "-fx-font-size: 11px; -fx-font-weight: bold; -fx-padding: 4 10; -fx-cursor: hand;");
        } else {
            cycleToggleBtn.setText(PluginI18n.t("plugin.network.ui.start_cycle", "▶ Start (5s)"));
            cycleToggleBtn.setStyle("-fx-background-color: rgba(16, 185, 129, 0.22); -fx-text-fill: #6ee7b7; "
                    + "-fx-border-color: rgba(16, 185, 129, 0.55); -fx-border-radius: 6px; -fx-background-radius: 6px; "
                    + "-fx-font-size: 11px; -fx-font-weight: bold; -fx-padding: 4 10; -fx-cursor: hand;");
        }
    }

    /**
     * Updates the top toolbar server list with every discovered server across all discovery registries.
     *
     * @param servers current discovered Spring servers
     */
    public void updateDiscoveredServers(List<DiscoveredSpringServer> servers) {
        this.discoveredServers = servers != null ? new ArrayList<>(servers) : List.of();
        if (activeServer != null) {
            // Re-bind activeServer to the latest snapshot if still present
            String activeId = activeServer.instanceId();
            activeServer = this.discoveredServers.stream()
                    .filter(s -> s.instanceId().equals(activeId))
                    .findFirst()
                    .orElse(this.discoveredServers.isEmpty() ? null : this.discoveredServers.get(0));
        } else if (!this.discoveredServers.isEmpty()) {
            activeServer = this.discoveredServers.get(0);
            refreshActiveServerTelemetry();
        }
        rebuildServerToolbar();
        updateVisibilityForServerCount();
    }

    /**
     * Selects a specific discovered server and immediately refreshes its TilesFX Actuator telemetry.
     *
     * @param server server to display
     */
    public void selectServer(DiscoveredSpringServer server) {
        if (server == null) {
            return;
        }
        this.activeServer = server;
        rebuildServerToolbar();
        updateVisibilityForServerCount();
        refreshActiveServerTelemetry();
    }

    /**
     * Fetches fresh Spring Boot Actuator metrics for {@link #activeServer} off the FX thread and
     * updates all TilesFX tiles upon completion.
     */
    public void refreshActiveServerTelemetry() {
        DiscoveredSpringServer target = activeServer;
        if (target == null) {
            return;
        }
        Platform.runLater(() -> statusBanner.setText("⏳ " + target.displayLabel() + " — "
                + PluginI18n.t("plugin.network.ui.fetching_actuator", "Fetching Actuator telemetry...")));

        Thread.ofVirtual().name("noc-telemetry-fetch-" + target.appName()).start(() -> {
            if (DockerContainerInfo.isDockerSystem(target)) {
                String containerId = DockerContainerInfo.extractContainerId(target);
                DockerContainerStats stats = dockerMonitorService.fetchContainerStats(containerId);
                Platform.runLater(() -> {
                    if (activeServer != null && activeServer.instanceId().equals(target.instanceId())) {
                        applyDockerStatsToTiles(stats);
                        rebuildServerToolbar();
                    }
                });
            } else {
                ActuatorSnapshot snap = discoveryService.fetchActuatorSnapshot(target);
                Platform.runLater(() -> {
                    if (activeServer != null && activeServer.instanceId().equals(snap.instanceId())) {
                        applySnapshotToTiles(snap);
                        rebuildServerToolbar();
                    }
                });
            }
        });
    }

    /**
     * Builds the top server-switcher toolbar containing every discovered server plus refresh controls.
     *
     * @return styled {@link VBox} toolbar container
     */
    private VBox buildTopToolbar() {
        serverSwitcherBar.setAlignment(Pos.CENTER_LEFT);
        serverSwitcherBar.setPadding(new Insets(2, 4, 2, 4));

        ScrollPane switcherScroll = new ScrollPane(serverSwitcherBar);
        switcherScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        switcherScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        switcherScroll.setFitToHeight(true);
        switcherScroll.setPrefHeight(38);
        switcherScroll.setStyle("-fx-background-color: transparent; -fx-background: transparent; -fx-border-color: transparent;");
        HBox.setHgrow(switcherScroll, Priority.ALWAYS);

        cycleToggleBtn.setTooltip(new Tooltip(PluginI18n.t(
                "plugin.network.tooltip.cycle_systems",
                "Start or stop automatic 5-second cycling between monitored systems")));
        cycleToggleBtn.setOnAction(e -> {
            boolean nowRunning = !autoCycleRunning.get();
            autoCycleRunning.set(nowRunning);
            updateCycleToggleButtonStyle();
            if (nowRunning) {
                cycleTimeline.playFromStart();
            } else {
                cycleTimeline.stop();
            }
        });
        updateCycleToggleButtonStyle();

        autoRefreshCheck.setSelected(false);
        autoRefreshCheck.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 11px;");

        Button refreshBtn = new Button(PluginI18n.t("plugin.network.ui.refresh_telemetry", "↻ Refresh"));
        refreshBtn.setStyle("-fx-background-color: -accent-color; -fx-text-fill: #ffffff; "
                + "-fx-border-radius: 6px; -fx-background-radius: 6px; "
                + "-fx-font-size: 11px; -fx-font-weight: bold; -fx-padding: 5 10; -fx-cursor: hand;");
        refreshBtn.setOnAction(e -> refreshActiveServerTelemetry());

        HBox topRow = new HBox(8, switcherScroll, cycleToggleBtn, autoRefreshCheck, refreshBtn);
        topRow.setAlignment(Pos.CENTER_LEFT);
        topRow.setPadding(new Insets(6, 10, 6, 10));
        topRow.setStyle("-fx-background-color: -header-bg; -fx-border-color: -window-border; "
                + "-fx-border-width: 1px; -fx-border-radius: 8px 8px 0 0; -fx-background-radius: 8px 8px 0 0;");

        statusBanner.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 11px; -fx-font-weight: bold;");
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        updatedLbl.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 10.5px;");

        HBox subRow = new HBox(8, statusBanner, sp, updatedLbl);
        subRow.setAlignment(Pos.CENTER_LEFT);
        subRow.setPadding(new Insets(5, 10, 5, 10));
        subRow.setStyle("-fx-background-color: -input-bg; -fx-border-color: -window-border; "
                + "-fx-border-width: 0 1px 1px 1px; -fx-border-radius: 0 0 8px 8px; -fx-background-radius: 0 0 8px 8px;");

        VBox wrapper = new VBox(0, topRow, subRow);
        BorderPane.setMargin(wrapper, new Insets(0, 0, 8, 0));
        return wrapper;
    }

    /**
     * Builds the scrollable center container hosting either the TilesFX dashboard or the empty state.
     *
     * @return {@link ScrollPane}
     */
    private ScrollPane buildDashboardBody() {
        VBox content = new VBox(8, emptyStateBox, tilesPane);
        content.setFillWidth(true);
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.setStyle("-fx-background-color: -window-bg; -fx-background: -window-bg; "
                + "-fx-border-color: -window-border; -fx-border-radius: 8px; -fx-background-radius: 8px;");
        return scroll;
    }

    /**
     * Configures the empty-state prompt displayed before any Spring servers are discovered.
     */
    private void buildEmptyState() {
        emptyStateBox.setAlignment(Pos.CENTER);
        emptyStateBox.setPadding(new Insets(42, 24, 42, 24));
        Label icon = new Label("📊");
        icon.setStyle("-fx-font-size: 28px;");
        Label title = new Label(PluginI18n.t(
                "plugin.network.ui.system_dashboard_empty_title",
                "No Discovered Spring Servers Yet"));
        title.setStyle("-fx-text-fill: -title-color; -fx-font-size: 14px; -fx-font-weight: bold;");
        Label sub = new Label(PluginI18n.t(
                "plugin.network.ui.system_dashboard_empty_body",
                "Add a Spring Discovery Server (Eureka, Consul, Spring Boot Admin, Nacos, or Kubernetes) in the Spring Discovery Server panel to populate live Actuator tiles."));
        sub.setWrapText(true);
        sub.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 11.5px; -fx-text-alignment: center;");
        emptyStateBox.getChildren().addAll(icon, title, sub);
    }

    /**
     * Rebuilds the top toolbar server switcher buttons for every discovered Spring server.
     */
    private void rebuildServerToolbar() {
        serverSwitcherBar.getChildren().clear();
        if (discoveredServers.isEmpty()) {
            Label none = new Label(PluginI18n.t(
                    "plugin.network.ui.toolbar_no_servers",
                    "No servers discovered"));
            none.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 11px; -fx-font-style: italic;");
            serverSwitcherBar.getChildren().add(none);
            return;
        }

        String activeId = activeServer != null ? activeServer.instanceId() : "";
        for (DiscoveredSpringServer srv : discoveredServers) {
            Circle dot = new Circle(4, Color.web(srv.connectivityStatus().getHexColor()));
            String chipText = DockerContainerInfo.isDockerSystem(srv)
                    ? "🐳 " + srv.appName()
                    : srv.displayLabel();
            Button btn = new Button(chipText, dot);
            btn.setGraphicTextGap(6);
            boolean isActive = srv.instanceId().equals(activeId);
            if (isActive) {
                btn.setStyle("-fx-background-color: -accent-color; -fx-text-fill: #ffffff; "
                        + "-fx-border-color: -accent-color; -fx-border-radius: 14px; -fx-background-radius: 14px; "
                        + "-fx-font-size: 11px; -fx-font-weight: bold; -fx-padding: 4 11; -fx-cursor: hand;");
            } else {
                btn.setStyle("-fx-background-color: -window-bg; -fx-text-fill: -text-color; "
                        + "-fx-border-color: -input-border; -fx-border-radius: 14px; -fx-background-radius: 14px; "
                        + "-fx-font-size: 11px; -fx-padding: 4 11; -fx-cursor: hand;");
            }
            btn.setTooltip(new Tooltip(srv.discoveryServerName() + " • " + srv.statusDetail()));
            btn.setOnAction(e -> {
                selectServer(srv);
                if (onServerSwitched != null) {
                    onServerSwitched.accept(srv);
                }
            });
            serverSwitcherBar.getChildren().add(btn);
        }
    }

    /**
     * Toggles visibility between the empty state and the TilesFX dashboard grid.
     */
    private void updateVisibilityForServerCount() {
        boolean hasServers = !discoveredServers.isEmpty();
        emptyStateBox.setVisible(!hasServers);
        emptyStateBox.setManaged(!hasServers);
        tilesPane.setVisible(hasServers);
        tilesPane.setManaged(hasServers);
        if (!hasServers) {
            statusBanner.setText(PluginI18n.t(
                    "plugin.network.ui.system_dashboard_waiting",
                    "Waiting for Spring Discovery Server instances..."));
            updatedLbl.setText("");
        }
    }

    /**
     * Populates all TilesFX tiles with the latest Spring Boot {@link ActuatorSnapshot}.
     *
     * @param snap fetched Actuator telemetry snapshot
     */
    private void applySnapshotToTiles(ActuatorSnapshot snap) {
        // Restore Spring Actuator tile titles
        healthTile.setTitle(PluginI18n.t("plugin.network.ui.tile_health", "Actuator Health"));
        systemCpuTile.setTitle(PluginI18n.t("plugin.network.ui.tile_system_cpu", "System CPU"));
        processCpuTile.setTitle(PluginI18n.t("plugin.network.ui.tile_process_cpu", "Process CPU"));
        jvmMemoryTile.setTitle(PluginI18n.t("plugin.network.ui.tile_jvm_memory", "JVM Memory"));
        jvmThreadsTile.setTitle(PluginI18n.t("plugin.network.ui.tile_jvm_threads", "JVM Threads"));
        jvmThreadsTile.setUnit("live");
        uptimeTile.setTitle(PluginI18n.t("plugin.network.ui.tile_uptime", "Process Uptime"));
        httpRequestsTile.setTitle(PluginI18n.t("plugin.network.ui.tile_http_requests", "HTTP Requests"));
        httpRequestsTile.setUnit("total");
        diskSpaceTile.setTitle(PluginI18n.t("plugin.network.ui.tile_disk_space", "Disk Used"));
        componentsTile.setTitle(PluginI18n.t("plugin.network.ui.tile_components", "Health Components"));
        infoEndpointsTile.setTitle(PluginI18n.t("plugin.network.ui.tile_app_info", "App Info & Endpoints"));

        updatedLbl.setText("Updated: " + TIME_FMT.format(snap.capturedAt()));
        String statusIcon = switch (snap.connectivityStatus()) {
            case GREEN -> "🟢";
            case YELLOW -> "🟡";
            case RED -> "🔴";
        };
        statusBanner.setText(statusIcon + " " + snap.appName() + " (" + snap.host() + ":" + snap.port()
                + ") — " + snap.statusDetail());
        statusBanner.setStyle("-fx-font-size: 11px; -fx-font-weight: bold; -fx-text-fill: "
                + snap.connectivityStatus().getHexColor() + ";");

        // 1. Health Tile
        healthTile.setDescription(snap.healthStatus());
        healthTile.setText(snap.actuatorUrl());
        if (snap.connectivityStatus() == ConnectivityStatus.GREEN && "UP".equalsIgnoreCase(snap.healthStatus())) {
            healthTile.setDescriptionColor(ACCENT_GREEN);
        } else if (snap.connectivityStatus() == ConnectivityStatus.YELLOW) {
            healthTile.setDescriptionColor(ACCENT_AMBER);
        } else {
            healthTile.setDescriptionColor(ACCENT_RED);
        }

        // 2. System & Process CPU
        systemCpuTile.setValue(snap.systemCpuUsage() >= 0 ? snap.systemCpuUsage() * 100.0 : 0.0);
        systemCpuTile.setText(snap.systemCpuUsage() >= 0 ? "system.cpu.usage" : "Unavailable");

        processCpuTile.setValue(snap.processCpuUsage() >= 0 ? snap.processCpuUsage() * 100.0 : 0.0);
        processCpuTile.setText(snap.processCpuUsage() >= 0 ? "process.cpu.usage" : "Unavailable");

        // 3. JVM Memory
        double memPct = snap.jvmMemoryPercent();
        jvmMemoryTile.setValue(memPct >= 0 ? memPct : 0.0);
        jvmMemoryTile.setText(snap.jvmMemoryUsedBytes() >= 0 && snap.jvmMemoryMaxBytes() > 0
                ? formatBytes(snap.jvmMemoryUsedBytes()) + " / " + formatBytes(snap.jvmMemoryMaxBytes())
                : "Unavailable");

        // 4. JVM Threads
        jvmThreadsTile.setValue(Math.max(0, snap.jvmThreadsLive()));
        jvmThreadsTile.setText(snap.jvmThreadsLive() >= 0
                ? "Peak: " + snap.jvmThreadsPeak() + " • Daemon: " + snap.jvmThreadsDaemon()
                : "Unavailable");

        // 5. Process Uptime
        uptimeTile.setDescription(snap.processUptimeSecs() >= 0 ? formatUptime(snap.processUptimeSecs()) : "--");
        uptimeTile.setText(snap.processUptimeSecs() >= 0 ? "process.uptime" : "Unavailable");

        // 6. HTTP Requests
        httpRequestsTile.setValue(Math.max(0, snap.httpRequestCount()));
        httpRequestsTile.setText(snap.httpRequestCount() >= 0
                ? String.format(Locale.ROOT, "Avg: %.1f ms • Max: %.1f ms",
                Math.max(0.0, snap.httpRequestMeanMs()), Math.max(0.0, snap.httpRequestMaxMs()))
                : "Unavailable");

        // 7. Disk Space
        double diskPct = snap.diskUsedPercent();
        diskSpaceTile.setValue(diskPct >= 0 ? diskPct : 0.0);
        diskSpaceTile.setText(snap.diskFreeBytes() >= 0 && snap.diskTotalBytes() > 0
                ? formatBytes(snap.diskFreeBytes()) + " free / " + formatBytes(snap.diskTotalBytes())
                : "Unavailable");

        // 8. Health Components
        if (snap.healthComponents().isEmpty()) {
            componentsTile.setDescription(snap.connectivityStatus() == ConnectivityStatus.GREEN ? "None reported" : "N/A");
            componentsTile.setText("Expose health details for component breakdown");
        } else {
            StringBuilder compSb = new StringBuilder();
            int shown = 0;
            for (Map.Entry<String, String> entry : snap.healthComponents().entrySet()) {
                if (shown++ >= 5) break;
                if (compSb.length() > 0) compSb.append(" • ");
                compSb.append(entry.getKey()).append(":").append(entry.getValue());
            }
            componentsTile.setDescription(snap.healthComponents().size() + " components");
            componentsTile.setText(compSb.toString());
        }

        // 9. App Info & Endpoints
        StringBuilder infoSb = new StringBuilder();
        if (!snap.appVersion().isBlank()) infoSb.append("v").append(snap.appVersion());
        if (!snap.javaVersion().isBlank()) {
            if (infoSb.length() > 0) infoSb.append(" • ");
            infoSb.append("Java ").append(snap.javaVersion());
        }
        if (!snap.springBootVersion().isBlank()) {
            if (infoSb.length() > 0) infoSb.append(" • ");
            infoSb.append("Boot ").append(snap.springBootVersion());
        }
        infoEndpointsTile.setDescription(infoSb.length() > 0 ? infoSb.toString() : snap.appName());
        infoEndpointsTile.setText(snap.availableEndpoints().isEmpty()
                ? "Actuator endpoints: --"
                : "Endpoints (" + snap.availableEndpoints().size() + "): "
                + String.join(", ", snap.availableEndpoints().subList(0, Math.min(6, snap.availableEndpoints().size()))));

        // 10. Security / Exposure Posture (flags sensitive exposed Actuator endpoints)
        securityPostureTile.setTitle(PluginI18n.t("plugin.network.ui.tile_security_posture", "Security Posture"));
        List<String> sensitive = snap.availableEndpoints().stream()
                .filter(ep -> ep.equalsIgnoreCase("env") || ep.equalsIgnoreCase("heapdump")
                        || ep.equalsIgnoreCase("shutdown") || ep.equalsIgnoreCase("beans")
                        || ep.equalsIgnoreCase("configprops"))
                .toList();
        if (snap.connectivityStatus() == ConnectivityStatus.RED) {
            securityPostureTile.setDescription("OFFLINE");
            securityPostureTile.setDescriptionColor(ACCENT_RED);
            securityPostureTile.setText("Host unreachable — check Threat & Outage Watch");
        } else if (!sensitive.isEmpty()) {
            securityPostureTile.setDescription("REVIEW");
            securityPostureTile.setDescriptionColor(ACCENT_AMBER);
            securityPostureTile.setText("Sensitive endpoints: " + String.join(", ", sensitive));
        } else {
            securityPostureTile.setDescription("OK");
            securityPostureTile.setDescriptionColor(ACCENT_GREEN);
            securityPostureTile.setText("No sensitive Actuator endpoints exposed");
        }
    }

    /**
     * Populates all TilesFX tiles with live Docker container telemetry from {@code docker stats}
     * and {@code docker inspect}.
     *
     * @param stats fetched {@link DockerContainerStats}
     */
    private void applyDockerStatsToTiles(DockerContainerStats stats) {
        updatedLbl.setText("Updated: " + TIME_FMT.format(stats.capturedAt()));
        String statusIcon = switch (stats.connectivityStatus()) {
            case GREEN -> "🟢";
            case YELLOW -> "🟡";
            case RED -> "🔴";
        };
        statusBanner.setText(statusIcon + " 🐳 " + stats.name() + " (" + stats.image() + ") — " + stats.status());
        statusBanner.setStyle("-fx-font-size: 11px; -fx-font-weight: bold; -fx-text-fill: "
                + stats.connectivityStatus().getHexColor() + ";");

        // 1. Container State & Healthcheck
        healthTile.setTitle(PluginI18n.t("plugin.network.ui.tile_docker_state", "Container State"));
        healthTile.setDescription(stats.state().toUpperCase(Locale.ROOT));
        healthTile.setText("Healthcheck: " + stats.healthStatus() + " • ID: " + stats.containerId());
        healthTile.setDescriptionColor(Color.web(stats.connectivityStatus().getHexColor()));

        // 2. Container CPU %
        systemCpuTile.setTitle(PluginI18n.t("plugin.network.ui.tile_docker_cpu", "Container CPU"));
        systemCpuTile.setValue(stats.cpuPercent() >= 0 ? Math.min(100.0, stats.cpuPercent()) : 0.0);
        systemCpuTile.setText(stats.cpuPercent() >= 0
                ? String.format(Locale.ROOT, "%.2f%% total CPU", stats.cpuPercent())
                : "Container not running");

        // 3. Restart / Stability Gauge (uses processCpuTile slot for Restart/OOM indicator)
        processCpuTile.setTitle(PluginI18n.t("plugin.network.ui.tile_docker_mem_gauge", "Memory Gauge"));
        processCpuTile.setValue(stats.memoryPercent() >= 0 ? Math.min(100.0, stats.memoryPercent()) : 0.0);
        processCpuTile.setText(stats.memoryUsageText());

        // 4. Container Memory Usage %
        jvmMemoryTile.setTitle(PluginI18n.t("plugin.network.ui.tile_docker_memory", "Container Memory"));
        jvmMemoryTile.setValue(stats.memoryPercent() >= 0 ? Math.min(100.0, stats.memoryPercent()) : 0.0);
        jvmMemoryTile.setText(stats.memoryUsageText());

        // 5. PIDs
        jvmThreadsTile.setTitle(PluginI18n.t("plugin.network.ui.tile_docker_pids", "Container PIDs"));
        jvmThreadsTile.setUnit("pids");
        jvmThreadsTile.setValue(Math.max(0, stats.pids()));
        jvmThreadsTile.setText("Restarts: " + stats.restartCount() + " • Exit: " + stats.exitCode());

        // 6. Status / Uptime
        uptimeTile.setTitle(PluginI18n.t("plugin.network.ui.tile_docker_uptime", "Container Status"));
        uptimeTile.setDescription(stats.status());
        uptimeTile.setText(stats.startedAt().isBlank() ? "Not started" : "Started: " + stats.startedAt());

        // 7. Restarts Counter
        httpRequestsTile.setTitle(PluginI18n.t("plugin.network.ui.tile_docker_restarts", "Restart Count"));
        httpRequestsTile.setUnit("restarts");
        httpRequestsTile.setValue(Math.max(0, stats.restartCount()));
        httpRequestsTile.setText(stats.oomKilled() ? "⚠ OOMKilled = true" : "OOMKilled: false • Exit: " + stats.exitCode());

        // 8. Mounts / Disk I/O
        diskSpaceTile.setTitle(PluginI18n.t("plugin.network.ui.tile_docker_block_io", "Block I/O"));
        diskSpaceTile.setValue(stats.cpuPercent() >= 0 ? Math.min(100.0, stats.memoryPercent() >= 0 ? stats.memoryPercent() : 0.0) : 0.0);
        diskSpaceTile.setText("Block I/O: " + stats.blockIo() + " • Mounts: " + stats.mountsCount());

        // 9. Network I/O & IP
        componentsTile.setTitle(PluginI18n.t("plugin.network.ui.tile_docker_network", "Network & I/O"));
        componentsTile.setDescription(stats.netIo());
        String netSub = (stats.ipAddress().isBlank() ? "No IP" : "IP: " + stats.ipAddress())
                + (stats.networks().isBlank() ? "" : " • " + stats.networks());
        componentsTile.setText(netSub);

        // 10. Image & Ports
        infoEndpointsTile.setTitle(PluginI18n.t("plugin.network.ui.tile_docker_image_ports", "Image & Ports"));
        infoEndpointsTile.setDescription(stats.image().isBlank() ? stats.name() : stats.image());
        infoEndpointsTile.setText(stats.ports().isBlank() ? "No published ports" : "Ports: " + stats.ports());

        // 11. Container Security / Stability Posture
        securityPostureTile.setTitle(PluginI18n.t("plugin.network.ui.tile_security_posture", "Security Posture"));
        if (stats.oomKilled() || "unhealthy".equalsIgnoreCase(stats.healthStatus()) || stats.exitCode() != 0) {
            securityPostureTile.setDescription("ALERT");
            securityPostureTile.setDescriptionColor(ACCENT_RED);
            securityPostureTile.setText("OOM=" + stats.oomKilled() + " • Health=" + stats.healthStatus() + " • Exit=" + stats.exitCode());
        } else if (stats.restartCount() >= 3 || stats.connectivityStatus() == ConnectivityStatus.YELLOW) {
            securityPostureTile.setDescription("WATCH");
            securityPostureTile.setDescriptionColor(ACCENT_AMBER);
            securityPostureTile.setText("Restarts: " + stats.restartCount() + " • Image: " + stats.image());
        } else {
            securityPostureTile.setDescription("OK");
            securityPostureTile.setDescriptionColor(ACCENT_GREEN);
            securityPostureTile.setText("Stable • Image: " + stats.image());
        }
    }

    // -------------------------------------------------------------------------
    // TilesFX Factory Helpers
    // -------------------------------------------------------------------------

    /**
     * Creates a TilesFX circular progress gauge tile (0–100%).
     *
     * @param title   tile title
     * @param unit    measurement unit
     * @param barCol  accent bar color
     * @return configured {@link Tile}
     */
    private static Tile buildCircularTile(String title, String unit, Color barCol) {
        return TileBuilder.create()
                .skinType(SkinType.CIRCULAR_PROGRESS)
                .prefSize(215, 175)
                .title(title)
                .unit(unit)
                .minValue(0)
                .maxValue(100)
                .value(0)
                .decimals(1)
                .backgroundColor(TILE_BG)
                .titleColor(TILE_SUB)
                .valueColor(TILE_FG)
                .unitColor(TILE_SUB)
                .textColor(TILE_SUB)
                .barColor(barCol)
                .barBackgroundColor(Color.web("#334155"))
                .animated(false)
                .build();
    }

    /**
     * Creates a TilesFX percentage tile (0–100%) with subtitle text.
     *
     * @param title  tile title
     * @param barCol accent bar color
     * @return configured {@link Tile}
     */
    private static Tile buildPercentageTile(String title, Color barCol) {
        return TileBuilder.create()
                .skinType(SkinType.PERCENTAGE)
                .prefSize(215, 175)
                .title(title)
                .unit("%")
                .minValue(0)
                .maxValue(100)
                .value(0)
                .decimals(1)
                .backgroundColor(TILE_BG)
                .titleColor(TILE_SUB)
                .valueColor(TILE_FG)
                .unitColor(TILE_SUB)
                .textColor(TILE_SUB)
                .barColor(barCol)
                .barBackgroundColor(Color.web("#334155"))
                .animated(false)
                .build();
    }

    /**
     * Creates a TilesFX numeric counter tile.
     *
     * @param title  tile title
     * @param unit   counter unit label
     * @param valCol value color
     * @return configured {@link Tile}
     */
    private static Tile buildNumberTile(String title, String unit, Color valCol) {
        return TileBuilder.create()
                .skinType(SkinType.NUMBER)
                .prefSize(215, 175)
                .title(title)
                .unit(unit)
                .value(0)
                .decimals(0)
                .backgroundColor(TILE_BG)
                .titleColor(TILE_SUB)
                .valueColor(valCol)
                .unitColor(TILE_SUB)
                .textColor(TILE_SUB)
                .textVisible(true)
                .animated(false)
                .build();
    }

    /**
     * Creates a TilesFX text/summary tile for status, uptime, components, and application info.
     *
     * @param title       tile title
     * @param description primary large display text
     * @param footerText  bottom caption text
     * @return configured {@link Tile}
     */
    private static Tile buildTextTile(String title, String description, String footerText) {
        return TileBuilder.create()
                .skinType(SkinType.TEXT)
                .prefSize(215, 175)
                .title(title)
                .description(description)
                .text(footerText)
                .backgroundColor(TILE_BG)
                .titleColor(TILE_SUB)
                .descriptionColor(TILE_FG)
                .textColor(TILE_SUB)
                .textVisible(true)
                .animated(false)
                .build();
    }

    /**
     * Formats a byte count into human-readable MiB / GiB units.
     *
     * @param bytes byte count
     * @return formatted string
     */
    static String formatBytes(long bytes) {
        if (bytes < 0) return "--";
        double gb = bytes / (1024.0 * 1024.0 * 1024.0);
        if (gb >= 1.0) {
            return String.format(Locale.ROOT, "%.2f GB", gb);
        }
        double mb = bytes / (1024.0 * 1024.0);
        return String.format(Locale.ROOT, "%.1f MB", mb);
    }

    /**
     * Formats an uptime duration in seconds into {@code Xd Xh Xm Xs}.
     *
     * @param totalSeconds uptime in seconds
     * @return human-readable duration string
     */
    static String formatUptime(double totalSeconds) {
        long secs = Math.max(0L, (long) totalSeconds);
        long days = secs / 86400;
        long hours = (secs % 86400) / 3600;
        long mins = (secs % 3600) / 60;
        long rem = secs % 60;
        if (days > 0) {
            return String.format(Locale.ROOT, "%dd %dh %dm", days, hours, mins);
        }
        if (hours > 0) {
            return String.format(Locale.ROOT, "%dh %dm %ds", hours, mins, rem);
        }
        return String.format(Locale.ROOT, "%dm %ds", mins, rem);
    }
}
