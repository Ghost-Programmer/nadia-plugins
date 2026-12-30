package com.nadia.plugin.network.ui;

import com.nadia.plugin.network.service.NetworkScannerService;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Point2D;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Group;
import javafx.scene.control.*;
import javafx.scene.effect.DropShadow;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.Line;

import java.util.*;

/**
 * Interactive visual Network Topology Graph.
 * Visualizes the local network hierarchy including Internet/DNS, Gateway Router,
 * Host PC, and all discovered subnet computers, printers, phones, and IoT nodes.
 *
 * <p>Supports interactive pan and zoom across the canvas, draggable node cards with
 * live edge re-routing, search-based node highlighting, radial or hierarchical layouts,
 * and a floating node inspection overlay. Topology updates may be invoked from any
 * thread and are marshaled to the JavaFX Application Thread when necessary.
 */
public class NetworkTopologyGraphView extends VBox {

    /**
     * Enumeration of supported automated graph layout algorithms.
     */
    public enum LayoutMode {
        /**
         * Arranges nodes in radial concentric orbits around the central gateway router.
         */
        RADIAL,
        /**
         * Arranges nodes in a hierarchical tree with DNS on top and devices below the gateway.
         */
        HIERARCHICAL
    }

    /**
     * Immutable traceroute path descriptor for a Spring Discovery Server or discovered Spring Server
     * rendered inside the LAN Topology graph along with its intermediate router hops.
     *
     * @param targetKey      unique node key in the graph (e.g., {@code "discovery:<id>"} or instance ID)
     * @param title          display card title (e.g., {@code "🖧 Prod Eureka"} or {@code "🟢 ORDER-SERVICE"})
     * @param targetHost     resolved IP address or hostname of the target server
     * @param category       node category ({@code "Discovery Server"} or {@code "Spring Server"})
     * @param accentHexColor hex border/edge accent color (cyan for discovery, green/yellow/red for Spring servers)
     * @param detailBadge    concise subtitle badge (e.g., {@code "EUREKA • 8761"} or {@code "Actuator UP"})
     * @param hops           ordered list of intermediate router hop IP addresses from traceroute
     */
    public record TopologyRoutePath(
            String targetKey,
            String title,
            String targetHost,
            String category,
            String accentHexColor,
            String detailBadge,
            List<String> hops
    ) {
        /**
         * Compact constructor normalizing {@code hops} to an immutable list.
         */
        public TopologyRoutePath {
            hops = hops != null ? List.copyOf(hops) : List.of();
        }
    }

    /** Active layout algorithm applied when positioning nodes. */
    private LayoutMode currentLayout = LayoutMode.RADIAL;

    /** Clipped viewport pane hosting the zoomable and pannable {@link #contentGroup}. */
    private final Pane graphCanvas = new Pane();

    /** Transformable group containing both edge and node layers for pan and zoom. */
    private final Group contentGroup = new Group();

    /** Background layer holding connecting {@link GraphEdge} lines beneath node cards. */
    private final Pane edgesLayer = new Pane();

    /** Foreground layer holding interactive {@link GraphNodeCard} nodes. */
    private final Pane nodesLayer = new Pane();

    /** Toolbar badge displaying the total number of rendered topology nodes. */
    private final Label nodeCountLabel = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.ui.0_nodes", "0 Nodes"));

    /** Selector allowing the user to switch between {@link LayoutMode} options. */
    private final ComboBox<String> layoutChoice = new ComboBox<>();

    /** Filter input used to dim non-matching nodes and highlight matches by IP, name, vendor, or MAC. */
    private final TextField searchField = new TextField();

    /** Floating overlay card displaying detailed metadata for the currently selected node. */
    private final VBox inspectorCard = new VBox(6);

    /** Inspector label displaying the selected node's card title. */
    private final Label inspectTitle = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.ui.node_inspection", "Node Inspection"));

    /** Inspector label displaying the selected node's IP address. */
    private final Label inspectIp = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.ui.ip", "IP: --"));

    /** Inspector label displaying the selected node's resolved hostname. */
    private final Label inspectName = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.ui.hostname", "Hostname: --"));

    /** Inspector label displaying the selected node's MAC address. */
    private final Label inspectMac = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.ui.mac", "MAC: --"));

    /** Inspector label displaying the selected node's hardware vendor. */
    private final Label inspectVendor = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.ui.vendor", "Vendor: --"));

    /** Inspector label displaying the selected node's device classification. */
    private final Label inspectType = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.ui.type", "Type: --"));

    /** Current zoom scale factor applied uniformly to {@link #contentGroup} (clamped to {@code [0.3, 3.0]}). */
    private double scale = 1.0;

    /** Canvas pan drag origin coordinates relative to {@link #contentGroup} translation. */
    private double dragStartX, dragStartY;

    /** Default gateway router IP address used as the topology root. */
    private String gatewayIp = "Unknown";

    /** Local host machine IP address on the active subnet. */
    private String localIp = "Unknown";

    /** Configured DNS server IP addresses linked upstream from the gateway. */
    private final List<String> dnsServers = new ArrayList<>();

    /** Snapshot of discovered subnet devices to render as topology nodes. */
    private final List<NetworkScannerService.Device> devices = new ArrayList<>();

    /** Snapshot of traceroute paths to Spring Discovery Servers and discovered Spring servers. */
    private final List<TopologyRoutePath> routePaths = new ArrayList<>();

    /** Map of node keys (IP or targetKey) to their rendered {@link GraphNodeCard} instances for deduplication. */
    private final Map<String, GraphNodeCard> nodeCards = new HashMap<>();

