package com.nadia.plugin.network.ui;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginChatTurn;
import com.nadia.app.plugin.api.PluginI18n;
import com.nadia.plugin.network.NetworkOpsExtensions;
import com.nadia.plugin.network.model.ApprovedNetworkEntity;
import com.nadia.plugin.network.model.DiscoveredSpringServer;
import com.nadia.plugin.network.model.SpringDiscoveryServerConfig;
import com.nadia.plugin.network.service.DockerComposeDeployService;
import com.nadia.plugin.network.service.DockerMonitorService;
import com.nadia.plugin.network.service.NetworkScannerService;
import com.nadia.plugin.network.service.NocEventBus;
import com.nadia.plugin.network.service.NetworkScannerService.Device;
import com.nadia.plugin.network.service.NetworkScannerService.GeoLocation;
import com.nadia.plugin.network.service.NetworkToolsHelper;
import com.nadia.plugin.network.service.NetworkToolsHelper.OpenServiceInfo;
import com.nadia.plugin.network.service.NetworkToolsHelper.WanHealthSnapshot;
import com.nadia.plugin.network.service.SpringDiscoveryService;
import com.nadia.plugin.network.store.NetworkDeviceMetadataStore;
import com.nadia.plugin.network.store.NetworkDeviceMetadataStore.DeviceMetadata;
import com.nadia.plugin.network.store.SpringDiscoveryStore;
import com.nadia.plugin.network.service.PassiveNetworkListenerService;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.util.Duration;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

import java.io.File;
import java.net.URI;
import java.nio.file.Files;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Interactive Network Operations Center (NOC) JavaFX workspace view featuring:
 * <ul>
 *   <li>Live WAN / Gateway / DNS Health monitor with 30-second auto-refresh.</li>
 *   <li>Zero-Trust network approval and MAC OUI vendor database synchronization.</li>
 *   <li><b>LAN Topology</b> tab with 2D topology graph and Recent Network Events strip.</li>
 *   <li><b>Inventory &amp; Security Audit</b> tab with filterable device table, batch port audit,
 *       custom device labeling, Wake-on-LAN, and CSV / Markdown report export.</li>
 *   <li><b>Diagnostics Toolbox</b> tab with Port Scan &amp; Banner Grab, Traceroute, DNS &amp; WHOIS,
 *       Geo-IP lookup, and Wake-on-LAN.</li>
 *   <li><b>Approved Networks</b> tab for Zero-Trust subnet management and revocation.</li>
 * </ul>
 */
public class NetworkOpsWindowView extends BorderPane {

    /** Timestamp formatter for event log entries. */
    private static final DateTimeFormatter EVENT_TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");
    /** Timestamp formatter for approved network timestamps. */
    private static final DateTimeFormatter DATE_TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    /** Network scanning and Zero-Trust approval service. */
    private final NetworkScannerService scannerService;
    /** Optional passive mDNS/SSDP network listener service. */
    private final PassiveNetworkListenerService passiveListener;
    /** Store persisting user-assigned device nicknames, trust flags, and notes. */
    private final NetworkDeviceMetadataStore metadataStore;
    /** Optional callback notifying the Smart Home &amp; Devices Hub to refresh after a LAN scan or approval. */
    private final Runnable onHubRefreshRequested;
    /** Service managing Spring Discovery Servers and Spring Boot Actuator telemetry. */
    private final SpringDiscoveryService springDiscoveryService;
    /** Service managing local Docker CLI container discovery and telemetry. */
    private final DockerMonitorService dockerMonitorService;
    /** Optional host plugin context used for invoking specialist staff personas (e.g., Network Operations Engineer). */
    private final NadiaPluginContext pluginContext;
    /** Centralized NOC event bus for system-added, user-action, compose, and telemetry-change events. */
    private final NocEventBus nocEventBus;
    /** Primary center TabPane hosting System Dashboard and all LAN/NOC tabs. */
    private TabPane primaryTabs;
    /** System Dashboard tab reference for automatic focus when selecting a discovered Spring server. */
    private Tab systemDashboardTab;
    /** TilesFX System Dashboard view displaying Actuator metrics for the active Spring server. */
    private SystemDashboardView systemDashboardView;
    /** Left-docked (draggable) Spring Discovery Server panel. */
    private SpringDiscoveryPanel springDiscoveryPanel;

    /** Status pill displaying Zero-Trust approval state for the active subnet. */
    private final Label networkStatusLabel = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.ui.detecting_network", "Detecting network..."));
    /** Action button approving the current LAN subnet under Zero-Trust policy. */
    private final Button approveBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.ui.approve_current_network", "✅ Approve Current Network"));
    /** Action button synchronizing the local MAC OUI vendor database. */
    private final Button syncOuiBtn = new Button("🔄 Sync MAC OUI");
    /** Action button triggering a full LAN device scan and topology refresh. */
    private final Button scanBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.ui.scan_lan", "🔍 Scan LAN"));

    /** Live WAN / Gateway / DNS health indicators. */
    private final Label gwHealthLbl = new Label("Gateway: --");
    private final Label wanHealthLbl = new Label("WAN (1.1.1.1): --");
    private final Label dnsHealthLbl = new Label("DNS: --");
    private final Label toolbarFeedbackLbl = new Label("");

    /** Interactive 2D LAN topology graph canvas. */
    private final NetworkTopologyGraphView topologyView = new NetworkTopologyGraphView();
    /** Recent network events list displayed below the topology graph. */
    private final ObservableList<String> recentEvents = FXCollections.observableArrayList();
    /** Set of previously seen device IPs used to detect newly joined devices across scans. */
    private final Set<String> seenDeviceIps = ConcurrentHashMap.newKeySet();

    /** Backing list of discovered LAN devices for the Inventory &amp; Security Audit table. */
    private final ObservableList<Device> inventoryDevices = FXCollections.observableArrayList();
    /** Cached open service ports per IP from port audits. */
    private final Map<String, List<OpenServiceInfo>> openPortsByIp = new ConcurrentHashMap<>();
    /** Inventory table view reference for selection and refresh. */
    private TableView<Device> inventoryTable;
    /** Quick device selector in the Diagnostics Toolbox. */
    private ComboBox<String> diagDevicePicker;
    /** Approved networks backing list. */
    private final ObservableList<ApprovedNetworkEntity> approvedNetworks = FXCollections.observableArrayList();