    /** Deduplication set of directed edge keys ({@code "srcKey->dstKey"}) in the current graph. */
    private final Set<String> edgeKeys = new HashSet<>();

    /** All active connecting edges in the current topology graph. */
    private final List<GraphEdge> edges = new ArrayList<>();

    /** Reference to the central gateway router card around which layouts are anchored. */
    private GraphNodeCard gatewayCard;

    /**
     * Constructs a new {@code NetworkTopologyGraphView} with interactive canvas, pan/zoom handlers,
     * toolbar controls, and floating node inspector card.
     */
    public NetworkTopologyGraphView() {
        getStyleClass().add("network-graph-container");
        setSpacing(8);
        setPadding(new Insets(8));
        setFillWidth(true);
        VBox.setVgrow(this, Priority.ALWAYS);

        buildUI();
    }

    /**
     * Builds the top-level layout combining the toolbar, clipped zoomable canvas,
     * and floating node inspector overlay.
     */
    private void buildUI() {
        // 1. Graph Toolbar
        HBox toolbar = createToolbar();

        // 2. Graph Canvas Viewport
        graphCanvas.getStyleClass().add("network-graph-canvas");
        graphCanvas.setPrefSize(800, 480);
        graphCanvas.setMinHeight(350);
        VBox.setVgrow(graphCanvas, Priority.ALWAYS);

        // Clip canvas so zoom/pan doesn't spill out
        javafx.scene.shape.Rectangle clip = new javafx.scene.shape.Rectangle();
        clip.widthProperty().bind(graphCanvas.widthProperty());
        clip.heightProperty().bind(graphCanvas.heightProperty());
        graphCanvas.setClip(clip);

        contentGroup.getChildren().addAll(edgesLayer, nodesLayer);
        graphCanvas.getChildren().add(contentGroup);

        // Canvas interactions: Zoom and Pan
        setupPanAndZoom();

        // 3. Floating / Side Inspector Overlay
        setupInspector();

        StackPane canvasWrapper = new StackPane();
        canvasWrapper.setAlignment(Pos.TOP_RIGHT);
        canvasWrapper.getChildren().addAll(graphCanvas, inspectorCard);
        StackPane.setMargin(inspectorCard, new Insets(12));
        VBox.setVgrow(canvasWrapper, Priority.ALWAYS);

        getChildren().addAll(toolbar, canvasWrapper);
    }

    /**
     * Creates the graph toolbar containing the node counter, search filter,
     * layout mode selector, and zoom/reset controls.
     *
     * @return the populated toolbar {@link HBox}
     */
    private HBox createToolbar() {
        HBox toolbar = new HBox(10);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.setPadding(new Insets(4, 8, 4, 8));
        toolbar.getStyleClass().add("network-graph-toolbar");

        Label title = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.ui.network_topology_map", "🕸️ Network Topology Map"));
        title.setStyle("-fx-font-weight: bold; -fx-text-fill: -title-color; -fx-font-size: 13px;");

        nodeCountLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: -text-muted; -fx-font-weight: bold;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        layoutChoice.getItems().addAll("Radial Orbit Layout", "Hierarchical Tree Layout");
        layoutChoice.setValue("Radial Orbit Layout");
        layoutChoice.getStyleClass().add("settings-input");
        layoutChoice.setStyle("-fx-font-size: 11px;");
        layoutChoice.valueProperty().addListener((obs, oldV, newV) -> {
            currentLayout = "Hierarchical Tree Layout".equals(newV) ? LayoutMode.HIERARCHICAL : LayoutMode.RADIAL;
            applyLayout();
        });

        searchField.setPromptText(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.ui.filter_node", "🔍 Filter Node..."));
        searchField.setPrefWidth(160);
        searchField.getStyleClass().add("settings-input");
        searchField.setStyle("-fx-font-size: 11px;");
        searchField.textProperty().addListener((obs, oldV, newV) -> filterNodes(newV));

        Button zoomInBtn = new Button("➕");
        zoomInBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.tooltip.zoom_in", "Zoom In")));
        zoomInBtn.getStyleClass().add("settings-btn");
        zoomInBtn.setOnAction(e -> applyZoom(1.15, graphCanvas.getWidth() / 2, graphCanvas.getHeight() / 2));

        Button zoomOutBtn = new Button("➖");
        zoomOutBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.tooltip.zoom_out", "Zoom Out")));
        zoomOutBtn.getStyleClass().add("settings-btn");
        zoomOutBtn.setOnAction(e -> applyZoom(0.85, graphCanvas.getWidth() / 2, graphCanvas.getHeight() / 2));

        Button resetBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.ui.reset", "🔄 Reset"));
        resetBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.tooltip.reset_pan_and_zoom", "Reset Pan and Zoom")));
        resetBtn.getStyleClass().add("settings-btn");
        resetBtn.setOnAction(e -> resetView());

        toolbar.getChildren().addAll(title, nodeCountLabel, spacer, searchField, layoutChoice, zoomInBtn, zoomOutBtn, resetBtn);
        return toolbar;
    }

    /**
     * Configures the floating node inspector card and its close button.
     * The card starts hidden until a node is clicked.
     */
    private void setupInspector() {
        inspectorCard.setMaxWidth(240);
        inspectorCard.setPadding(new Insets(10));
        inspectorCard.getStyleClass().add("network-inspector-card");
        inspectorCard.setStyle("-fx-background-color: rgba(22, 27, 38, 0.92); -fx-background-radius: 8px; -fx-border-color: rgba(79, 70, 229, 0.4); -fx-border-radius: 8px; -fx-border-width: 1px;");
        inspectorCard.setVisible(false);
        inspectorCard.setMouseTransparent(false);

        inspectTitle.setStyle("-fx-font-weight: bold; -fx-text-fill: -title-color; -fx-font-size: 12px;");
        inspectIp.setStyle("-fx-text-fill: -text-color; -fx-font-size: 11px;");
        inspectName.setStyle("-fx-text-fill: -text-color; -fx-font-size: 11px;");
        inspectMac.setStyle("-fx-text-fill: -text-color; -fx-font-size: 11px;");
        inspectVendor.setStyle("-fx-text-fill: -text-color; -fx-font-size: 11px;");
        inspectType.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 11px;");

        HBox closeBox = new HBox();
        closeBox.setAlignment(Pos.CENTER_RIGHT);
        Button closeBtn = new Button("✕");
        closeBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.tooltip.close_node_inspector", "Close node inspector")));
        closeBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: -text-muted; -fx-cursor: hand; -fx-font-size: 10px;");
        closeBtn.setOnAction(e -> inspectorCard.setVisible(false));
        closeBox.getChildren().add(closeBtn);

        inspectorCard.getChildren().addAll(closeBox, inspectTitle, inspectIp, inspectName, inspectMac, inspectVendor, inspectType);
    }

    /**
     * Registers mouse-wheel zoom and primary/middle-button drag panning handlers on {@link #graphCanvas}.
     */
    private void setupPanAndZoom() {
        graphCanvas.setOnScroll((ScrollEvent event) -> {
            double zoomFactor = (event.getDeltaY() > 0) ? 1.1 : 0.9;
            applyZoom(zoomFactor, event.getX(), event.getY());
            event.consume();
        });

        graphCanvas.setOnMousePressed((MouseEvent event) -> {
            if (event.getButton() == MouseButton.PRIMARY || event.getButton() == MouseButton.MIDDLE) {
                // Capture offset between pointer and current translation so panning stays relative to grab point
                dragStartX = event.getX() - contentGroup.getTranslateX();
                dragStartY = event.getY() - contentGroup.getTranslateY();
                graphCanvas.setCursor(Cursor.CLOSED_HAND);
            }
        });

        graphCanvas.setOnMouseDragged((MouseEvent event) -> {
            if (event.getButton() == MouseButton.PRIMARY || event.getButton() == MouseButton.MIDDLE) {
                contentGroup.setTranslateX(event.getX() - dragStartX);
                contentGroup.setTranslateY(event.getY() - dragStartY);
            }
        });

        graphCanvas.setOnMouseReleased((MouseEvent event) -> {
            graphCanvas.setCursor(Cursor.DEFAULT);
        });
    }

    /**
     * Applies a multiplicative zoom factor anchored around the specified viewport pivot coordinates.
     * Ignores adjustments that would push {@link #scale} outside {@code [0.3, 3.0]}.
     *
     * @param factor the scale multiplier (e.g., {@code 1.15} to zoom in, {@code 0.85} to zoom out)
     * @param pivotX the X coordinate of the zoom pivot within {@link #graphCanvas}
     * @param pivotY the Y coordinate of the zoom pivot within {@link #graphCanvas}
     */
    private void applyZoom(double factor, double pivotX, double pivotY) {
        double newScale = scale * factor;
        // Enforce zoom bounds to keep node cards legible and prevent canvas inversion
        if (newScale < 0.3 || newScale > 3.0) return;

        // Shift translation proportionally so the point under (pivotX, pivotY) remains stationary
        double deltaX = (pivotX - contentGroup.getTranslateX()) * (1 - factor);
        double deltaY = (pivotY - contentGroup.getTranslateY()) * (1 - factor);

        scale = newScale;
        contentGroup.setScaleX(scale);
        contentGroup.setScaleY(scale);
        contentGroup.setTranslateX(contentGroup.getTranslateX() + deltaX);
        contentGroup.setTranslateY(contentGroup.getTranslateY() + deltaY);
    }

    /**
     * Resets the graph canvas zoom scale and translation pan offsets back to origin defaults.
     */
    public void resetView() {
        scale = 1.0;
        contentGroup.setScaleX(1.0);
        contentGroup.setScaleY(1.0);
        contentGroup.setTranslateX(0);
        contentGroup.setTranslateY(0);
        applyLayout();
    }

    /**
     * Updates graph data with latest discovered devices, gateway, and host IP.
     *
     * @param gatewayIp the default gateway IP address
     * @param localIp the host computer local IP address
     * @param dnsServers the list of configured DNS resolver IPs
     * @param deviceList the list of discovered subnet devices
     */
    public void updateTopology(String gatewayIp, String localIp, List<String> dnsServers, List<NetworkScannerService.Device> deviceList) {
        this.gatewayIp = (gatewayIp != null && !gatewayIp.isBlank()) ? gatewayIp : "192.168.1.1";
        this.localIp = (localIp != null && !localIp.isBlank()) ? localIp : "127.0.0.1";
        this.dnsServers.clear();
        if (dnsServers != null) {
            this.dnsServers.addAll(dnsServers);
        }
        this.devices.clear();
        if (deviceList != null) {
            this.devices.addAll(deviceList);
        }

        // Marshal scene-graph mutations onto the JavaFX Application Thread
        if (Platform.isFxApplicationThread()) {
            rebuildGraph();
        } else {
            Platform.runLater(this::rebuildGraph);
        }
    }

    /**
     * Updates the traceroute paths for Spring Discovery Servers and discovered Spring servers
     * rendered inside the LAN Topology graph.
     *
     * @param paths list of {@link TopologyRoutePath} entries to display
     */
    public void updateRoutePaths(List<TopologyRoutePath> paths) {
        this.routePaths.clear();
        if (paths != null) {
            this.routePaths.addAll(paths);
        }
        if (Platform.isFxApplicationThread()) {
            rebuildGraph();
        } else {
            Platform.runLater(this::rebuildGraph);
        }
    }

    /**
     * Reconstructs all visual node cards and connecting edges from the current topology state,
     * updates the node counter, and runs the active layout algorithm.
     */
    private void rebuildGraph() {
        nodesLayer.getChildren().clear();
        edgesLayer.getChildren().clear();
        nodeCards.clear();
        edges.clear();
        edgeKeys.clear();

        // 1. Create Gateway Node (Root Router)
        gatewayCard = new GraphNodeCard("🌐 Gateway Router", gatewayIp, "Default Gateway", "00-00-00-00-00-00", "Router/Modem", "Gateway", true);
        nodeCards.put(gatewayIp, gatewayCard);
        nodesLayer.getChildren().add(gatewayCard);

        // 2. Create DNS Nodes (skip if DNS matches the gateway IP or is already registered)
        for (String dns : dnsServers) {
            if (!dns.equals(gatewayIp) && !nodeCards.containsKey(dns)) {
                GraphNodeCard dnsCard = new GraphNodeCard("🌍 DNS Server", dns, "DNS Resolver", "N/A", "DNS Provider", "DNS", false);
                nodeCards.put(dns, dnsCard);
                nodesLayer.getChildren().add(dnsCard);
                createEdge(gatewayCard, dnsCard, Color.web("#38bdf8"), true);
            }
        }

        // 3. Create synthetic Host PC node if the local machine was not returned by the subnet scan
        boolean localFoundInDevices = devices.stream().anyMatch(d -> d.ip().equalsIgnoreCase(localIp));
        if (!localFoundInDevices && !localIp.equals("Unknown") && !localIp.equals("127.0.0.1") && !nodeCards.containsKey(localIp)) {
            GraphNodeCard hostCard = new GraphNodeCard("💻 This PC (Host)", localIp, "Local Host Machine", "Local Adapter", "Local System", "Computer", false);
            hostCard.setHostBadge(true);
            nodeCards.put(localIp, hostCard);
            nodesLayer.getChildren().add(hostCard);
            createEdge(gatewayCard, hostCard, Color.web("#4ade80"), false);
        }

        // 4. Create Subnet Devices Nodes
        for (NetworkScannerService.Device device : devices) {
            String ip = device.ip();
            if (ip.equals(gatewayIp)) {
                // Enrich the root gateway card with the scanned router vendor rather than duplicating it
                if (device.vendor() != null && !device.vendor().equals("Unknown")) {
                    gatewayCard.setVendor(device.vendor());
                }
                continue;
            }

            if (!nodeCards.containsKey(ip)) {
                boolean isLocalHost = ip.equalsIgnoreCase(localIp);
                String icon = getDeviceIcon(device);
                GraphNodeCard card = new GraphNodeCard(
                        icon + " " + (device.name() != null && !device.name().isBlank() ? device.name() : ip),
                        ip,
                        device.name(),
                        device.mac(),
                        device.vendor(),
                        device.type(),
                        false
                );
                if (isLocalHost) {
                    card.setHostBadge(true);
                }
                nodeCards.put(ip, card);
                nodesLayer.getChildren().add(card);
                createEdge(gatewayCard, card, isLocalHost ? Color.web("#4ade80") : Color.web("#818cf8"), false);
            }
        }

        // 5. Render Traceroute Hops, Spring Discovery Servers, and Discovered Spring Servers
        for (TopologyRoutePath path : routePaths) {
            if (path == null || path.targetKey() == null || path.targetKey().isBlank()) {
                continue;
            }
            GraphNodeCard prev = gatewayCard;
            String prevKey = gatewayIp;

            // Attach intermediate traceroute router hops
            for (String hop : path.hops()) {
                if (hop == null || hop.isBlank()
                        || hop.equalsIgnoreCase(gatewayIp)
                        || hop.equalsIgnoreCase(localIp)
                        || hop.equalsIgnoreCase(path.targetHost())) {
                    continue;
                }
                GraphNodeCard hopCard = nodeCards.get(hop);
                if (hopCard == null) {
                    hopCard = new GraphNodeCard("🔀 " + hop, hop, hop, "N/A", "Traceroute Hop", "Router Hop", false);
                    hopCard.applyCustomAccent("#94a3b8", true);
                    nodeCards.put(hop, hopCard);
                    nodesLayer.getChildren().add(hopCard);
                }
                createEdgeUnique(prevKey, hop, prev, hopCard, Color.web("#64748b"), true);
                prev = hopCard;
                prevKey = hop;
            }

            // If the target host IP is already a LAN node and no intermediate hops were traversed, link from that host node
            if (prev == gatewayCard && path.targetHost() != null && nodeCards.containsKey(path.targetHost())) {
                prev = nodeCards.get(path.targetHost());
                prevKey = path.targetHost();
            }

            GraphNodeCard endpointCard = nodeCards.get(path.targetKey());
            if (endpointCard == null) {
                endpointCard = new GraphNodeCard(
                        path.title(),
                        path.targetHost(),
                        path.title(),
                        "N/A",
                        path.detailBadge(),
                        path.category(),
                        false
                );
                endpointCard.applyCustomAccent(path.accentHexColor(), false);
                nodeCards.put(path.targetKey(), endpointCard);
                nodesLayer.getChildren().add(endpointCard);
            }
            Color edgeColor = Color.web(path.accentHexColor() != null && !path.accentHexColor().isBlank()
                    ? path.accentHexColor() : "#38bdf8");
            createEdgeUnique(prevKey, path.targetKey(), prev, endpointCard, edgeColor, false);
        }

        nodeCountLabel.setText(nodeCards.size() + " Nodes");
        applyLayout();
    }

    /**
     * Creates a deduplicated {@link GraphEdge} between two node cards so shared traceroute hops
     * do not draw duplicate overlapping lines.
     *
     * @param sourceKey unique key of the source node
     * @param targetKey unique key of the target node
     * @param source    originating node card
     * @param target    destination node card
     * @param color     stroke color
     * @param dashed    whether to render a dashed line
     */
    private void createEdgeUnique(String sourceKey, String targetKey,
                                  GraphNodeCard source, GraphNodeCard target,
                                  Color color, boolean dashed) {
        if (source == null || target == null || source == target) {
            return;
        }
        String key = sourceKey + "->" + targetKey;
        if (edgeKeys.add(key)) {
            createEdge(source, target, color, dashed);
        }
    }

    /**
     * Creates a {@link GraphEdge} between two node cards and registers its line in {@link #edgesLayer}.
     *
     * @param source the originating node card
     * @param target the destination node card
     * @param color  the base stroke color
     * @param dashed {@code true} to render the edge with a dashed stroke
     */
    private void createEdge(GraphNodeCard source, GraphNodeCard target, Color color, boolean dashed) {
        GraphEdge edge = new GraphEdge(source, target, color, dashed);
        edges.add(edge);
        edgesLayer.getChildren().add(edge.getLine());
    }

    /**
     * Selects a representative emoji icon for a discovered device based on its type, vendor, and hostname.
     *
     * @param device the scanned network device metadata
     * @return an emoji string representing the inferred device category
     */
    private String getDeviceIcon(NetworkScannerService.Device device) {
        String type = (device.type() != null) ? device.type().toLowerCase() : "";
        String vendor = (device.vendor() != null) ? device.vendor().toLowerCase() : "";
        String name = (device.name() != null) ? device.name().toLowerCase() : "";

        // Match known 2D/3D printer brands and types before generic workstation/phone heuristics
        if (type.contains("printer") || vendor.contains("bambu") || name.contains("bambu") || name.contains("printer")
                || vendor.contains("canon") || vendor.contains("epson") || vendor.contains("brother") || vendor.contains("xerox")
                || vendor.contains("ricoh") || vendor.contains("lexmark") || vendor.contains("kyocera")) {
            return "🖨️";
        } else if (type.contains("mobile") || type.contains("phone") || vendor.contains("apple") || name.contains("iphone") || name.contains("android")) {
            return "📱";
        } else if (vendor.contains("espressif") || vendor.contains("raspberry") || name.contains("esp") || name.contains("pi")) {
            return "📡";
        } else if (type.contains("server") || name.contains("server") || name.contains("nas")) {
            return "🖥️";
        }
        return "💻";
    }

    /**
     * Recomputes and applies node coordinates across the canvas based on the currently selected {@link LayoutMode}.
     */
    public void applyLayout() {
        // Use minimum fallback dimensions before the canvas completes its initial layout pass
        double canvasW = Math.max(graphCanvas.getWidth(), 800);
        double canvasH = Math.max(graphCanvas.getHeight(), 500);
        double centerX = canvasW / 2.0;
        double centerY = canvasH / 2.0;

        if (gatewayCard == null) return;

        if (currentLayout == LayoutMode.RADIAL) {
            // Radial layout: Gateway at center, LAN devices on inner ring, traceroute hops & Spring servers on outer rings
            gatewayCard.setPosition(centerX - 80, centerY - 35);

            List<GraphNodeCard> lanNodes = new ArrayList<>();
            List<GraphNodeCard> hopNodes = new ArrayList<>();
            List<GraphNodeCard> serviceNodes = new ArrayList<>();
            for (GraphNodeCard card : nodeCards.values()) {
                if (card == gatewayCard) continue;
                String dt = card.getDeviceType();
                if ("Router Hop".equalsIgnoreCase(dt)) {
                    hopNodes.add(card);
                } else if ("Discovery Server".equalsIgnoreCase(dt) || "Spring Server".equalsIgnoreCase(dt)) {
                    serviceNodes.add(card);
                } else {
                    lanNodes.add(card);
                }
            }

            double baseRadius = Math.max(Math.min(canvasW, canvasH) * 0.34, 160);
            placeRadialRing(lanNodes, centerX, centerY, baseRadius);
            if (!hopNodes.isEmpty()) {
                placeRadialRing(hopNodes, centerX, centerY, baseRadius * 1.45);
            }
            if (!serviceNodes.isEmpty()) {
                double serviceRadius = hopNodes.isEmpty() ? baseRadius * 1.55 : baseRadius * 1.95;
                placeRadialRing(serviceNodes, centerX, centerY, serviceRadius);
            }
        } else {
            // Hierarchical Layout: Top = DNS, Center = Gateway, Below = LAN Devices -> Router Hops -> Discovery/Spring Servers
            gatewayCard.setPosition(centerX - 80, centerY - 35);

            List<GraphNodeCard> dnsList = new ArrayList<>();
            List<GraphNodeCard> deviceList = new ArrayList<>();
            List<GraphNodeCard> hopList = new ArrayList<>();
            List<GraphNodeCard> serviceList = new ArrayList<>();

            for (GraphNodeCard card : nodeCards.values()) {
                if (card == gatewayCard) continue;
                String dt = card.getDeviceType();
                if ("DNS".equalsIgnoreCase(dt)) {
                    dnsList.add(card);
                } else if ("Router Hop".equalsIgnoreCase(dt)) {
                    hopList.add(card);
                } else if ("Discovery Server".equalsIgnoreCase(dt) || "Spring Server".equalsIgnoreCase(dt)) {
                    serviceList.add(card);
                } else {
                    deviceList.add(card);
                }
            }

            // Position DNS on Top Row
            int dnsCount = dnsList.size();
            if (dnsCount > 0) {
                double spacingX = Math.min(canvasW / (dnsCount + 1), 200);
                double startX = centerX - ((dnsCount - 1) * spacingX) / 2.0;
                for (int i = 0; i < dnsCount; i++) {
                    dnsList.get(i).setPosition(startX + i * spacingX - 75, centerY - 160);
                }
            }

            // Position LAN Devices, Router Hops, and Discovery/Spring Servers in sequential rows below Gateway
            double nextRowY = placeGridRow(deviceList, centerX, canvasW, centerY + 130);
            if (!hopList.isEmpty()) {
                nextRowY = placeGridRow(hopList, centerX, canvasW, nextRowY + 25);
            }
            if (!serviceList.isEmpty()) {
                placeGridRow(serviceList, centerX, canvasW, nextRowY + 25);
            }
        }

        // Recompute edge endpoints to match updated node card positions
        for (GraphEdge edge : edges) {
            edge.update();
        }
    }

    /**
     * Distributes a list of node cards evenly around a concentric ring centered at {@code (centerX, centerY)}.
     *
     * @param nodes   nodes to place
     * @param centerX ring center X
     * @param centerY ring center Y
     * @param radius  base ring radius
     */
    private static void placeRadialRing(List<GraphNodeCard> nodes, double centerX, double centerY, double radius) {
        int count = nodes.size();
        for (int i = 0; i < count; i++) {
            double angle = (2 * Math.PI * i) / count;
            double r = (count > 8 && (i % 2 == 1)) ? radius * 1.15 : radius;
            double x = centerX + r * Math.cos(angle) - 75;
            double y = centerY + r * Math.sin(angle) - 30;
            nodes.get(i).setPosition(x, y);
        }
    }

    /**
     * Positions a group of node cards in a wrapped horizontal grid (up to 6 columns per row)
     * and returns the Y coordinate below the final row.
     *
     * @param nodes   nodes to position
     * @param centerX canvas horizontal center
     * @param canvasW canvas width
     * @param startY  starting Y coordinate
     * @return Y coordinate immediately below the last placed row
     */
    private static double placeGridRow(List<GraphNodeCard> nodes, double centerX, double canvasW, double startY) {
        int count = nodes.size();
        if (count == 0) {
            return startY;
        }
        int cols = Math.min(count, 6);
        double spacingX = Math.min(canvasW / (cols + 1), 185);
        double startX = centerX - ((cols - 1) * spacingX) / 2.0;
        int maxRow = 0;
        for (int i = 0; i < count; i++) {
            int row = i / cols;
            int col = i % cols;
            maxRow = Math.max(maxRow, row);
            double x = startX + col * spacingX - 75;
            double y = startY + row * 85;
            nodes.get(i).setPosition(x, y);
        }
        return startY + (maxRow + 1) * 85;
    }

    /**
     * Filters visible nodes by matching {@code query} against IP, hostname, vendor, or MAC address,
     * highlighting matches and dimming non-matching nodes. Clears filtering when {@code query} is blank.
     *
     * @param query the case-insensitive search substring
     */
    private void filterNodes(String query) {
        if (query == null || query.isBlank()) {
            for (GraphNodeCard card : nodeCards.values()) {
                card.setOpacity(1.0);
                card.setHighlighted(false);
            }
            return;
        }

        String lower = query.toLowerCase().trim();
        for (GraphNodeCard card : nodeCards.values()) {
            boolean matches = card.getIp().toLowerCase().contains(lower)
                    || card.getName().toLowerCase().contains(lower)
                    || card.getVendor().toLowerCase().contains(lower)
                    || card.getMac().toLowerCase().contains(lower);

            card.setOpacity(matches ? 1.0 : 0.25);
            card.setHighlighted(matches);
        }
    }

    /**
     * Populates and reveals the floating inspector overlay for {@code node} and highlights
     * all edges directly connected to it.
     *
     * @param node the selected {@link GraphNodeCard} to inspect
     */
    private void showInspection(GraphNodeCard node) {
        inspectTitle.setText(node.getTitle());
        inspectIp.setText("IP: " + node.getIp());
        inspectName.setText("Hostname: " + node.getName());
        inspectMac.setText("MAC: " + node.getMac());
        inspectVendor.setText("Vendor: " + node.getVendor());
        inspectType.setText("Type: " + node.getDeviceType());
        inspectorCard.setVisible(true);

        // Highlight incident edges and restore default styling on all others
        for (GraphEdge edge : edges) {
            if (edge.getSource() == node || edge.getTarget() == node) {
                edge.setHighlighted(true);
            } else {
                edge.setHighlighted(false);
            }
        }
    }

    /**
     * Draggable visual node representation of a network entity (router, host, device, DNS).
     * Supports hover scaling, click-to-inspect selection, and interactive dragging with live
     * edge endpoint updates.
     */
    public class GraphNodeCard extends VBox {
        /** Display title shown at the top of the card. */
        private final String title;

        /** Network IP address represented by this node. */
        private final String ip;

        /** Resolved device hostname, or {@code "Unknown"}. */
        private final String name;

        /** Physical MAC address, or {@code "Unknown"}. */
        private final String mac;

        /** Hardware manufacturer or role label shown in the bottom badge. */
        private String vendor;

        /** Device classification string (e.g., {@code "Gateway"}, {@code "DNS"}, {@code "Computer"}). */
        private final String deviceType;

        /** Whether this card represents the root default gateway router. */
        private final boolean isGateway;

        /** Whether this card represents the local host computer. */
        private boolean isHost = false;

        /** Label displaying {@link #title}. */
        private final Label titleLabel = new Label();

        /** Label displaying {@link #ip}. */
        private final Label ipLabel = new Label();

        /** Badge label displaying {@link #vendor} or {@code "THIS COMPUTER"} for the local host. */
        private final Label vendorBadge = new Label();

        /** Scene-to-layout drag offset captured when dragging this node card. */
        private double nodeDragStartX, nodeDragStartY;

        /**
         * Constructs a new {@code GraphNodeCard}.
         *
         * @param title the card display title
         * @param ip the network IP address
         * @param name the device hostname
         * @param mac the physical MAC address
         * @param vendor the hardware manufacturer
         * @param deviceType the device category type
         * @param isGateway {@code true} if this card represents the default gateway
         */
        public GraphNodeCard(String title, String ip, String name, String mac, String vendor, String deviceType, boolean isGateway) {
            this.title = title;
            this.ip = ip;
            this.name = name != null ? name : "Unknown";
            this.mac = mac != null ? mac : "Unknown";
            this.vendor = vendor != null ? vendor : "Unknown";
            this.deviceType = deviceType != null ? deviceType : "Generic";
            this.isGateway = isGateway;

            buildNodeUI();
            setupNodeDrag();
        }

        /**
         * Initializes the card's styling, labels, hover animations, and click-to-inspect handler.
         */
        private void buildNodeUI() {
            setPadding(new Insets(6, 10, 6, 10));
            setSpacing(2);
            setAlignment(Pos.CENTER);
            setPrefWidth(150);
            getStyleClass().add("network-node-card");

            // Highlight gateway node with a heavier cyan border to distinguish the topology root
            if (isGateway) {
                setStyle("-fx-background-color: rgba(14, 165, 233, 0.25); -fx-background-radius: 8px; -fx-border-color: #0ea5e9; -fx-border-radius: 8px; -fx-border-width: 2px;");
            } else {
                setStyle("-fx-background-color: rgba(30, 41, 59, 0.85); -fx-background-radius: 8px; -fx-border-color: rgba(99, 102, 241, 0.4); -fx-border-radius: 8px; -fx-border-width: 1px;");
            }

            titleLabel.setText(title);
            titleLabel.setStyle("-fx-font-weight: bold; -fx-font-size: 11px; -fx-text-fill: -text-color;");

            ipLabel.setText(ip);
            ipLabel.setStyle("-fx-font-size: 10px; -fx-text-fill: #94a3b8;");

            vendorBadge.setText(vendor);
            vendorBadge.setStyle("-fx-font-size: 9px; -fx-text-fill: #38bdf8; -fx-font-style: italic;");

            getChildren().addAll(titleLabel, ipLabel, vendorBadge);

            // Hover animations
            setOnMouseEntered(e -> {
                setEffect(new DropShadow(15, Color.web(isGateway ? "#0ea5e9" : "#6366f1")));
                setScaleX(1.05);
                setScaleY(1.05);
            });

            setOnMouseExited(e -> {
                setEffect(null);
                setScaleX(1.0);
                setScaleY(1.0);
            });

            setOnMouseClicked(e -> {
                if (e.getButton() == MouseButton.PRIMARY) {
                    showInspection(this);
                    // Consume click so parent canvas pan handlers do not treat it as a canvas interaction
                    e.consume();
                }
            });
        }

        /**
         * Sets whether this node represents the local host computer.
         *
         * @param isHost {@code true} if local host
         */
        public void setHostBadge(boolean isHost) {
            this.isHost = isHost;
            if (isHost) {
                setStyle("-fx-background-color: rgba(34, 197, 94, 0.2); -fx-background-radius: 8px; -fx-border-color: #22c55e; -fx-border-radius: 8px; -fx-border-width: 1.5px;");
                vendorBadge.setText("THIS COMPUTER");
                vendorBadge.setStyle("-fx-font-size: 9px; -fx-text-fill: #4ade80; -fx-font-weight: bold;");
            }
        }

        /**
         * Updates the hardware vendor string.
         *
         * @param vendor the vendor name
         */
        public void setVendor(String vendor) {
            this.vendor = vendor;
            vendorBadge.setText(vendor);
        }

        /**
         * Applies a custom accent border/badge color for traceroute hops, Spring Discovery Servers,
         * and discovered Spring Servers (Green/Yellow/Red).
         *
         * @param hexColor accent hex color string (e.g., {@code "#10b981"})
         * @param dashed   {@code true} to use a dashed border (for intermediate router hops)
         */
        public void applyCustomAccent(String hexColor, boolean dashed) {
            String col = (hexColor != null && !hexColor.isBlank()) ? hexColor : "#38bdf8";
            String borderStyle = dashed ? "dashed" : "solid";
            setStyle("-fx-background-color: rgba(30, 41, 59, 0.90); -fx-background-radius: 8px; "
                    + "-fx-border-color: " + col + "; -fx-border-radius: 8px; "
                    + "-fx-border-width: 1.5px; -fx-border-style: " + borderStyle + ";");
            vendorBadge.setStyle("-fx-font-size: 9px; -fx-text-fill: " + col + "; -fx-font-weight: bold;");
        }

        /**
         * Sets highlight state for search filtering and inspection.
         *
         * @param highlighted {@code true} to highlight
         */
        public void setHighlighted(boolean highlighted) {
            if (highlighted) {
                setEffect(new DropShadow(20, Color.web("#f59e0b")));
            } else {
                setEffect(null);
            }
        }

        /**
         * Registers mouse press, drag, and release handlers to reposition this card
         * independently of the canvas pan while keeping connected {@link GraphEdge}s aligned.
         */
        private void setupNodeDrag() {
            setOnMousePressed(e -> {
                if (e.getButton() == MouseButton.PRIMARY) {
                    nodeDragStartX = e.getSceneX() - getLayoutX();
                    nodeDragStartY = e.getSceneY() - getLayoutY();
                    setCursor(Cursor.MOVE);
                    // Stop event propagation so dragging a card does not pan the entire graph canvas
                    e.consume();
                }
            });

            setOnMouseDragged(e -> {
                if (e.getButton() == MouseButton.PRIMARY) {
                    setLayoutX(e.getSceneX() - nodeDragStartX);
                    setLayoutY(e.getSceneY() - nodeDragStartY);
                    // Update only edges attached to the moved node
                    for (GraphEdge edge : edges) {
                        if (edge.getSource() == this || edge.getTarget() == this) {
                            edge.update();
                        }
                    }
                    e.consume();
                }
            });

            setOnMouseReleased(e -> {
                setCursor(Cursor.HAND);
                e.consume();
            });
        }

        /**
         * Sets the layout position coordinates of this card.
         *
         * @param x the X coordinate
         * @param y the Y coordinate
         */
        public void setPosition(double x, double y) {
            setLayoutX(x);
            setLayoutY(y);
        }

        /**
         * Returns the center point coordinates of this node card for edge routing.
         *
         * @return center Point2D
         */
        public Point2D getCenter() {
            return new Point2D(getLayoutX() + getBoundsInLocal().getWidth() / 2, getLayoutY() + getBoundsInLocal().getHeight() / 2);
        }

        /**
         * Returns the node card title.
         *
         * @return title string
         */
        public String getTitle() { return title; }

        /**
         * Returns the node IP address.
         *
         * @return IP string
         */
        public String getIp() { return ip; }

        /**
         * Returns the node hostname.
         *
         * @return hostname string
         */
        public String getName() { return name; }

        /**
         * Returns the MAC address.
         *
         * @return MAC string
         */
        public String getMac() { return mac; }

        /**
         * Returns the vendor name.
         *
         * @return vendor string
         */
        public String getVendor() { return vendor; }

        /**
         * Returns the device classification type.
         *
         * @return device type string
         */
        public String getDeviceType() { return deviceType; }

        /**
         * Returns whether this node is the local host.
         *
         * @return {@code true} if host
         */
        public boolean isHost() { return isHost; }

        /**
         * Returns whether this node is the default gateway router.
         *
         * @return {@code true} if gateway
         */
        public boolean isGateway() { return isGateway; }
    }

    /**
     * Visual connecting line representation linking two {@link GraphNodeCard} nodes in the topology graph.
     * Renders as a mouse-transparent solid or dashed line anchored to each endpoint's center.
     */
    public static class GraphEdge {
        /** Originating node card (typically the gateway router). */
        private final GraphNodeCard source;

        /** Destination node card (device or DNS resolver). */
        private final GraphNodeCard target;

        /** Underlying JavaFX {@link Line} node added to {@code edgesLayer}. */
        private final Line line = new Line();

        /** Default unhighlighted stroke color for the edge. */
        private final Color baseColor;

        /**
         * Constructs a new {@code GraphEdge}.
         *
         * @param source the source node card
         * @param target the target node card
         * @param baseColor the stroke color
         * @param dashed whether the line should be dashed
         */
        public GraphEdge(GraphNodeCard source, GraphNodeCard target, Color baseColor, boolean dashed) {
            this.source = source;
            this.target = target;
            this.baseColor = baseColor;

            line.setStroke(baseColor.deriveColor(0, 1, 1, 0.45));
            line.setStrokeWidth(1.5);
            if (dashed) {
                line.getStrokeDashArray().addAll(6.0, 4.0);
            }
            line.setMouseTransparent(true);
        }

        /**
         * Updates line start and end coordinates based on current source and target card positions.
         */
        public void update() {
            Point2D p1 = source.getCenter();
            Point2D p2 = target.getCenter();
            line.setStartX(p1.getX());
            line.setStartY(p1.getY());
            line.setEndX(p2.getX());
            line.setEndY(p2.getY());
        }

        /**
         * Sets highlighted styling on this connecting edge.
         *
         * @param highlighted {@code true} to highlight
         */
        public void setHighlighted(boolean highlighted) {
            if (highlighted) {
                line.setStroke(Color.web("#38bdf8"));
                line.setStrokeWidth(3.0);
                line.setEffect(new DropShadow(10, Color.web("#38bdf8")));
            } else {
                line.setStroke(baseColor.deriveColor(0, 1, 1, 0.45));
                line.setStrokeWidth(1.5);
                line.setEffect(null);
            }
        }

        /**
         * Returns the underlying JavaFX Line node.
         *
         * @return JavaFX Line
         */
        public Line getLine() { return line; }

        /**
         * Returns the source node card.
         *
         * @return source card
         */
        public GraphNodeCard getSource() { return source; }

        /**
         * Returns the target node card.
         *
         * @return target card
         */
        public GraphNodeCard getTarget() { return target; }
    }
}