    /** Active default gateway IP cached from the last network detection. */
    private volatile String currentGatewayIp = "";
    /** Guards against overlapping manual and automatic LAN scans. */
    private final AtomicBoolean lanScanInProgress = new AtomicBoolean(false);
    /** Tracks previous WAN reachability to emit {@code wan_outage_detected} only on healthy -> down transitions. */
    private final AtomicBoolean lastWanHealthy = new AtomicBoolean(true);
    /** Tracks previous DNS reachability to emit {@code wan_outage_detected} only on healthy -> down transitions. */
    private final AtomicBoolean lastDnsHealthy = new AtomicBoolean(true);
    /** Periodic scheduler for WAN/Gateway health checks; shut down when detached from scene. */
    private final ScheduledExecutorService healthScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "noc-wan-health");
        t.setDaemon(true);
        return t;
    });
    /** 1-minute JavaFX Timeline publishing periodic {@code system_data_review} snapshots while NOC is open. */
    private final Timeline systemDataReviewTimeline;

    /**
     * Constructs a {@code NetworkOpsWindowView} without a Hub refresh callback or explicit metadata store.
     *
     * @param scannerService  network scanning service
     * @param passiveListener optional passive network listener
     */
    public NetworkOpsWindowView(NetworkScannerService scannerService,
                                PassiveNetworkListenerService passiveListener) {
        this(scannerService, passiveListener, new NetworkDeviceMetadataStore(null), null);
    }

    /**
     * Constructs a {@code NetworkOpsWindowView} with a Hub refresh callback and default metadata store.
     *
     * @param scannerService        network scanning service
     * @param passiveListener       optional passive network listener
     * @param onHubRefreshRequested optional callback to refresh Smart Home &amp; Devices Hub cards
     */
    public NetworkOpsWindowView(NetworkScannerService scannerService,
                                PassiveNetworkListenerService passiveListener,
                                Runnable onHubRefreshRequested) {
        this(scannerService, passiveListener, new NetworkDeviceMetadataStore(null), onHubRefreshRequested);
    }

    /**
     * Constructs a {@code NetworkOpsWindowView} with metadata store and Hub refresh callback,
     * initializing a default {@link SpringDiscoveryService}.
     *
     * @param scannerService        network scanning service
     * @param passiveListener       optional passive network listener
     * @param metadataStore         device nickname/trust metadata store
     * @param onHubRefreshRequested optional callback to refresh Smart Home &amp; Devices Hub cards
     */
    public NetworkOpsWindowView(NetworkScannerService scannerService,
                                PassiveNetworkListenerService passiveListener,
                                NetworkDeviceMetadataStore metadataStore,
                                Runnable onHubRefreshRequested) {
        this(scannerService, passiveListener, metadataStore,
                new SpringDiscoveryService(new SpringDiscoveryStore(null)), onHubRefreshRequested);
    }

    /**
     * Constructs a fully-featured, themed 3-pane {@code NetworkOpsWindowView} with draggable Left/Right
     * side panels, Spring Discovery Server integration, and the TilesFX System Dashboard primary tab.
     *
     * @param scannerService         network scanning service
     * @param passiveListener        optional passive network listener
     * @param metadataStore          device nickname/trust metadata store
     * @param springDiscoveryService Spring discovery &amp; Actuator service
     * @param onHubRefreshRequested  optional callback to refresh Smart Home &amp; Devices Hub cards
     */
    public NetworkOpsWindowView(NetworkScannerService scannerService,
                                PassiveNetworkListenerService passiveListener,
                                NetworkDeviceMetadataStore metadataStore,
                                SpringDiscoveryService springDiscoveryService,
                                Runnable onHubRefreshRequested) {
        this(scannerService, passiveListener, metadataStore, springDiscoveryService,
                new DockerMonitorService(), onHubRefreshRequested);
    }

    /**
     * Constructs a fully-featured, themed 3-pane {@code NetworkOpsWindowView} with draggable Left/Right
     * side panels, Spring Discovery/Direct Server &amp; Docker container monitoring, and the TilesFX System Dashboard.
     *
     * @param scannerService         network scanning service
     * @param passiveListener        optional passive network listener
     * @param metadataStore          device nickname/trust metadata store
     * @param springDiscoveryService Spring discovery &amp; Actuator service
     * @param dockerMonitorService   local Docker CLI container monitor service
     * @param onHubRefreshRequested  optional callback to refresh Smart Home &amp; Devices Hub cards
     */
    public NetworkOpsWindowView(NetworkScannerService scannerService,
                                PassiveNetworkListenerService passiveListener,
                                NetworkDeviceMetadataStore metadataStore,
                                SpringDiscoveryService springDiscoveryService,
                                DockerMonitorService dockerMonitorService,
                                Runnable onHubRefreshRequested) {
        this(scannerService, passiveListener, metadataStore, springDiscoveryService,
                dockerMonitorService, null, onHubRefreshRequested);
    }

    /**
     * Constructs a fully-featured, themed 3-pane {@code NetworkOpsWindowView} with draggable Left/Right
     * side panels, Monitored Systems (Spring + Docker), Docker Deployment panel, and TilesFX System Dashboard.
     *
     * @param scannerService         network scanning service
     * @param passiveListener        optional passive network listener
     * @param metadataStore          device nickname/trust metadata store
     * @param springDiscoveryService Spring discovery &amp; Actuator service
     * @param dockerMonitorService   local Docker CLI container monitor service
     * @param pluginContext          optional host {@link NadiaPluginContext}
     * @param onHubRefreshRequested  optional callback to refresh Smart Home &amp; Devices Hub cards
     */
    public NetworkOpsWindowView(NetworkScannerService scannerService,
                                PassiveNetworkListenerService passiveListener,
                                NetworkDeviceMetadataStore metadataStore,
                                SpringDiscoveryService springDiscoveryService,
                                DockerMonitorService dockerMonitorService,
                                NadiaPluginContext pluginContext,
                                Runnable onHubRefreshRequested) {
        this.scannerService = scannerService;
        this.passiveListener = passiveListener;
        this.metadataStore = metadataStore != null ? metadataStore : new NetworkDeviceMetadataStore(null);
        this.springDiscoveryService = springDiscoveryService != null
                ? springDiscoveryService
                : new SpringDiscoveryService(new SpringDiscoveryStore(null));
        this.dockerMonitorService = dockerMonitorService != null
                ? dockerMonitorService
                : new DockerMonitorService();
        this.pluginContext = pluginContext;
        this.nocEventBus = new NocEventBus(pluginContext);
        this.springDiscoveryService.setEventBus(this.nocEventBus);
        this.dockerMonitorService.setEventBus(this.nocEventBus);
        this.nocEventBus.bindMonitoredSystemsSources(this.springDiscoveryService, this.dockerMonitorService);
        this.onHubRefreshRequested = onHubRefreshRequested;

        // Forward live NOC events into the Recent Network Events feed (summarizing large JSON review payloads)
        this.nocEventBus.addListener(ev -> Platform.runLater(() -> {
            String ts = LocalTime.now().format(EVENT_TIME_FMT);
            String summary = NocEventBus.EVENT_SYSTEM_DATA_REVIEW.equals(ev.eventType())
                    ? "Monitored systems JSON snapshot (" + ev.details().length() + " chars)"
                    : ev.details();
            recentEvents.add(0, "[" + ts + "] 📡 [" + ev.eventType() + "] " + ev.target() + " — " + summary);
            while (recentEvents.size() > 80) {
                recentEvents.remove(recentEvents.size() - 1);
            }
        }));

        getStyleClass().add("settings-tab-content");
        setStyle("-fx-background-color: -window-bg;");
        setPadding(new Insets(12));
        setTop(buildTopHeader());
        setCenter(buildThreePaneWorkspace());

        // 1-minute periodic system_data_review event while the Network Ops Center view is open
        systemDataReviewTimeline = new Timeline(new KeyFrame(Duration.minutes(1), e -> {
            if (getScene() != null) {
                Thread.ofVirtual().name("noc-periodic-system-review").start(() ->
                        nocEventBus.publishSystemDataReview(
                                "Monitored Systems",
                                "Periodic 1-minute NOC system data review"));
            }
        }));
        systemDataReviewTimeline.setCycleCount(Animation.INDEFINITE);

        // Automatically trigger a LAN scan and start 1-minute system_data_review whenever the NOC view is opened,
        // pausing the 1-minute review timeline when closed/detached
        sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (oldScene == null && newScene != null) {
                runFullLanScan();
                systemDataReviewTimeline.play();
            } else if (oldScene != null && newScene == null) {
                systemDataReviewTimeline.pause();
                healthScheduler.shutdownNow();
            }
        });

        refreshCurrentNetwork();
        refreshApprovedNetworks();
        refreshPassiveEvents();
        healthScheduler.scheduleAtFixedRate(this::refreshWanHealth, 1, 30, TimeUnit.SECONDS);
    }

    /**
     * Builds the 3-pane NOC workspace: draggable Left Panel, Primary Center TabPane, and draggable Right Panel.
     *
     * @return configured {@link SplitPane}
     */
    private SplitPane buildThreePaneWorkspace() {
        DraggablePanelDock.DockCoordinator coordinator = new DraggablePanelDock.DockCoordinator();
        DraggablePanelDock leftDock = new DraggablePanelDock(DraggablePanelDock.Side.LEFT, coordinator);
        DraggablePanelDock rightDock = new DraggablePanelDock(DraggablePanelDock.Side.RIGHT, coordinator);
        coordinator.registerDocks(leftDock, rightDock);

        // Primary Center Display: System Dashboard (TilesFX) + moved existing NOC views
        primaryTabs = buildMainTabs();

        // Left Panel (1st panel): Monitored Systems (Spring Discovery, Direct Servers & Docker Containers)
        springDiscoveryPanel = new SpringDiscoveryPanel(
                springDiscoveryService,
                dockerMonitorService,
                selectedServer -> {
                    if (systemDashboardView != null) {
                        systemDashboardView.selectServer(selectedServer);
                    }
                    if (primaryTabs != null && systemDashboardTab != null) {
                        primaryTabs.getSelectionModel().select(systemDashboardTab);
                    }
                },
                allServers -> {
                    if (systemDashboardView != null) {
                        systemDashboardView.updateDiscoveredServers(allServers);
                    }
                });
        springDiscoveryPanel.setEventBus(nocEventBus);

        DraggablePanelDock.DockPanelCard springDiscoveryCard = new DraggablePanelDock.DockPanelCard(
                "spring-discovery-server",
                PluginI18n.t("plugin.network.ui.monitored_systems", "Monitored Systems"),
                springDiscoveryPanel,
                coordinator);
        coordinator.addPanel(springDiscoveryCard, leftDock);

        // Right Panel (1st control panel): Docker Deployment (draggable between Right and Left panels)
        DockerComposeDeployService composeDeployService = new DockerComposeDeployService();
        composeDeployService.setEventBus(nocEventBus);
        DockerDeploymentPanel dockerDeployPanel = new DockerDeploymentPanel(
                composeDeployService,
                pluginContext,
                () -> {
                    if (springDiscoveryPanel != null) {
                        Platform.runLater(springDiscoveryPanel::refreshAllDiscoveryServers);
                    }
                });
        DraggablePanelDock.DockPanelCard dockerDeployCard = new DraggablePanelDock.DockPanelCard(
                "noc-docker-deployment",
                PluginI18n.t("plugin.network.ui.docker_deployment_header", "Docker Deployment"),
                dockerDeployPanel,
                coordinator);
        coordinator.addPanel(dockerDeployCard, rightDock);

        // Right Panel (2nd control panel): Threat & Outage Watch (draggable between Right and Left panels)
        ThreatAndOutagePanel threatOutagePanel = new ThreatAndOutagePanel(pluginContext, nocEventBus);
        DraggablePanelDock.DockPanelCard threatOutageCard = new DraggablePanelDock.DockPanelCard(
                "noc-threat-outage-watch",
                PluginI18n.t("plugin.network.ui.threat_outage_header", "Threat & Outage Watch"),
                threatOutagePanel,
                coordinator);
        coordinator.addPanel(threatOutageCard, rightDock);

        SplitPane splitPane = new SplitPane(leftDock, primaryTabs, rightDock);
        splitPane.setOrientation(Orientation.HORIZONTAL);
        splitPane.setDividerPositions(0.22, 0.80);
        splitPane.setStyle("-fx-background-color: transparent; -fx-padding: 0;");
        SplitPane.setResizableWithParent(leftDock, false);
        SplitPane.setResizableWithParent(rightDock, false);
        return splitPane;
    }

    /**
     * Builds the top header combining the NOC toolbar and the live WAN / Gateway Health monitor strip.
     *
     * @return styled {@link VBox} header
     */
    private VBox buildTopHeader() {
        HBox bar = new HBox(10);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(10, 14, 10, 14));
        bar.setStyle("-fx-background-color: -header-bg; -fx-border-color: -window-border; "
                + "-fx-border-width: 1px; -fx-border-radius: 10px 10px 0 0; -fx-background-radius: 10px 10px 0 0;");

        Label title = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.ui.network_operations_center", "🌐 Network Operations Center"));
        title.setStyle("-fx-font-size: 15px; -fx-font-weight: bold; -fx-text-fill: -title-color;");

        networkStatusLabel.setStyle("-fx-font-size: 11.5px; -fx-font-weight: bold; -fx-text-fill: -text-muted; "
                + "-fx-background-color: -input-bg; -fx-border-color: -input-border; "
                + "-fx-border-radius: 12px; -fx-background-radius: 12px; -fx-padding: 3 10;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        syncOuiBtn.getStyleClass().add("settings-btn");
        syncOuiBtn.setStyle(secondaryBtnStyle());
        syncOuiBtn.setTooltip(new Tooltip("Download and refresh the Nmap MAC OUI vendor prefix database"));
        syncOuiBtn.setOnAction(e -> {
            syncOuiBtn.setDisable(true);
            toolbarFeedbackLbl.setText("⏳ Syncing MAC OUI database...");
            Thread.ofVirtual().name("noc-sync-oui").start(() -> {
                try {
                    Map<String, Object> res = scannerService.syncMacPrefixesDatabase();
                    String msg = res != null ? String.valueOf(res.getOrDefault("status", "Synced")) : "Synced";
                    Platform.runLater(() -> {
                        toolbarFeedbackLbl.setText("✅ MAC OUI: " + msg);
                        syncOuiBtn.setDisable(false);
                    });
                } catch (Exception ex) {
                    Platform.runLater(() -> {
                        toolbarFeedbackLbl.setText("⚠ OUI Sync failed: " + ex.getMessage());
                        syncOuiBtn.setDisable(false);
                    });
                }
            });
        });

        approveBtn.getStyleClass().add("settings-btn");
        approveBtn.setStyle("-fx-background-color: rgba(16, 185, 129, 0.22); -fx-text-fill: #6ee7b7; "
                + "-fx-border-color: rgba(16, 185, 129, 0.55); -fx-border-radius: 6px; -fx-background-radius: 6px; "
                + "-fx-font-size: 11.5px; -fx-font-weight: bold; -fx-padding: 6 12; -fx-cursor: hand;");
        approveBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.tooltip.approve_the_current_network_for_trusted", "Approve the current network for trusted LAN discovery and device control")));
        approveBtn.setOnAction(e -> Thread.ofVirtual().name("noc-approve-net").start(() -> {
            NetworkScannerService.CurrentNetwork cur = scannerService.detectCurrentNetwork();
            if (cur != null && cur.isConnected()) {
                scannerService.approveNetwork(cur.subnetPrefix(), cur.gatewayIp(), cur.gatewayMac(),
                        "Home/Office LAN", "Operator", "Approved via NOC UI");
            }
            refreshCurrentNetwork();
            refreshApprovedNetworks();
            if (onHubRefreshRequested != null) {
                onHubRefreshRequested.run();
            }
        }));

        scanBtn.getStyleClass().add("settings-btn");
        scanBtn.setStyle(primaryBtnStyle());
        scanBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.tooltip.scan_the_local_network_for_connected", "Scan the local network for connected devices and update topology")));
        scanBtn.setOnAction(e -> runFullLanScan());

        bar.getChildren().addAll(title, networkStatusLabel, spacer, syncOuiBtn, approveBtn, scanBtn);

        // Live WAN / Gateway Health Strip
        HBox healthStrip = new HBox(14);
        healthStrip.setAlignment(Pos.CENTER_LEFT);
        healthStrip.setPadding(new Insets(6, 14, 6, 14));
        healthStrip.setStyle("-fx-background-color: -input-bg; -fx-border-color: -window-border; "
                + "-fx-border-width: 0 1px 1px 1px; -fx-border-radius: 0 0 10px 10px; -fx-background-radius: 0 0 10px 10px;");

        Label healthTitle = new Label("💓 WAN & Gateway Health:");
        healthTitle.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 11px; -fx-font-weight: bold;");

        styleHealthPill(gwHealthLbl, -1);
        styleHealthPill(wanHealthLbl, -1);
        styleHealthPill(dnsHealthLbl, -1);

        Button checkNowBtn = new Button("↻ Check");
        checkNowBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: -text-muted; -fx-border-color: -input-border; "
                + "-fx-border-radius: 5px; -fx-background-radius: 5px; -fx-font-size: 10.5px; -fx-padding: 2 8; -fx-cursor: hand;");
        checkNowBtn.setOnAction(e -> Thread.ofVirtual().name("noc-wan-manual").start(this::refreshWanHealth));

        Region healthSpacer = new Region();
        HBox.setHgrow(healthSpacer, Priority.ALWAYS);

        toolbarFeedbackLbl.setStyle("-fx-text-fill: #7dd3fc; -fx-font-size: 11px;");

        healthStrip.getChildren().addAll(healthTitle, gwHealthLbl, wanHealthLbl, dnsHealthLbl, checkNowBtn, healthSpacer, toolbarFeedbackLbl);

        VBox header = new VBox(0, bar, healthStrip);
        BorderPane.setMargin(header, new Insets(0, 0, 10, 0));
        return header;
    }

    /**
     * Builds the primary center {@link TabPane} containing the new <b>System Dashboard</b> (TilesFX)
     * tab alongside the existing NOC views (LAN Topology, Inventory &amp; Security Audit,
     * Diagnostics Toolbox, and Approved Networks).
     *
     * @return styled {@link TabPane}
     */
    private TabPane buildMainTabs() {
        TabPane tabs = new TabPane();
        tabs.getStyleClass().addAll("settings-tab-pane", "wave5-tab-pane");
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);

        systemDashboardView = new SystemDashboardView(
                springDiscoveryService,
                dockerMonitorService,
                switchedServer -> {
                    if (springDiscoveryPanel != null && switchedServer != null) {
                        springDiscoveryPanel.setSelectedInstanceId(switchedServer.instanceId());
                    }
                });
        systemDashboardTab = new Tab(
                PluginI18n.t("plugin.network.ui.system_dashboard_tab", "📊 System Dashboard"),
                systemDashboardView);

        Tab topoTab = new Tab(PluginI18n.t("plugin.network.ui.lan_topology_tab", "🌐 LAN Topology"), buildTopologyTab());
        Tab inventoryTab = new Tab(PluginI18n.t("plugin.network.ui.inventory_audit_tab", "📋 Inventory & Security Audit"), buildInventoryTab());
        Tab diagTab = new Tab(PluginI18n.t("plugin.network.ui.diagnostics_toolbox_tab", "🧭 Diagnostics Toolbox"), buildDiagnosticsTab());
        Tab approvedTab = new Tab(PluginI18n.t("plugin.network.ui.approved_networks_tab", "🛡 Approved Networks"), buildApprovedNetworksTab());

        tabs.getTabs().addAll(systemDashboardTab, topoTab, inventoryTab, diagTab, approvedTab);
        return tabs;
    }

    /**
     * Builds Tab 1: Interactive 2D LAN Topology Graph + Recent Network Events strip.
     *
     * @return {@link VBox} tab content
     */
    private VBox buildTopologyTab() {
        VBox topoCard = new VBox(topologyView);
        VBox.setVgrow(topologyView, Priority.ALWAYS);
        topoCard.setStyle("-fx-background-color: -input-bg; -fx-border-color: -window-border; "
                + "-fx-border-width: 1px; -fx-border-radius: 10px; -fx-background-radius: 10px; -fx-padding: 6px;");
        VBox.setVgrow(topoCard, Priority.ALWAYS);

        // Recent Network Events strip
        Label eventsTitle = new Label("📡 Recent Network Events (New Devices & Passive Listener)");
        eventsTitle.setStyle("-fx-text-fill: -title-color; -fx-font-size: 12px; -fx-font-weight: bold;");

        Region evSpacer = new Region();
        HBox.setHgrow(evSpacer, Priority.ALWAYS);

        Button refreshEvBtn = new Button("↻ Refresh Events");
        refreshEvBtn.setStyle(secondaryBtnStyle());
        refreshEvBtn.setOnAction(e -> refreshPassiveEvents());

        HBox evHeader = new HBox(8, eventsTitle, evSpacer, refreshEvBtn);
        evHeader.setAlignment(Pos.CENTER_LEFT);

        ListView<String> eventsList = new ListView<>(recentEvents);
        eventsList.setPrefHeight(115);
        eventsList.setPlaceholder(new Label("No recent LAN events yet — click 🔍 Scan LAN to discover devices."));
        eventsList.setStyle("-fx-background-color: -window-bg; -fx-control-inner-background: -window-bg; "
                + "-fx-border-color: -input-border; -fx-border-radius: 6px; -fx-font-size: 11px;");

        VBox eventsCard = new VBox(6, evHeader, eventsList);
        eventsCard.setPadding(new Insets(8, 10, 8, 10));
        eventsCard.setStyle("-fx-background-color: -header-bg; -fx-border-color: -window-border; "
                + "-fx-border-width: 1px; -fx-border-radius: 10px; -fx-background-radius: 10px;");

        VBox container = new VBox(10, topoCard, eventsCard);
        container.setPadding(new Insets(10, 0, 0, 0));
        return container;
    }

    /**
     * Builds Tab 2: Filterable LAN Device Inventory &amp; Security Audit table with batch port probing,
     * Trust/Nickname editing, Wake-on-LAN, and CSV / Markdown report export.
     *
     * @return {@link VBox} tab content
     */
    private VBox buildInventoryTab() {
        TextField filterField = new TextField();
        filterField.setPromptText("Filter by nickname, hostname, IP, MAC, vendor, or type...");
        filterField.getStyleClass().add("settings-input");
        HBox.setHgrow(filterField, Priority.ALWAYS);

        Label auditStatusLbl = new Label("");
        auditStatusLbl.setStyle("-fx-text-fill: #7dd3fc; -fx-font-size: 11px;");

        Button auditPortsBtn = new Button("🔍 Audit All Ports");
        auditPortsBtn.setStyle(primaryBtnStyle());
        auditPortsBtn.setOnAction(e -> {
            if (inventoryDevices.isEmpty()) {
                auditStatusLbl.setText("⚠ Run 🔍 Scan LAN first to populate devices.");
                return;
            }
            auditPortsBtn.setDisable(true);
            auditStatusLbl.setText("⏳ Probing common service ports across " + inventoryDevices.size() + " devices...");
            List<Device> snapshot = new ArrayList<>(inventoryDevices);
            Thread.ofVirtual().name("noc-audit-all-ports").start(() -> {
                int riskyDevices = 0;
                for (Device d : snapshot) {
                    List<OpenServiceInfo> svcs = NetworkToolsHelper.probeCommonServices(scannerService, d.ip());
                    openPortsByIp.put(d.ip(), svcs);
                    if (svcs.stream().anyMatch(OpenServiceInfo::risky)) {
                        riskyDevices++;
                    }
                    Platform.runLater(() -> {
                        if (inventoryTable != null) inventoryTable.refresh();
                    });
                }
                int finalRisky = riskyDevices;
                Platform.runLater(() -> {
                    auditPortsBtn.setDisable(false);
                    auditStatusLbl.setText(finalRisky > 0
                            ? "⚠ Audit complete: " + finalRisky + " device(s) have risky open ports"
                            : "✅ Audit complete: no risky ports detected");
                });
            });
        });

        Button editSelectedBtn = new Button("🏷 Edit / Trust");
        editSelectedBtn.setStyle(secondaryBtnStyle());
        editSelectedBtn.setOnAction(e -> {
            Device sel = inventoryTable != null ? inventoryTable.getSelectionModel().getSelectedItem() : null;
            if (sel == null) {
                auditStatusLbl.setText("ℹ Select a device row first.");
                return;
            }
            NetworkOpsExtensions.showEditDeviceDialog(this, sel, metadataStore, saved -> {
                inventoryTable.refresh();
                auditStatusLbl.setText("✅ Updated profile for " + sel.ip());
                if (onHubRefreshRequested != null) onHubRefreshRequested.run();
            });
        });

        Button wolSelectedBtn = new Button("⚡ WoL");
        wolSelectedBtn.setStyle(secondaryBtnStyle());
        wolSelectedBtn.setOnAction(e -> {
            Device sel = inventoryTable != null ? inventoryTable.getSelectionModel().getSelectedItem() : null;
            if (sel == null) {
                auditStatusLbl.setText("ℹ Select a device row first.");
                return;
            }
            Thread.ofVirtual().name("noc-inv-wol").start(() -> {
                String res = NetworkToolsHelper.sendWakeOnLan(sel.mac());
                Platform.runLater(() -> auditStatusLbl.setText("⚡ " + res));
            });
        });

        Button exportCsvBtn = new Button("📄 Export CSV");
        exportCsvBtn.setStyle(secondaryBtnStyle());
        exportCsvBtn.setOnAction(e -> exportReport(true, auditStatusLbl));

        Button exportMdBtn = new Button("📝 Export Markdown");
        exportMdBtn.setStyle(secondaryBtnStyle());
        exportMdBtn.setOnAction(e -> exportReport(false, auditStatusLbl));

        HBox controls = new HBox(8, filterField, auditPortsBtn, editSelectedBtn, wolSelectedBtn, exportCsvBtn, exportMdBtn);
        controls.setAlignment(Pos.CENTER_LEFT);

        FilteredList<Device> filtered = new FilteredList<>(inventoryDevices, d -> true);
        filterField.textProperty().addListener((obs, oldV, newV) -> {
            String q = newV != null ? newV.trim().toLowerCase(Locale.ROOT) : "";
            filtered.setPredicate(d -> {
                if (q.isEmpty()) return true;
                DeviceMetadata meta = metadataStore.get(d.mac(), d.ip()).orElse(null);
                String combined = ((meta != null ? meta.nickname() : "") + " " + d.name() + " "
                        + d.ip() + " " + d.mac() + " " + d.vendor() + " " + d.type()).toLowerCase(Locale.ROOT);
                return combined.contains(q);
            });
        });

        inventoryTable = new TableView<>(filtered);
        inventoryTable.getStyleClass().add("settings-table-view");
        inventoryTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        inventoryTable.setPlaceholder(new Label("No devices loaded yet — click 🔍 Scan LAN in the top bar."));
        VBox.setVgrow(inventoryTable, Priority.ALWAYS);

        TableColumn<Device, String> nameCol = new TableColumn<>("Name / Nickname");
        nameCol.setCellValueFactory(c -> {
            Device d = c.getValue();
            DeviceMetadata meta = metadataStore.get(d.mac(), d.ip()).orElse(null);
            String label = (meta != null && !meta.nickname().isBlank())
                    ? meta.nickname() + " (" + d.name() + ")"
                    : d.name();
            return new SimpleStringProperty(label);
        });

        TableColumn<Device, String> ipCol = new TableColumn<>("IP Address");
        ipCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().ip()));

        TableColumn<Device, String> macCol = new TableColumn<>("MAC Address");
        macCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().mac()));

        TableColumn<Device, String> vendorCol = new TableColumn<>("Vendor");
        vendorCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().vendor()));

        TableColumn<Device, String> typeCol = new TableColumn<>("Type");
        typeCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().type()));

        TableColumn<Device, String> trustCol = new TableColumn<>("Trust");
        trustCol.setCellValueFactory(c -> {
            Device d = c.getValue();
            DeviceMetadata meta = metadataStore.get(d.mac(), d.ip()).orElse(null);
            return new SimpleStringProperty(meta != null && meta.trusted() ? "✅ Trusted" : "⚠ Unknown");
        });

        TableColumn<Device, String> portsCol = new TableColumn<>("Open Ports & Risks");
        portsCol.setCellValueFactory(c -> {
            List<OpenServiceInfo> svcs = openPortsByIp.get(c.getValue().ip());
            if (svcs == null) return new SimpleStringProperty("Not audited");
            if (svcs.isEmpty()) return new SimpleStringProperty("None");
            String summary = svcs.stream()
                    .map(s -> (s.risky() ? "⚠ " : "") + s.service() + ":" + s.port())
                    .reduce((a, b) -> a + ", " + b)
                    .orElse("None");
            return new SimpleStringProperty(summary);
        });

        inventoryTable.getColumns().addAll(List.of(nameCol, ipCol, macCol, vendorCol, typeCol, trustCol, portsCol));

        VBox box = new VBox(8, controls, auditStatusLbl, inventoryTable);
        box.setPadding(new Insets(10, 0, 0, 0));
        return box;
    }

    /**
     * Builds Tab 3: Interactive Diagnostics Toolbox with Port Scan &amp; Banner Grab, Traceroute,
     * DNS &amp; WHOIS, Geo-IP lookup, and Wake-on-LAN.
     *
     * @return {@link VBox} tab content
     */
    private VBox buildDiagnosticsTab() {
        TextField targetField = new TextField();
        targetField.setPromptText("Enter target IP, hostname, domain, or MAC address (e.g. 1.1.1.1, github.com)...");
        targetField.getStyleClass().add("settings-input");
        HBox.setHgrow(targetField, Priority.ALWAYS);

        diagDevicePicker = new ComboBox<>();
        diagDevicePicker.setPromptText("Pick LAN Device...");
        diagDevicePicker.getStyleClass().add("settings-input");
        diagDevicePicker.setPrefWidth(210);
        diagDevicePicker.setOnAction(e -> {
            String sel = diagDevicePicker.getValue();
            if (sel != null && sel.contains(" — ")) {
                targetField.setText(sel.substring(0, sel.indexOf(" — ")).trim());
            }
        });

        HBox targetRow = new HBox(8, new Label("Target:"), targetField, diagDevicePicker);
        targetRow.setAlignment(Pos.CENTER_LEFT);
        ((Label) targetRow.getChildren().get(0)).setStyle("-fx-text-fill: -text-color; -fx-font-weight: bold;");

        TextArea outputArea = new TextArea();
        outputArea.setEditable(false);
        outputArea.setWrapText(true);
        outputArea.setPromptText("Diagnostic output will appear here...");
        outputArea.setStyle("-fx-font-family: 'Consolas', 'Courier New', monospace; -fx-font-size: 12px; "
                + "-fx-control-inner-background: -input-bg; -fx-text-fill: -text-color; "
                + "-fx-border-color: -input-border; -fx-border-radius: 8px; -fx-background-radius: 8px;");
        VBox.setVgrow(outputArea, Priority.ALWAYS);

        Button portScanBtn = new Button("🔍 Port Scan & Banners");
        portScanBtn.setStyle(primaryBtnStyle());
        portScanBtn.setOnAction(e -> runDiagAction(targetField, outputArea, "Port Scan & Banner Grab", target -> {
            List<OpenServiceInfo> svcs = NetworkToolsHelper.probeCommonServices(scannerService, target);
            if (svcs.isEmpty()) {
                return "No common TCP service ports responded on " + target + ".\n";
            }
            StringBuilder sb = new StringBuilder();
            sb.append("Open services on ").append(target).append(" (").append(svcs.size()).append(" found):\n");
            for (OpenServiceInfo s : svcs) {
                sb.append(String.format("  %-5d %-12s %s%s%n",
                        s.port(),
                        s.service(),
                        s.risky() ? "[⚠ SECURITY RISK] " : "",
                        s.banner().isBlank() ? "" : "Banner: " + s.banner()));
            }
            return sb.toString();
        }));

        Button traceBtn = new Button("🛤 Traceroute");
        traceBtn.setStyle(secondaryBtnStyle());
        traceBtn.setOnAction(e -> runDiagAction(targetField, outputArea, "Traceroute", target -> {
            List<String> hops = scannerService.traceRoute(target);
            if (hops == null || hops.isEmpty()) {
                return "No traceroute hops returned for " + target + ".\n";
            }
            StringBuilder sb = new StringBuilder("Traceroute to " + target + ":\n");
            for (int i = 0; i < hops.size(); i++) {
                sb.append(String.format("  %2d. %s%n", i + 1, hops.get(i)));
            }
            return sb.toString();
        }));

        Button dnsWhoisBtn = new Button("🌐 DNS & WHOIS");
        dnsWhoisBtn.setStyle(secondaryBtnStyle());
        dnsWhoisBtn.setOnAction(e -> runDiagAction(targetField, outputArea, "DNS & WHOIS Lookup", NetworkToolsHelper::runDnsAndWhois));

        Button geoBtn = new Button("🌍 Geo-IP");
        geoBtn.setStyle(secondaryBtnStyle());
        geoBtn.setOnAction(e -> runDiagAction(targetField, outputArea, "Geo-IP Lookup", target -> {
            GeoLocation geo = scannerService.getGeoLocation(target);
            if (geo == null) {
                return "Geo-IP lookup unavailable for " + target + " (private/local IPs have no public Geo-IP).\n";
            }
            return String.format("Geo-IP for %s:%n  City    : %s%n  Country : %s%n  Coords  : %.4f, %.4f%n",
                    target, geo.city(), geo.country(), geo.lat(), geo.lon());
        }));

        Button wolBtn = new Button("⚡ Wake-on-LAN");
        wolBtn.setStyle(secondaryBtnStyle());
        wolBtn.setOnAction(e -> runDiagAction(targetField, outputArea, "Wake-on-LAN", target -> {
            String mac = target;
            // Allow user to enter a LAN IP and resolve MAC from discovered devices or ARP
            if (target.matches("\\d+\\.\\d+\\.\\d+\\.\\d+")) {
                mac = inventoryDevices.stream()
                        .filter(d -> target.equals(d.ip()))
                        .map(Device::mac)
                        .findFirst()
                        .orElseGet(() -> scannerService.getMacAddress(target));
            }
            return NetworkToolsHelper.sendWakeOnLan(mac) + "\n";
        }));

        Button iocRepBtn = new Button(PluginI18n.t("plugin.network.ui.diag_ioc_reputation", "🛡 IOC Reputation"));
        iocRepBtn.setStyle("-fx-background-color: rgba(245, 158, 11, 0.20); -fx-text-fill: #fde68a; "
                + "-fx-border-color: rgba(245, 158, 11, 0.50); -fx-border-radius: 6px; -fx-background-radius: 6px; "
                + "-fx-font-size: 11.5px; -fx-font-weight: bold; -fx-padding: 6 12; -fx-cursor: hand;");
        iocRepBtn.setTooltip(new Tooltip(PluginI18n.t(
                "plugin.network.tooltip.check_ioc",
                "Check IP/domain/URL reputation across AbuseIPDB, OTX, and URLhaus")));
        iocRepBtn.setOnAction(e -> runDiagAction(targetField, outputArea, "IOC Reputation Check", target -> {
            nocEventBus.publish(NocEventBus.EVENT_SYSTEM_ACTION, target,
                    "[diag_ioc_reputation] Requested AbuseIPDB / OTX / URLhaus check from Diagnostics Toolbox");
            if (pluginContext == null) {
                return "IOC Reputation Check requires an active Nadia host context.\n";
            }
            String prompt = "Run an IOC reputation check on `" + target + "` using `abuseIpCheck`, `otxGetIndicator`, and `urlhausLookup`. "
                    + "Provide a concise verdict (Clean / Suspicious / Malicious) and key threat indicators.";
            List<PluginChatTurn> turns = pluginContext.submitChatQuery(
                    "noc-diag-ioc-" + java.util.UUID.randomUUID(),
                    prompt,
                    List.of(),
                    "Network Operations Engineer",
                    null);
            StringBuilder sb = new StringBuilder();
            if (turns != null) {
                for (PluginChatTurn t : turns) {
                    if (t != null && t.text() != null && !t.text().isBlank()) {
                        if (sb.length() > 0) sb.append("\n\n");
                        sb.append(t.text().trim());
                    }
                }
            }
            return sb.length() > 0 ? sb.toString() : "No IOC reputation response returned.\n";
        }));

        Button clearBtn = new Button("🗑 Clear");
        clearBtn.setStyle(secondaryBtnStyle());
        clearBtn.setOnAction(e -> outputArea.clear());

        HBox actionRow = new HBox(8, portScanBtn, traceBtn, dnsWhoisBtn, geoBtn, wolBtn, iocRepBtn, clearBtn);
        actionRow.setAlignment(Pos.CENTER_LEFT);

        VBox box = new VBox(10, targetRow, actionRow, outputArea);
        box.setPadding(new Insets(10, 0, 0, 0));
        return box;
    }

    /**
     * Builds Tab 4: Zero-Trust Approved Networks manager with live refresh and revocation.
     *
     * @return {@link VBox} tab content
     */
    private VBox buildApprovedNetworksTab() {
        Label infoLbl = new Label("Manage subnets authorized for active LAN discovery and smart-home control under Nadia's Zero-Trust policy.");
        infoLbl.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 11.5px;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Label statusLbl = new Label("");
        statusLbl.setStyle("-fx-text-fill: #6ee7b7; -fx-font-size: 11px;");

        TableView<ApprovedNetworkEntity> table = new TableView<>(approvedNetworks);
        table.getStyleClass().add("settings-table-view");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label("No approved networks recorded yet."));
        VBox.setVgrow(table, Priority.ALWAYS);

        TableColumn<ApprovedNetworkEntity, String> nameCol = new TableColumn<>("Network Name");
        nameCol.setCellValueFactory(c -> new SimpleStringProperty(nonNull(c.getValue().getNetworkName())));

        TableColumn<ApprovedNetworkEntity, String> subnetCol = new TableColumn<>("Subnet");
        subnetCol.setCellValueFactory(c -> new SimpleStringProperty(nonNull(c.getValue().getSubnet())));

        TableColumn<ApprovedNetworkEntity, String> gwIpCol = new TableColumn<>("Gateway IP");
        gwIpCol.setCellValueFactory(c -> new SimpleStringProperty(nonNull(c.getValue().getGatewayIp())));

        TableColumn<ApprovedNetworkEntity, String> gwMacCol = new TableColumn<>("Gateway MAC");
        gwMacCol.setCellValueFactory(c -> new SimpleStringProperty(nonNull(c.getValue().getGatewayMac())));

        TableColumn<ApprovedNetworkEntity, String> byCol = new TableColumn<>("Approved By");
        byCol.setCellValueFactory(c -> new SimpleStringProperty(nonNull(c.getValue().getApprovedBy())));

        TableColumn<ApprovedNetworkEntity, String> atCol = new TableColumn<>("Approved At");
        atCol.setCellValueFactory(c -> {
            LocalDateTime dt = c.getValue().getApprovedAt();
            return new SimpleStringProperty(dt != null ? dt.format(DATE_TIME_FMT) : "");
        });

        TableColumn<ApprovedNetworkEntity, String> notesCol = new TableColumn<>("Notes");
        notesCol.setCellValueFactory(c -> new SimpleStringProperty(nonNull(c.getValue().getNotes())));

        table.getColumns().addAll(List.of(nameCol, subnetCol, gwIpCol, gwMacCol, byCol, atCol, notesCol));

        Button refreshBtn = new Button("↻ Refresh");
        refreshBtn.setStyle(secondaryBtnStyle());
        refreshBtn.setOnAction(e -> refreshApprovedNetworks());

        Button revokeBtn = new Button("🗑 Revoke Selected");
        revokeBtn.setStyle("-fx-background-color: rgba(239, 68, 68, 0.22); -fx-text-fill: #fca5a5; "
                + "-fx-border-color: rgba(239, 68, 68, 0.55); -fx-border-radius: 6px; -fx-background-radius: 6px; "
                + "-fx-font-size: 11.5px; -fx-font-weight: bold; -fx-padding: 6 12; -fx-cursor: hand;");
        revokeBtn.setOnAction(e -> {
            ApprovedNetworkEntity sel = table.getSelectionModel().getSelectedItem();
            if (sel == null || sel.getId() == null) {
                statusLbl.setText("ℹ Select an approved network row first.");
                return;
            }
            Thread.ofVirtual().name("noc-revoke-net").start(() -> {
                boolean ok = scannerService.revokeNetworkApproval(sel.getId());
                Platform.runLater(() -> statusLbl.setText(ok
                        ? "✅ Revoked approval for " + sel.getSubnet()
                        : "⚠ Could not revoke " + sel.getSubnet()));
                refreshApprovedNetworks();
                refreshCurrentNetwork();
                if (onHubRefreshRequested != null) onHubRefreshRequested.run();
            });
        });

        HBox bar = new HBox(8, infoLbl, spacer, refreshBtn, revokeBtn);
        bar.setAlignment(Pos.CENTER_LEFT);

        VBox box = new VBox(8, bar, statusLbl, table);
        box.setPadding(new Insets(10, 0, 0, 0));
        return box;
    }

    /**
     * Runs a full LAN device scan, updates the topology graph, populates the Inventory table and
     * Diagnostics device picker, logs newly seen / unknown devices, and refreshes the Hub.
     */
    private void runFullLanScan() {
        if (!lanScanInProgress.compareAndSet(false, true)) {
            return;
        }
        scanBtn.setDisable(true);
        scanBtn.setText("⏳ Scanning...");
        Thread.ofVirtual().name("noc-scan-lan").start(() -> {
            try {
                List<Device> devices = scannerService.scanDevices();
                NetworkScannerService.CurrentNetwork net = scannerService.detectCurrentNetwork();
                String localIp = net != null ? net.localIp() : "localhost";
                String gwIp = net != null ? net.gatewayIp() : "";
                currentGatewayIp = gwIp;

                List<String> newEventEntries = new ArrayList<>();
                String ts = LocalTime.now().format(EVENT_TIME_FMT);
                for (Device d : devices) {
                    if (seenDeviceIps.add(d.ip())) {
                        DeviceMetadata meta = metadataStore.get(d.mac(), d.ip()).orElse(null);
                        boolean trusted = meta != null && meta.trusted();
                        String tag = trusted ? "✅ Trusted" : "⚠ Unknown";
                        newEventEntries.add("[" + ts + "] " + tag + " device discovered: "
                                + d.ip() + " (" + d.name() + " • " + d.vendor() + ")");
                    }
                }

                Platform.runLater(() -> {
                    topologyView.updateTopology(gwIp, localIp, List.of(), devices);
                    inventoryDevices.setAll(devices);
                    if (diagDevicePicker != null) {
                        List<String> opts = devices.stream()
                                .map(d -> d.ip() + " — " + d.name())
                                .toList();
                        diagDevicePicker.getItems().setAll(opts);
                    }
                    if (!newEventEntries.isEmpty()) {
                        recentEvents.addAll(0, newEventEntries);
                        while (recentEvents.size() > 60) {
                            recentEvents.remove(recentEvents.size() - 1);
                        }
                    }
                    scanBtn.setText("🔍 Scan LAN (" + devices.size() + ")");
                    scanBtn.setDisable(false);
                });
                if (onHubRefreshRequested != null) {
                    onHubRefreshRequested.run();
                }

                // After LAN scan completes, traceroute all configured Discovery Servers and then all discovered Spring servers
                traceDiscoveryAndSpringServersToTopology();
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    scanBtn.setText("🔍 Scan LAN");
                    scanBtn.setDisable(false);
                    toolbarFeedbackLbl.setText("⚠ Scan error: " + ex.getMessage());
                });
            } finally {
                lanScanInProgress.set(false);
            }
        });
    }

    /** IPv4 pattern used to extract concrete hop addresses from traceroute output lines. */
    private static final Pattern IPV4_PATTERN = Pattern.compile("\\b(?:\\d{1,3}\\.){3}\\d{1,3}\\b");

    /**
     * Runs traceroutes first to every configured Spring Discovery Server and then to every
     * discovered Spring server, merging all hops and endpoint nodes into {@link #topologyView}.
     */
    private void traceDiscoveryAndSpringServersToTopology() {
        List<SpringDiscoveryServerConfig> discoveryServers = springDiscoveryService.listDiscoveryServers();
        if (discoveryServers.isEmpty() && springDiscoveryService.listDirectServers().isEmpty()) {
            topologyView.updateRoutePaths(List.of());
            return;
        }

        // Ensure we have discovered Spring servers if none are cached yet
        List<DiscoveredSpringServer> springServers = springDiscoveryService.getAllCachedServers();
        if (springServers.isEmpty()) {
            springDiscoveryService.discoverAll();
            springServers = springDiscoveryService.getAllCachedServers();
            List<DiscoveredSpringServer> combined = new ArrayList<>(springServers);
            for (var c : dockerMonitorService.getCachedContainers()) {
                combined.add(c.toMonitoredSystem());
            }
            Platform.runLater(() -> {
                if (springDiscoveryPanel != null) {
                    springDiscoveryPanel.rebuildTree();
                }
                if (systemDashboardView != null) {
                    systemDashboardView.updateDiscoveredServers(combined);
                }
            });
        }

        int discCount = discoveryServers.size();
        int srvCount = springServers.size();
        Platform.runLater(() -> toolbarFeedbackLbl.setText(
                "🛤 Tracing routes to " + discCount + " discovery server(s) & " + srvCount + " Spring server(s)..."));

        Map<String, List<String>> hopsByHostCache = new HashMap<>();
        List<NetworkTopologyGraphView.TopologyRoutePath> paths = new ArrayList<>();

        // 1. Traceroute all Spring Discovery Servers first
        for (SpringDiscoveryServerConfig cfg : discoveryServers) {
            String host = extractHostFromUrl(cfg.baseUrl());
            if (host.isBlank()) {
                continue;
            }
            List<String> hops = hopsByHostCache.computeIfAbsent(host, this::runSafeTracerouteHops);
            paths.add(new NetworkTopologyGraphView.TopologyRoutePath(
                    "discovery:" + cfg.id(),
                    "🖧 " + cfg.name(),
                    host,
                    "Discovery Server",
                    "#0ea5e9",
                    cfg.discoveryType().name(),
                    hops
            ));
        }

        // 2. Traceroute all discovered Spring Servers
        for (DiscoveredSpringServer srv : springServers) {
            String targetHost = !srv.ipAddress().isBlank() ? srv.ipAddress() : srv.host();
            if (targetHost == null || targetHost.isBlank()) {
                continue;
            }
            List<String> hops = hopsByHostCache.computeIfAbsent(targetHost, this::runSafeTracerouteHops);
            String statusIcon = switch (srv.connectivityStatus()) {
                case GREEN -> "🟢";
                case YELLOW -> "🟡";
                case RED -> "🔴";
            };
            paths.add(new NetworkTopologyGraphView.TopologyRoutePath(
                    "spring:" + srv.instanceId(),
                    statusIcon + " " + srv.appName(),
                    targetHost + ":" + srv.port(),
                    "Spring Server",
                    srv.connectivityStatus().getHexColor(),
                    srv.connectivityStatus().getLabel(),
                    hops
            ));
        }

        topologyView.updateRoutePaths(paths);
        Platform.runLater(() -> toolbarFeedbackLbl.setText(
                "✅ Topology updated with " + discCount + " discovery & " + srvCount + " Spring server route(s)"));
    }

    /**
     * Executes {@link NetworkScannerService#traceRoute(String)} safely and extracts clean hop IPs.
     *
     * @param host target IP address or hostname
     * @return ordered list of extracted hop IPv4 addresses (empty for loopback or failed traces)
     */
    private List<String> runSafeTracerouteHops(String host) {
        if (host == null || host.isBlank() || "localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host)) {
            return List.of();
        }
        try {
            List<String> raw = scannerService.traceRoute(host);
            return extractHopIps(raw);
        } catch (Exception ignored) {
            return List.of();
        }
    }

    /**
     * Extracts ordered concrete hop IPv4 addresses from raw OS traceroute output lines,
     * ignoring header lines, timeouts ({@code *}), and duplicates.
     *
     * @param rawHops raw traceroute output lines
     * @return ordered list of unique hop IP addresses
     */
    public static List<String> extractHopIps(List<String> rawHops) {
        if (rawHops == null || rawHops.isEmpty()) {
            return List.of();
        }
        List<String> ips = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String line : rawHops) {
            if (line == null || line.isBlank()) {
                continue;
            }
            String lower = line.toLowerCase(Locale.ROOT);
            // Skip Windows/Unix traceroute banner/header lines
            if (lower.startsWith("tracing route") || lower.startsWith("traceroute to")
                    || lower.startsWith("over a maximum") || lower.contains("trace complete")) {
                continue;
            }
            Matcher m = IPV4_PATTERN.matcher(line);
            if (m.find()) {
                String ip = m.group();
                if (seen.add(ip)) {
                    ips.add(ip);
                }
            }
        }
        return ips;
    }

    /**
     * Extracts the host/IP component from a discovery server URL.
     *
     * @param url raw base URL (e.g., {@code http://10.0.0.10:8761})
     * @return extracted host or empty string if unparseable
     */
    public static String extractHostFromUrl(String url) {
        if (url == null || url.isBlank()) {
            return "";
        }
        try {
            URI uri = URI.create(url.trim());
            if (uri.getHost() != null && !uri.getHost().isBlank()) {
                return uri.getHost();
            }
        } catch (Exception ignored) {
            // Fall back to simple stripping
        }
        String stripped = url.trim().replaceFirst("^https?://", "");
        int slash = stripped.indexOf('/');
        if (slash > 0) stripped = stripped.substring(0, slash);
        int colon = stripped.indexOf(':');
        if (colon > 0) stripped = stripped.substring(0, colon);
        return stripped;
    }

    /**
     * Runs a Diagnostics Toolbox action asynchronously and appends formatted results to the output area.
     *
     * @param targetField input field containing target IP/host/MAC
     * @param outputArea  diagnostic console output area
     * @param label       friendly action title
     * @param runner      blocking diagnostic function
     */
    private void runDiagAction(TextField targetField, TextArea outputArea, String label,
                               java.util.function.Function<String, String> runner) {
        String target = targetField.getText() != null ? targetField.getText().trim() : "";
        if (target.isBlank()) {
            outputArea.appendText("⚠ Please enter a target IP, hostname, or MAC address first.\n");
            return;
        }
        String ts = LocalTime.now().format(EVENT_TIME_FMT);
        outputArea.appendText("\n[" + ts + "] ▶ Running " + label + " on " + target + "...\n");
        Thread.ofVirtual().name("noc-diag-" + label).start(() -> {
            try {
                String res = runner.apply(target);
                Platform.runLater(() -> outputArea.appendText(res + "\n"));
            } catch (Exception ex) {
                Platform.runLater(() -> outputArea.appendText("⚠ " + label + " failed: " + ex.getMessage() + "\n"));
            }
        });
    }

    /**
     * Exports the current LAN inventory and port audit results to a CSV or Markdown file via
     * {@link FileChooser} and also copies the report to the clipboard.
     *
     * @param asCsv     {@code true} for CSV, {@code false} for Markdown
     * @param statusLbl status feedback label
     */
    private void exportReport(boolean asCsv, Label statusLbl) {
        if (inventoryDevices.isEmpty()) {
            statusLbl.setText("⚠ No devices to export — run 🔍 Scan LAN first.");
            return;
        }
        String content = asCsv
                ? NetworkToolsHelper.exportInventoryCsv(inventoryDevices, metadataStore, openPortsByIp)
                : NetworkToolsHelper.exportInventoryMarkdown(inventoryDevices, metadataStore, openPortsByIp);

        ClipboardContent cc = new ClipboardContent();
        cc.putString(content);
        Clipboard.getSystemClipboard().setContent(cc);

        FileChooser chooser = new FileChooser();
        chooser.setTitle(asCsv ? "Export LAN Inventory CSV" : "Export LAN Audit Markdown");
        chooser.setInitialFileName(asCsv ? "lan-inventory.csv" : "lan-security-audit.md");
        chooser.getExtensionFilters().add(asCsv
                ? new FileChooser.ExtensionFilter("CSV Files (*.csv)", "*.csv")
                : new FileChooser.ExtensionFilter("Markdown Files (*.md)", "*.md"));
        File out = chooser.showSaveDialog(getScene() != null ? getScene().getWindow() : null);
        if (out != null) {
            try {
                Files.writeString(out.toPath(), content);
                statusLbl.setText("✅ Saved " + out.getName() + " (also copied to clipboard)");
            } catch (Exception ex) {
                statusLbl.setText("⚠ File save failed (copied to clipboard): " + ex.getMessage());
            }
        } else {
            statusLbl.setText("📋 Report copied to clipboard");
        }
    }

    /**
     * Queries the passive network listener for observed IPs and logs any newly seen hosts.
     */
    private void refreshPassiveEvents() {
        if (passiveListener == null) return;
        Thread.ofVirtual().name("noc-passive-events").start(() -> {
            Set<String> known = new HashSet<>(passiveListener.getKnownIps());
            String ts = LocalTime.now().format(EVENT_TIME_FMT);
            List<String> lines = new ArrayList<>();
            for (String ip : known) {
                if (seenDeviceIps.add(ip)) {
                    lines.add("[" + ts + "] 📡 Passive mDNS/SSDP traffic observed from " + ip);
                }
            }
            if (!lines.isEmpty()) {
                Platform.runLater(() -> recentEvents.addAll(0, lines));
            }
        });
    }

    /**
     * Reloads the Zero-Trust approved networks list asynchronously.
     */
    private void refreshApprovedNetworks() {
        Thread.ofVirtual().name("noc-load-approved").start(() -> {
            try {
                List<ApprovedNetworkEntity> list = scannerService.getApprovedNetworks();
                Platform.runLater(() -> approvedNetworks.setAll(list != null ? list : List.of()));
            } catch (Exception ignored) {}
        });
    }

    /**
     * Probes local gateway, Cloudflare {@code 1.1.1.1}, and DNS latency, updates the health strip,
     * and emits {@link NocEventBus#EVENT_WAN_OUTAGE_DETECTED} on healthy-to-unreachable transitions.
     */
    private void refreshWanHealth() {
        WanHealthSnapshot snap = NetworkToolsHelper.probeWanHealth(currentGatewayIp);
        boolean wanOk = snap.cloudflareMs() >= 0;
        boolean dnsOk = snap.dnsMs() >= 0;
        boolean wasWanOk = lastWanHealthy.getAndSet(wanOk);
        boolean wasDnsOk = lastDnsHealthy.getAndSet(dnsOk);

        if ((wasWanOk && !wanOk) || (wasDnsOk && !dnsOk)) {
            String target = !wanOk && !dnsOk ? "WAN & DNS" : (!wanOk ? "WAN (1.1.1.1)" : "DNS");
            String details = "Gateway=" + formatMs(snap.gatewayMs())
                    + ", WAN(1.1.1.1)=" + formatMs(snap.cloudflareMs())
                    + ", DNS=" + formatMs(snap.dnsMs())
                    + (currentGatewayIp != null && !currentGatewayIp.isBlank() ? " (GW " + currentGatewayIp + ")" : "");
            nocEventBus.publish(NocEventBus.EVENT_WAN_OUTAGE_DETECTED, target, details);
        }

        Platform.runLater(() -> {
            gwHealthLbl.setText("Gateway: " + formatMs(snap.gatewayMs()));
            styleHealthPill(gwHealthLbl, snap.gatewayMs());
            wanHealthLbl.setText("WAN (1.1.1.1): " + formatMs(snap.cloudflareMs()));
            styleHealthPill(wanHealthLbl, snap.cloudflareMs());
            dnsHealthLbl.setText("DNS: " + formatMs(snap.dnsMs()));
            styleHealthPill(dnsHealthLbl, snap.dnsMs());
        });
    }

    /**
     * Queries the current LAN interface and Zero-Trust approval status asynchronously and updates the status pill.
     */
    private void refreshCurrentNetwork() {
        Thread.ofVirtual().name("noc-detect-net").start(() -> {
            NetworkScannerService.CurrentNetwork net = scannerService.detectCurrentNetwork();
            if (net != null && net.gatewayIp() != null) {
                currentGatewayIp = net.gatewayIp();
            }
            Platform.runLater(() -> {
                if (net == null || !net.isConnected()) {
                    networkStatusLabel.setText("⚪ Disconnected");
                    networkStatusLabel.setStyle("-fx-font-size: 11.5px; -fx-font-weight: bold; -fx-text-fill: #94a3b8; "
                            + "-fx-background-color: -input-bg; -fx-border-color: -input-border; "
                            + "-fx-border-radius: 12px; -fx-background-radius: 12px; -fx-padding: 3 10;");
                    approveBtn.setDisable(true);
                } else if (net.isApproved()) {
                    networkStatusLabel.setText("🟢 Approved: " + net.subnetPrefix() + " (GW " + net.gatewayIp() + ")");
                    networkStatusLabel.setStyle("-fx-font-size: 11.5px; -fx-font-weight: bold; -fx-text-fill: #6ee7b7; "
                            + "-fx-background-color: rgba(16, 185, 129, 0.14); -fx-border-color: rgba(16, 185, 129, 0.45); "
                            + "-fx-border-radius: 12px; -fx-background-radius: 12px; -fx-padding: 3 10;");
                    approveBtn.setDisable(true);
                } else {
                    networkStatusLabel.setText("🟡 Unapproved: " + net.subnetPrefix());
                    networkStatusLabel.setStyle("-fx-font-size: 11.5px; -fx-font-weight: bold; -fx-text-fill: #fbbf24; "
                            + "-fx-background-color: rgba(245, 158, 11, 0.14); -fx-border-color: rgba(245, 158, 11, 0.45); "
                            + "-fx-border-radius: 12px; -fx-background-radius: 12px; -fx-padding: 3 10;");
                    approveBtn.setDisable(false);
                }
            });
        });
    }

    private static String formatMs(long ms) {
        return ms >= 0 ? ms + " ms" : "Unreachable";
    }

    private static void styleHealthPill(Label pill, long ms) {
        String color;
        if (ms < 0) {
            color = "#94a3b8";
        } else if (ms <= 40) {
            color = "#6ee7b7";
        } else if (ms <= 120) {
            color = "#fbbf24";
        } else {
            color = "#fca5a5";
        }
        pill.setStyle("-fx-font-size: 11px; -fx-font-weight: bold; -fx-text-fill: " + color + ";");
    }

    private static String primaryBtnStyle() {
        return "-fx-background-color: -accent-color; -fx-text-fill: #ffffff; -fx-font-weight: bold; "
                + "-fx-background-radius: 6px; -fx-font-size: 11.5px; -fx-padding: 6 14; -fx-cursor: hand;";
    }

    private static String secondaryBtnStyle() {
        return "-fx-background-color: -input-bg; -fx-text-fill: -text-color; -fx-border-color: -input-border; "
                + "-fx-border-radius: 6px; -fx-background-radius: 6px; -fx-font-size: 11.5px; "
                + "-fx-font-weight: bold; -fx-padding: 6 12; -fx-cursor: hand;";
    }

    private static String nonNull(String s) {
        return s != null ? s : "";
    }
}
