package com.nadia.plugin.network.ui;

import com.nadia.app.plugin.api.PluginI18n;
import com.nadia.app.plugin.api.ui.FxUi;
import com.nadia.plugin.network.model.DirectSpringServerConfig;
import com.nadia.plugin.network.model.DiscoveredSpringServer;
import com.nadia.plugin.network.model.DiscoveredSpringServer.ConnectivityStatus;
import com.nadia.plugin.network.model.DockerContainerInfo;
import com.nadia.plugin.network.model.SpringDiscoveryServerConfig;
import com.nadia.plugin.network.model.SpringDiscoveryServerConfig.AuthType;
import com.nadia.plugin.network.model.SpringDiscoveryServerConfig.DiscoveryType;
import com.nadia.plugin.network.service.DockerMonitorService;
import com.nadia.plugin.network.service.NocEventBus;
import com.nadia.plugin.network.service.SpringDiscoveryService;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.util.Duration;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Sidebar panel for managing configured Spring Discovery Servers (Eureka, Consul, Spring Boot Admin,
 * Nacos, Kubernetes, and Custom JSON registries) and listing every discovered Spring server indented
 * beneath its parent discovery server with a live Green / Yellow / Red Actuator connectivity indicator.
 *
 * <p><b>Connectivity Indicators:</b>
 * <ul>
 *   <li><b>Green</b>: Successfully connected over Spring Boot Actuator.</li>
 *   <li><b>Yellow</b>: Server IP/host is reachable, but Actuator connection failed.</li>
 *   <li><b>Red</b>: Server IP/host is unavailable.</li>
 * </ul>
 * </p>
 *
 * <p><b>Threading Model:</b> UI mutations run on the JavaFX Application Thread; all discovery and
 * Actuator network probes execute on virtual threads.</p>
 */
public class SpringDiscoveryPanel extends VBox {

    /** Backing service handling discovery queries and Actuator connectivity checks. */
    private final SpringDiscoveryService discoveryService;
    /** Backing service discovering local Docker containers via Docker CLI. */
    private final DockerMonitorService dockerMonitorService;
    /** Callback invoked whenever a discovered server row is clicked/selected by the operator. */
    private final Consumer<DiscoveredSpringServer> onServerSelected;
    /** Callback invoked whenever the overall list of discovered servers changes. */
    private final Consumer<List<DiscoveredSpringServer>> onServersUpdated;

    /** Container holding discovery server groups and their indented discovered server rows. */
    private final VBox treeContainer = new VBox(8);
    /** Status feedback label shown at the bottom of the panel. */
    private final Label statusLabel = new Label("");
    /** Currently selected discovered server instance ID for row highlight synchronization. */
    private String selectedInstanceId = "";
    /** Optional NOC event bus for publishing operator system-action events. */
    private volatile NocEventBus eventBus;
    /** Guards against overlapping discovery/Docker refresh sweeps. */
    private final AtomicBoolean refreshInFlight = new AtomicBoolean(false);
    /** Tracks previously observed monitored system IDs to report additions and removals. */
    private Set<String> knownSystemIds = new HashSet<>();
    /** Pausable 1-minute JavaFX Timeline polling status updates and Discovery/Docker additions &amp; removals. */
    private final Timeline autoRefreshTimeline;
    /** Time formatter for compact status bar update timestamps. */
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    /**
     * Attaches the {@link NocEventBus} used to emit user system-action events.
     *
     * @param eventBus NOC event bus (nullable)
     */
    public void setEventBus(NocEventBus eventBus) {
        this.eventBus = eventBus;
    }

    /**
     * Publishes a {@link NocEventBus#EVENT_SYSTEM_ACTION} event when an operator triggers an action on a system.
     *
     * @param target  target server, discovery server, or container name
     * @param action  concise action identifier
     * @param details human-readable action description
     */
    private void emitSystemAction(String target, String action, String details) {
        if (eventBus != null) {
            eventBus.publish(NocEventBus.EVENT_SYSTEM_ACTION, target, "[" + action + "] " + details);
        }
    }

    /**
     * Constructs a {@code SpringDiscoveryPanel} with a default {@link DockerMonitorService}.
     *
     * @param discoveryService Spring discovery &amp; Actuator service
     * @param onServerSelected callback when the operator selects a monitored system
     * @param onServersUpdated callback when the monitored system inventory updates
     */
    public SpringDiscoveryPanel(SpringDiscoveryService discoveryService,
                                Consumer<DiscoveredSpringServer> onServerSelected,
                                Consumer<List<DiscoveredSpringServer>> onServersUpdated) {
        this(discoveryService, new DockerMonitorService(), onServerSelected, onServersUpdated);
    }

    /**
     * Constructs a {@code SpringDiscoveryPanel} (Monitored Systems) integrating Spring Discovery
     * Servers, Direct Actuator Servers, and local Docker CLI containers.
     *
     * @param discoveryService     Spring discovery &amp; Actuator service
     * @param dockerMonitorService local Docker CLI container monitor service
     * @param onServerSelected     callback when the operator selects a monitored system
     * @param onServersUpdated     callback when the monitored system inventory updates
     */
    public SpringDiscoveryPanel(SpringDiscoveryService discoveryService,
                                DockerMonitorService dockerMonitorService,
                                Consumer<DiscoveredSpringServer> onServerSelected,
                                Consumer<List<DiscoveredSpringServer>> onServersUpdated) {
        this.discoveryService = discoveryService;
        this.dockerMonitorService = dockerMonitorService != null ? dockerMonitorService : new DockerMonitorService();
        this.onServerSelected = onServerSelected;
        this.onServersUpdated = onServersUpdated;

        setSpacing(8);
        setFillWidth(true);
        VBox.setVgrow(this, Priority.ALWAYS);

        // Top action bar: Add Discovery Server + Add Direct Server + Refresh All
        Button addDiscoveryBtn = new Button(PluginI18n.t(
                "plugin.network.ui.add_discovery_short", "+ Discovery"));
        addDiscoveryBtn.setTooltip(new Tooltip(PluginI18n.t(
                "plugin.network.ui.add_discovery_server", "+ Add Discovery Server")));
        addDiscoveryBtn.setStyle("-fx-background-color: -accent-color; -fx-text-fill: #ffffff; "
                + "-fx-border-radius: 6px; -fx-background-radius: 6px; "
                + "-fx-font-size: 11px; -fx-font-weight: bold; -fx-padding: 5 9; -fx-cursor: hand;");
        addDiscoveryBtn.setOnAction(e -> openDiscoveryServerDialog(null));

        Button addDirectBtn = new Button(PluginI18n.t(
                "plugin.network.ui.add_direct_server", "+ Server"));
        addDirectBtn.setTooltip(new Tooltip(PluginI18n.t(
                "plugin.network.tooltip.add_direct_server",
                "Add a Spring server directly to connect to its Actuator endpoint")));
        addDirectBtn.setStyle("-fx-background-color: rgba(16, 185, 129, 0.22); -fx-text-fill: #6ee7b7; "
                + "-fx-border-color: rgba(16, 185, 129, 0.55); -fx-border-radius: 6px; -fx-background-radius: 6px; "
                + "-fx-font-size: 11px; -fx-font-weight: bold; -fx-padding: 4 9; -fx-cursor: hand;");
        addDirectBtn.setOnAction(e -> openDirectServerDialog(null));

        Button refreshAllBtn = new Button("↻");
        refreshAllBtn.setTooltip(new Tooltip(PluginI18n.t(
                "plugin.network.tooltip.refresh_all_discovery",
                "Refresh all monitored Spring Discovery Servers and Direct Servers")));
        refreshAllBtn.setStyle("-fx-background-color: -window-border; -fx-text-fill: -text-color; "
                + "-fx-border-radius: 6px; -fx-background-radius: 6px; "
                + "-fx-font-size: 11.5px; -fx-font-weight: bold; -fx-padding: 5 9; -fx-cursor: hand;");
        refreshAllBtn.setOnAction(e -> refreshAllDiscoveryServers());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox actionBar = new HBox(6, addDiscoveryBtn, addDirectBtn, spacer, refreshAllBtn);
        actionBar.setAlignment(Pos.CENTER_LEFT);

        // Legend for Green / Yellow / Red indicators
        HBox legend = buildStatusLegend();

        ScrollPane scroll = new ScrollPane(treeContainer);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setStyle("-fx-background-color: transparent; -fx-background: transparent; -fx-border-color: transparent;");
        VBox.setVgrow(scroll, Priority.ALWAYS);

        statusLabel.setWrapText(true);
        statusLabel.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 10.5px;");

        getChildren().addAll(actionBar, legend, scroll, statusLabel);

        // Poll all monitored systems (Discovery Servers, Direct Actuator Servers, and Docker) every 1 minute
        this.autoRefreshTimeline = new Timeline(new KeyFrame(
                Duration.minutes(1),
                e -> refreshAllDiscoveryServers()
        ));
        this.autoRefreshTimeline.setCycleCount(Animation.INDEFINITE);

        // Pause polling while detached during BentoFX tab switches/reparenting and resume when attached
        sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene != null) {
                if (autoRefreshTimeline.getStatus() != Animation.Status.RUNNING) {
                    autoRefreshTimeline.play();
                }
            } else {
                autoRefreshTimeline.pause();
            }
        });
        if (getScene() != null) {
            autoRefreshTimeline.play();
        }

        rebuildTree();
        refreshAllDiscoveryServers();
    }

    /**
     * Highlights the specified server instance ID in the indented server list (for toolbar sync).
     *
     * @param instanceId selected server instance ID
     */
    public void setSelectedInstanceId(String instanceId) {
        this.selectedInstanceId = instanceId != null ? instanceId : "";
        rebuildTree();
    }

    /**
     * Refreshes all configured Spring Discovery Servers, Direct Actuator Servers, and local Docker
     * containers asynchronously on a virtual thread, reconciling newly added or removed instances
     * and updating Green/Yellow/Red connectivity statuses.
     */
    public void refreshAllDiscoveryServers() {
        if (!refreshInFlight.compareAndSet(false, true)) {
            return;
        }
        statusLabel.setText(PluginI18n.t(
                "plugin.network.ui.discovering_spring_servers",
                "Refreshing monitored systems..."));
        Thread.ofVirtual().name("noc-spring-discover-all").start(() -> {
            try {
                discoveryService.discoverAll();
                dockerMonitorService.refreshContainers();
                List<DiscoveredSpringServer> all = collectAllMonitoredSystems();
                Set<String> currentIds = new HashSet<>();
                for (DiscoveredSpringServer s : all) {
                    if (s != null && s.instanceId() != null) {
                        currentIds.add(s.instanceId());
                    }
                }
                Platform.runLater(() -> {
                    int added = 0;
                    int removed = 0;
                    if (!knownSystemIds.isEmpty()) {
                        for (String id : currentIds) {
                            if (!knownSystemIds.contains(id)) added++;
                        }
                        for (String id : knownSystemIds) {
                            if (!currentIds.contains(id)) removed++;
                        }
                    }
                    knownSystemIds = currentIds;
                    if (!selectedInstanceId.isEmpty() && !currentIds.contains(selectedInstanceId)) {
                        selectedInstanceId = "";
                    }
                    rebuildTree();
                    notifyServersUpdated();
                    String ts = LocalTime.now().format(TIME_FMT);
                    if (all.isEmpty()) {
                        statusLabel.setText(PluginI18n.t(
                                "plugin.network.ui.no_discovery_servers",
                                "No monitored systems found yet.") + " • " + ts);
                    } else {
                        String delta = (added > 0 || removed > 0)
                                ? " (+" + added + " / -" + removed + ")"
                                : "";
                        statusLabel.setText(PluginI18n.t(
                                "plugin.network.ui.discovered_servers_count",
                                "Monitoring {0} system(s)", all.size()) + delta + " • " + ts);
                    }
                });
            } finally {
                refreshInFlight.set(false);
            }
        });
    }

    /**
     * Refreshes local Docker containers asynchronously via {@link DockerMonitorService}.
     */
    private void refreshDockerContainers() {
        statusLabel.setText("⏳ Docker...");
        Thread.ofVirtual().name("noc-docker-refresh").start(() -> {
            List<DockerContainerInfo> found = dockerMonitorService.refreshContainers();
            Platform.runLater(() -> {
                rebuildTree();
                notifyServersUpdated();
                String err = dockerMonitorService.getLastError().orElse(null);
                if (err != null) {
                    statusLabel.setText("⚠ Docker: " + err);
                } else {
                    statusLabel.setText("🐳 Docker: " + found.size() + " container(s)");
                }
            });
        });
    }

    /**
     * Probes a single directly configured Spring server asynchronously on a virtual thread.
     *
     * @param config direct server configuration to probe
     */
    private void refreshSingleDirectServer(DirectSpringServerConfig config) {
        statusLabel.setText("⏳ " + config.name() + "...");
        Thread.ofVirtual().name("noc-direct-probe-" + config.name()).start(() -> {
            DiscoveredSpringServer probed = discoveryService.probeDirectServer(config);
            Platform.runLater(() -> {
                rebuildTree();
                notifyServersUpdated();
                statusLabel.setText(probed.connectivityStatus().getLabel() + ": " + config.name());
            });
        });
    }

    /**
     * Refreshes a single discovery server asynchronously on a virtual thread.
     *
     * @param config discovery server to refresh
     */
    private void refreshSingleDiscoveryServer(SpringDiscoveryServerConfig config) {
        statusLabel.setText("⏳ " + config.name() + "...");
        Thread.ofVirtual().name("noc-spring-discover-" + config.name()).start(() -> {
            List<DiscoveredSpringServer> found = discoveryService.discoverServers(config);
            Platform.runLater(() -> {
                rebuildTree();
                notifyServersUpdated();
                String err = discoveryService.getLastRegistryError(config.id()).orElse(null);
                if (err != null) {
                    statusLabel.setText("⚠ " + config.name() + ": " + err);
                } else {
                    statusLabel.setText("✅ " + config.name() + ": " + found.size() + " server(s)");
                }
            });
        });
    }

    /**
     * Rebuilds the discovery server groups and their indented discovered server rows.
     */
    public void rebuildTree() {
        treeContainer.getChildren().clear();
        List<SpringDiscoveryServerConfig> configs = discoveryService.listDiscoveryServers();
        List<DirectSpringServerConfig> directs = discoveryService.listDirectServers();
        List<DockerContainerInfo> containers = dockerMonitorService.getCachedContainers();
        String dockerErr = dockerMonitorService.getLastError().orElse(null);

        if (configs.isEmpty() && directs.isEmpty() && containers.isEmpty() && dockerErr == null) {
            Label empty = new Label(PluginI18n.t(
                    "plugin.network.ui.add_discovery_hint",
                    "Click '+ Discovery' to connect to Eureka/Consul/Boot Admin/Nacos/Kubernetes, or '+ Server' to add a Spring Actuator endpoint directly."));
            empty.setWrapText(true);
            empty.setPadding(new Insets(12));
            empty.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 11px; "
                    + "-fx-background-color: -input-bg; -fx-border-color: -input-border; "
                    + "-fx-border-radius: 6px; -fx-background-radius: 6px;");
            treeContainer.getChildren().add(empty);
        }

        for (SpringDiscoveryServerConfig cfg : configs) {
            treeContainer.getChildren().add(buildDiscoveryGroupNode(cfg));
        }
        if (!directs.isEmpty()) {
            treeContainer.getChildren().add(buildDirectServersGroupNode(directs));
        }
        if (!containers.isEmpty() || dockerErr != null) {
            treeContainer.getChildren().add(buildDockerContainersGroupNode(containers, dockerErr));
        }
    }

    /**
     * Builds the Docker Containers group card listing every container discovered via Docker CLI
     * indented beneath it with Green / Yellow / Red status indicators.
     *
     * @param containers cached Docker containers
     * @param dockerErr  optional last Docker CLI error
     * @return styled {@link VBox} group card
     */
    private VBox buildDockerContainersGroupNode(List<DockerContainerInfo> containers, String dockerErr) {
        VBox group = new VBox(4);
        group.setPadding(new Insets(6));
        group.setStyle("-fx-background-color: -input-bg; -fx-border-color: -window-border; "
                + "-fx-border-width: 1px; -fx-border-radius: 7px; -fx-background-radius: 7px;");

        Label headerLbl = new Label("🐳 " + PluginI18n.t("plugin.network.ui.docker_containers_group", "Docker Containers")
                + " (" + containers.size() + ")");
        headerLbl.setStyle("-fx-text-fill: -title-color; -fx-font-size: 12px; -fx-font-weight: bold;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button refreshBtn = iconBtn("↻", "Refresh Docker containers", this::refreshDockerContainers);
        HBox header = new HBox(5, headerLbl, spacer, refreshBtn);
        header.setAlignment(Pos.CENTER_LEFT);
        group.getChildren().add(header);

        if (dockerErr != null) {
            Label errLbl = new Label("⚠ " + dockerErr);
            errLbl.setWrapText(true);
            errLbl.setStyle("-fx-text-fill: #fca5a5; -fx-font-size: 10px;");
            group.getChildren().add(errLbl);
        }

        VBox indentedList = new VBox(3);
        indentedList.setPadding(new Insets(4, 0, 2, 16));
        if (containers.isEmpty()) {
            Label noneLbl = new Label(PluginI18n.t(
                    "plugin.network.ui.no_docker_containers", "No Docker containers found"));
            noneLbl.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 10.5px; -fx-font-style: italic;");
            indentedList.getChildren().add(noneLbl);
        } else {
            for (DockerContainerInfo c : containers) {
                indentedList.getChildren().add(buildIndentedServerRow(c.toMonitoredSystem()));
            }
        }
        group.getChildren().add(indentedList);
        return group;
    }

    /**
     * Builds the "Direct Servers" group card containing all standalone Spring Actuator servers
     * added directly by the operator.
     *
     * @param directs list of configured direct Spring servers
     * @return styled {@link VBox} group card
     */
    private VBox buildDirectServersGroupNode(List<DirectSpringServerConfig> directs) {
        VBox group = new VBox(4);
        group.setPadding(new Insets(6));
        group.setStyle("-fx-background-color: -input-bg; -fx-border-color: -window-border; "
                + "-fx-border-width: 1px; -fx-border-radius: 7px; -fx-background-radius: 7px;");

        Label headerLbl = new Label("🖥 " + PluginI18n.t("plugin.network.ui.direct_servers_group", "Direct Servers")
                + " (" + directs.size() + ")");
        headerLbl.setStyle("-fx-text-fill: -title-color; -fx-font-size: 12px; -fx-font-weight: bold;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button refreshBtn = iconBtn("↻", "Refresh all direct servers", () ->
                Thread.ofVirtual().name("noc-direct-refresh-all").start(() -> {
                    discoveryService.probeAllDirectServers();
                    Platform.runLater(() -> {
                        rebuildTree();
                        notifyServersUpdated();
                    });
                }));
        HBox header = new HBox(5, headerLbl, spacer, refreshBtn);
        header.setAlignment(Pos.CENTER_LEFT);
        group.getChildren().add(header);

        VBox indentedList = new VBox(3);
        indentedList.setPadding(new Insets(4, 0, 2, 16));
        for (DirectSpringServerConfig cfg : directs) {
            DiscoveredSpringServer srv = discoveryService.getCachedDirectServer(cfg)
                    .orElse(new DiscoveredSpringServer(
                            SpringDiscoveryService.DIRECT_SERVER_PREFIX + cfg.id(),
                            SpringDiscoveryService.DIRECT_SERVER_PREFIX + cfg.id(),
                            "Direct Servers",
                            cfg.name(),
                            cfg.host(),
                            cfg.host(),
                            cfg.port(),
                            cfg.resolvedActuatorUrl(),
                            "UNKNOWN",
                            ConnectivityStatus.RED,
                            "Not probed yet — click refresh",
                            null
                    ));
            HBox row = buildIndentedServerRow(srv);
            Button rowRefresh = iconBtn("↻", "Probe " + cfg.name(), () -> refreshSingleDirectServer(cfg));
            Button rowEdit = iconBtn("✎", "Edit " + cfg.name(), () -> openDirectServerDialog(cfg));
            Button rowDel = iconBtn("✕", "Remove " + cfg.name(), () -> {
                discoveryService.deleteDirectServer(cfg.id());
                rebuildTree();
                notifyServersUpdated();
            });
            row.getChildren().addAll(rowRefresh, rowEdit, rowDel);
            indentedList.getChildren().add(row);
        }
        group.getChildren().add(indentedList);
        return group;
    }

    /**
     * Opens a themed modal dialog allowing the operator to enter a standalone Spring server directly
     * and connect to its Spring Boot Actuator endpoint.
     *
     * @param existing existing direct server configuration to edit, or {@code null} to add a new one
     */
    public void openDirectServerDialog(DirectSpringServerConfig existing) {
        Dialog<DirectSpringServerConfig> dialog = new Dialog<>();
        String dialogTitle = existing == null
                ? PluginI18n.t("plugin.network.ui.add_direct_dialog_title", "Add Direct Spring Server")
                : PluginI18n.t("plugin.network.ui.edit_direct_dialog_title", "Edit Direct Spring Server");
        String dialogHeader = PluginI18n.t(
                "plugin.network.ui.direct_dialog_header",
                "Enter a server directly to monitor its Spring Boot Actuator endpoint.");

        FxUi.configureDialog(
                dialog,
                getScene() != null ? getScene().getWindow() : null,
                getScene(),
                dialogTitle,
                dialogHeader);

        ButtonType saveType = new ButtonType(
                PluginI18n.t("plugin.network.ui.save_and_connect", "Save & Connect"),
                ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(saveType, ButtonType.CANCEL);

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(8);
        grid.setPadding(new Insets(12, 14, 10, 14));

        TextField nameField = styledField(existing != null ? existing.name() : "", "Payments API");
        TextField hostField = styledField(existing != null ? existing.host() : "", "10.0.0.25 or api.internal");
        TextField portField = styledField(existing != null ? String.valueOf(existing.port()) : "8080", "8080");
        CheckBox httpsBox = new CheckBox(PluginI18n.t("plugin.network.ui.actuator_use_https", "Use HTTPS for Actuator"));
        httpsBox.setSelected(existing != null && existing.useHttps());
        httpsBox.setStyle("-fx-text-fill: -text-color;");

        TextField pathField = styledField(existing != null ? existing.actuatorBasePath() : "/actuator", "/actuator");

        ComboBox<AuthType> authBox = new ComboBox<>();
        authBox.getItems().setAll(AuthType.values());
        authBox.setValue(existing != null ? existing.actuatorAuthType() : AuthType.NONE);
        authBox.getStyleClass().add("settings-choice-box");
        authBox.setMaxWidth(Double.MAX_VALUE);

        TextField userField = styledField(existing != null ? existing.actuatorUsername() : "", "Actuator Username");
        TextField headerField = styledField(existing != null ? existing.actuatorHeaderName() : "", "X-Actuator-Key");
        PasswordField secretField = styledPasswordField(
                existing != null ? existing.actuatorPasswordOrToken() : "", "Actuator Password / Token");
        wireAuthFieldEnablement(authBox, userField, headerField, secretField);

        int r = 0;
        grid.add(fieldLabel("Server Name:"), 0, r); grid.add(nameField, 1, r++);
        grid.add(fieldLabel("Host / IP:"), 0, r); grid.add(hostField, 1, r++);
        grid.add(fieldLabel("Port:"), 0, r); grid.add(portField, 1, r++);
        grid.add(httpsBox, 1, r++);
        grid.add(fieldLabel("Actuator Path:"), 0, r); grid.add(pathField, 1, r++);
        grid.add(new Separator(), 0, r++, 2, 1);
        grid.add(fieldLabel("Actuator Auth:"), 0, r); grid.add(authBox, 1, r++);
        grid.add(fieldLabel("Actuator User:"), 0, r); grid.add(userField, 1, r++);
        grid.add(fieldLabel("Actuator Header:"), 0, r); grid.add(headerField, 1, r++);
        grid.add(fieldLabel("Actuator Secret:"), 0, r); grid.add(secretField, 1, r++);

        dialog.getDialogPane().setContent(grid);

        dialog.setResultConverter(btn -> {
            if (btn != saveType) {
                return null;
            }
            String host = hostField.getText() != null ? hostField.getText().trim() : "";
            if (host.isBlank()) {
                return null;
            }
            int port = httpsBox.isSelected() ? 443 : 8080;
            try {
                if (portField.getText() != null && !portField.getText().isBlank()) {
                    port = Integer.parseInt(portField.getText().trim());
                }
            } catch (NumberFormatException ignored) {
                // Keep default port
            }
            return new DirectSpringServerConfig(
                    existing != null ? existing.id() : UUID.randomUUID().toString(),
                    nameField.getText(),
                    host,
                    port,
                    httpsBox.isSelected(),
                    pathField.getText(),
                    authBox.getValue(),
                    userField.getText(),
                    secretField.getText(),
                    headerField.getText()
            );
        });

        dialog.showAndWait().ifPresent(saved -> {
            discoveryService.saveDirectServer(saved);
            rebuildTree();
            refreshSingleDirectServer(saved);
        });
    }

    /**
     * Builds a discovery server header card with its indented child Spring server rows beneath it.
     *
     * @param cfg discovery server configuration
     * @return {@link VBox} representing the parent discovery server and its indented children
     */
    private VBox buildDiscoveryGroupNode(SpringDiscoveryServerConfig cfg) {
        VBox group = new VBox(4);
        group.setPadding(new Insets(6));
        group.setStyle("-fx-background-color: -input-bg; -fx-border-color: -window-border; "
                + "-fx-border-width: 1px; -fx-border-radius: 7px; -fx-background-radius: 7px;");

        List<DiscoveredSpringServer> children = discoveryService.getCachedServers(cfg.id());
        String registryErr = discoveryService.getLastRegistryError(cfg.id()).orElse(null);

        Label nameLbl = new Label("🖧 " + cfg.name());
        nameLbl.setStyle("-fx-text-fill: -title-color; -fx-font-size: 12px; -fx-font-weight: bold;");
        nameLbl.setTooltip(new Tooltip(cfg.discoveryType().getDisplayName() + "\n" + cfg.baseUrl()));

        Label typeBadge = new Label(cfg.discoveryType().name());
        typeBadge.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 9.5px; -fx-font-weight: bold; "
                + "-fx-background-color: -window-bg; -fx-border-color: -input-border; "
                + "-fx-border-radius: 4px; -fx-background-radius: 4px; -fx-padding: 1 5;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button refreshBtn = iconBtn("↻", "Refresh " + cfg.name(), () -> refreshSingleDiscoveryServer(cfg));
        Button editBtn = iconBtn("✎", "Edit " + cfg.name(), () -> openDiscoveryServerDialog(cfg));
        Button delBtn = iconBtn("✕", "Remove " + cfg.name(), () -> {
            discoveryService.deleteDiscoveryServer(cfg.id());
            rebuildTree();
            notifyServersUpdated();
        });

        HBox header = new HBox(5, nameLbl, spacer, refreshBtn, editBtn, delBtn);
        header.setAlignment(Pos.CENTER_LEFT);

        Label subLbl = new Label(cfg.baseUrl() + " (" + children.size() + ")");
        subLbl.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 10px;");
        HBox metaRow = new HBox(6, typeBadge, subLbl);
        metaRow.setAlignment(Pos.CENTER_LEFT);

        group.getChildren().addAll(header, metaRow);

        if (registryErr != null) {
            Label errLbl = new Label("⚠ " + registryErr);
            errLbl.setWrapText(true);
            errLbl.setStyle("-fx-text-fill: #fca5a5; -fx-font-size: 10.5px;");
            group.getChildren().add(errLbl);
        }

        // Indented list of discovered Spring servers beneath this discovery server
        VBox indentedList = new VBox(3);
        indentedList.setPadding(new Insets(4, 0, 2, 16));
        if (children.isEmpty()) {
            Label noneLbl = new Label(PluginI18n.t(
                    "plugin.network.ui.no_discovered_instances", "No Spring servers discovered"));
            noneLbl.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 10.5px; -fx-font-style: italic;");
            indentedList.getChildren().add(noneLbl);
        } else {
            for (DiscoveredSpringServer srv : children) {
                indentedList.getChildren().add(buildIndentedServerRow(srv));
            }
        }
        group.getChildren().add(indentedList);

        // Right-click menu on the Discovery Server group header/card to edit or refresh configuration
        ContextMenu discMenu = buildDiscoveryContextMenu(cfg);
        group.setOnContextMenuRequested(e -> {
            discMenu.show(group, e.getScreenX(), e.getScreenY());
            e.consume();
        });
        return group;
    }

    /**
     * Builds the right-click context menu for a Discovery Server (edit config, refresh, remove).
     *
     * @param cfg discovery server configuration
     * @return configured {@link ContextMenu}
     */
    private ContextMenu buildDiscoveryContextMenu(SpringDiscoveryServerConfig cfg) {
        MenuItem editItem = new MenuItem(PluginI18n.t(
                "plugin.network.ui.ctx_edit_discovery", "✎ Edit Discovery Server Configuration..."));
        editItem.setOnAction(e -> {
            emitSystemAction(cfg.name(), "edit_discovery", "Opened edit dialog for discovery server");
            openDiscoveryServerDialog(cfg);
        });

        MenuItem refreshItem = new MenuItem(PluginI18n.t(
                "plugin.network.ui.ctx_refresh_discovery", "↻ Refresh Discovery Server"));
        refreshItem.setOnAction(e -> {
            emitSystemAction(cfg.name(), "refresh_discovery", "Refreshed discovery server");
            refreshSingleDiscoveryServer(cfg);
        });

        MenuItem deleteItem = new MenuItem(PluginI18n.t(
                "plugin.network.ui.ctx_remove_discovery", "🗑 Remove Discovery Server"));
        deleteItem.setOnAction(e -> {
            if (confirmAction(
                    PluginI18n.t("plugin.network.ui.confirm_remove_discovery_title", "Remove Discovery Server"),
                    PluginI18n.t("plugin.network.ui.confirm_remove_discovery_body",
                            "Remove Discovery Server '{0}' from Monitored Systems?", cfg.name()))) {
                emitSystemAction(cfg.name(), "remove_discovery", "Removed discovery server from Monitored Systems");
                discoveryService.deleteDiscoveryServer(cfg.id());
                rebuildTree();
                notifyServersUpdated();
            }
        });

        return new ContextMenu(editItem, refreshItem, new SeparatorMenuItem(), deleteItem);
    }

    /**
     * Builds the right-click context menu for a Docker container (Start, Stop, Pause/Unpause, Delete with confirmation).
     *
     * @param srv Docker-backed {@link DiscoveredSpringServer}
     * @return configured {@link ContextMenu}
     */
    private ContextMenu buildDockerContextMenu(DiscoveredSpringServer srv) {
        String containerId = DockerContainerInfo.extractContainerId(srv);
        String state = srv.registryStatus() != null ? srv.registryStatus().toLowerCase(java.util.Locale.ROOT) : "";
        boolean isRunning = "running".equals(state);
        boolean isPaused = "paused".equals(state);

        MenuItem startItem = new MenuItem(PluginI18n.t("plugin.network.ui.ctx_docker_start", "▶ Start Container"));
        startItem.setDisable(isRunning);
        startItem.setOnAction(e -> runDockerLifecycleAction(srv.appName(), "Starting",
                () -> isPaused ? dockerMonitorService.unpauseContainer(containerId)
                        : dockerMonitorService.startContainer(containerId)));

        MenuItem stopItem = new MenuItem(PluginI18n.t("plugin.network.ui.ctx_docker_stop", "⏹ Stop Container"));
        stopItem.setDisable(!isRunning && !isPaused);
        stopItem.setOnAction(e -> runDockerLifecycleAction(srv.appName(), "Stopping",
                () -> dockerMonitorService.stopContainer(containerId)));

        MenuItem pauseItem = new MenuItem(isPaused
                ? PluginI18n.t("plugin.network.ui.ctx_docker_unpause", "▶ Unpause Container")
                : PluginI18n.t("plugin.network.ui.ctx_docker_pause", "⏸ Pause Container"));
        pauseItem.setDisable(!isRunning && !isPaused);
        pauseItem.setOnAction(e -> runDockerLifecycleAction(srv.appName(), isPaused ? "Unpausing" : "Pausing",
                () -> isPaused ? dockerMonitorService.unpauseContainer(containerId)
                        : dockerMonitorService.pauseContainer(containerId)));

        MenuItem deleteItem = new MenuItem(PluginI18n.t("plugin.network.ui.ctx_docker_delete", "🗑 Delete Container..."));
        deleteItem.setOnAction(e -> {
            if (confirmDeleteDockerContainer(srv, containerId)) {
                runDockerLifecycleAction(srv.appName(), "Deleting",
                        () -> dockerMonitorService.deleteContainer(containerId, true));
            }
        });

        return new ContextMenu(startItem, stopItem, pauseItem, new SeparatorMenuItem(), deleteItem);
    }

    /**
     * Executes a Docker container lifecycle action (start/stop/pause/unpause/delete) on a virtual
     * thread and refreshes the Docker containers list upon completion.
     *
     * @param containerName display name of the container
     * @param verb          progress verb (e.g., {@code "Starting"})
     * @param action        blocking Docker CLI command supplier
     */
    private void runDockerLifecycleAction(String containerName,
                                          String verb,
                                          java.util.function.Supplier<DockerMonitorService.CommandResult> action) {
        emitSystemAction(containerName, "docker_" + verb.toLowerCase(java.util.Locale.ROOT),
                verb + " Docker container " + containerName);
        statusLabel.setText("⏳ " + verb + " " + containerName + "...");
        Thread.ofVirtual().name("noc-docker-" + verb.toLowerCase(java.util.Locale.ROOT)).start(() -> {
            DockerMonitorService.CommandResult res = action.get();
            dockerMonitorService.refreshContainers();
            Platform.runLater(() -> {
                rebuildTree();
                notifyServersUpdated();
                if (res != null && res.isSuccess()) {
                    statusLabel.setText("✅ " + verb + " " + containerName + " succeeded");
                } else {
                    String err = (res != null && res.stderr() != null && !res.stderr().isBlank())
                            ? res.stderr().trim() : "Command failed";
                    statusLabel.setText("⚠ " + containerName + ": " + err);
                }
            });
        });
    }

    /**
     * Shows a detailed confirmation dialog before deleting a Docker container, listing the
     * container instance name, ID, image, state, status, ports, networks, size, and health.
     *
     * @param srv         Docker-backed {@link DiscoveredSpringServer}
     * @param containerId extracted Docker container ID
     * @return {@code true} if the operator confirmed permanent deletion
     */
    private boolean confirmDeleteDockerContainer(DiscoveredSpringServer srv, String containerId) {
        DockerContainerInfo info = dockerMonitorService.getCachedContainers().stream()
                .filter(c -> containerId.equals(c.containerId()) || containerId.equals(c.name()))
                .findFirst()
                .orElse(null);

        String name = (info != null && info.name() != null && !info.name().isBlank()) ? info.name() : srv.appName();
        String id = (info != null && info.containerId() != null && !info.containerId().isBlank()) ? info.containerId() : containerId;
        String image = (info != null && info.image() != null && !info.image().isBlank()) ? info.image() : srv.host();
        String state = (info != null && info.state() != null && !info.state().isBlank()) ? info.state() : srv.registryStatus();
        String status = (info != null && info.status() != null && !info.status().isBlank()) ? info.status() : srv.statusDetail();
        String ports = (info != null && info.ports() != null && !info.ports().isBlank()) ? info.ports() : "None";
        String networks = (info != null && info.networks() != null && !info.networks().isBlank()) ? info.networks() : "None";
        String size = (info != null && info.size() != null && !info.size().isBlank()) ? info.size() : "N/A";
        String health = srv.connectivityStatus() != null ? srv.connectivityStatus().getLabel() : "Unknown";

        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        FxUi.configureDialog(
                alert,
                getScene() != null ? getScene().getWindow() : null,
                getScene(),
                PluginI18n.t("plugin.network.ui.confirm_delete_docker_title", "Delete Docker Container"),
                PluginI18n.t("plugin.network.ui.confirm_delete_docker_header",
                        "Permanently delete Docker container '{0}'? This action cannot be undone.", name));

        GridPane details = new GridPane();
        details.setHgap(12);
        details.setVgap(6);
        details.setPadding(new Insets(10, 12, 10, 12));
        details.setStyle("-fx-background-color: -input-bg; -fx-border-color: -input-border; "
                + "-fx-border-radius: 6px; -fx-background-radius: 6px;");

        String[][] rows = {
                {"Instance Name:", name},
                {"Container ID:", id},
                {"Image:", image},
                {"State:", state},
                {"Status:", status},
                {"Health:", health},
                {"Ports:", ports},
                {"Networks:", networks},
                {"Size:", size}
        };
        for (int i = 0; i < rows.length; i++) {
            Label keyLbl = new Label(rows[i][0]);
            keyLbl.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 11.5px; -fx-font-weight: bold;");
            Label valLbl = new Label(rows[i][1] != null ? rows[i][1] : "N/A");
            valLbl.setWrapText(true);
            valLbl.setMaxWidth(340);
            valLbl.setStyle("-fx-text-fill: -text-color; -fx-font-size: 11.5px;");
            details.add(keyLbl, 0, i);
            details.add(valLbl, 1, i);
        }

        alert.getDialogPane().setContent(details);
        alert.getDialogPane().setMinWidth(460);
        return alert.showAndWait().filter(b -> b == ButtonType.OK).isPresent();
    }

    /**
     * Shows a themed confirmation dialog before destructive actions (such as deleting a container).
     *
     * @param title dialog title
     * @param body  confirmation prompt text
     * @return {@code true} if the user confirmed
     */
    private boolean confirmAction(String title, String body) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        FxUi.configureDialog(
                alert,
                getScene() != null ? getScene().getWindow() : null,
                getScene(),
                title,
                body);
        return alert.showAndWait().filter(b -> b == ButtonType.OK).isPresent();
    }

    /**
     * Builds an indented clickable row for a discovered Spring server with its Green/Yellow/Red dot.
     *
     * @param srv discovered Spring server
     * @return clickable {@link HBox} row
     */
    private HBox buildIndentedServerRow(DiscoveredSpringServer srv) {
        Circle dot = new Circle(4.5, Color.web(srv.connectivityStatus().getHexColor()));

        Label appLbl = new Label(srv.appName());
        appLbl.setStyle("-fx-text-fill: -text-color; -fx-font-size: 11.5px; -fx-font-weight: bold;");

        String endpoint = DockerContainerInfo.isDockerSystem(srv)
                ? srv.host() + " • " + srv.registryStatus()
                : (!srv.ipAddress().isBlank() ? srv.ipAddress() : srv.host()) + ":" + srv.port();
        Label hostLbl = new Label(endpoint);
        hostLbl.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 10px;");

        VBox textBox = new VBox(1, appLbl, hostLbl);
        HBox.setHgrow(textBox, Priority.ALWAYS);

        HBox row = new HBox(7, dot, textBox);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(4, 7, 4, 7));

        boolean selected = srv.instanceId().equals(selectedInstanceId);
        if (selected) {
            row.setStyle("-fx-background-color: rgba(56, 189, 248, 0.18); -fx-border-color: -accent-color; "
                    + "-fx-border-width: 1px; -fx-border-radius: 6px; -fx-background-radius: 6px; -fx-cursor: hand;");
        } else {
            row.setStyle("-fx-background-color: -window-bg; -fx-border-color: -input-border; "
                    + "-fx-border-width: 1px; -fx-border-radius: 6px; -fx-background-radius: 6px; -fx-cursor: hand;");
        }

        Tooltip.install(row, new Tooltip(
                srv.appName() + "\n"
                        + "Endpoint: " + endpoint + "\n"
                        + "Actuator: " + srv.actuatorUrl() + "\n"
                        + "Status: " + srv.connectivityStatus().getLabel() + "\n"
                        + srv.statusDetail()));

        row.setOnMouseClicked(e -> {
            if (e.getButton() != MouseButton.PRIMARY) {
                return;
            }
            selectedInstanceId = srv.instanceId();
            rebuildTree();
            emitSystemAction(srv.appName(), "select", "Selected monitored system (" + srv.actuatorUrl() + ")");
            if (onServerSelected != null) {
                onServerSelected.accept(srv);
            }
        });

        // Attach context-sensitive right-click menu for Docker containers, Discovery Servers, and Direct Servers
        row.setOnContextMenuRequested(e -> {
            ContextMenu menu;
            if (DockerContainerInfo.isDockerSystem(srv)) {
                menu = buildDockerContextMenu(srv);
            } else {
                menu = buildSpringServerContextMenu(srv);
            }
            if (menu != null) {
                menu.show(row, e.getScreenX(), e.getScreenY());
                e.consume();
            }
        });
        return row;
    }

    /**
     * Builds the right-click context menu for a Spring Boot server (whether discovered via a
     * Discovery Server or added directly), dynamically populating options for every exposed
     * Spring Boot Actuator endpoint alongside edit/refresh/remove controls.
     *
     * @param srv target Spring Boot server
     * @return configured {@link ContextMenu}
     */
    private ContextMenu buildSpringServerContextMenu(DiscoveredSpringServer srv) {
        ContextMenu menu = new ContextMenu();
        List<String> cached = discoveryService.getCachedExposedActuatorEndpoints(srv.instanceId());

        if (!cached.isEmpty()) {
            populateActuatorMenuItems(menu, srv, cached);
        } else {
            MenuItem loadingItem = new MenuItem("⏳ Discovering Actuator endpoints...");
            loadingItem.setDisable(true);
            menu.getItems().add(loadingItem);
            // Fetch exposed Actuator endpoints asynchronously and update the open context menu in place
            Thread.ofVirtual().name("noc-actuator-menu-" + srv.appName()).start(() -> {
                List<String> discovered = discoveryService.fetchExposedActuatorEndpoints(srv);
                Platform.runLater(() -> {
                    int idx = menu.getItems().indexOf(loadingItem);
                    if (idx >= 0) {
                        menu.getItems().remove(idx);
                        if (discovered.isEmpty()) {
                            MenuItem none = new MenuItem("⚠ No Actuator endpoints available");
                            none.setDisable(true);
                            menu.getItems().add(idx, none);
                        } else {
                            List<MenuItem> items = createActuatorMenuItems(srv, discovered);
                            menu.getItems().addAll(idx, items);
                        }
                    }
                });
            });
        }

        menu.getItems().add(new SeparatorMenuItem());

        // Append parent Discovery Server or Direct Server management actions
        if (srv.discoveryServerId() != null
                && srv.discoveryServerId().startsWith(SpringDiscoveryService.DIRECT_SERVER_PREFIX)) {
            String directId = srv.discoveryServerId().substring(SpringDiscoveryService.DIRECT_SERVER_PREFIX.length());
            DirectSpringServerConfig directCfg = discoveryService.listDirectServers().stream()
                    .filter(c -> directId.equals(c.id())).findFirst().orElse(null);
            if (directCfg != null) {
                MenuItem editDirect = new MenuItem(PluginI18n.t(
                        "plugin.network.ui.ctx_edit_direct", "✎ Edit Server Configuration..."));
                editDirect.setOnAction(ev -> openDirectServerDialog(directCfg));
                MenuItem refreshDirect = new MenuItem(PluginI18n.t("plugin.network.ui.ctx_refresh", "↻ Refresh"));
                refreshDirect.setOnAction(ev -> refreshSingleDirectServer(directCfg));
                MenuItem removeDirect = new MenuItem(PluginI18n.t("plugin.network.ui.ctx_remove_direct", "🗑 Remove Server..."));
                removeDirect.setOnAction(ev -> {
                    if (confirmAction("Remove Server", "Remove '" + directCfg.name() + "' from Monitored Systems?")) {
                        discoveryService.deleteDirectServer(directCfg.id());
                        rebuildTree();
                        notifyServersUpdated();
                    }
                });
                menu.getItems().addAll(editDirect, refreshDirect, new SeparatorMenuItem(), removeDirect);
            }
        } else {
            SpringDiscoveryServerConfig discCfg = discoveryService.getStore()
                    .findById(srv.discoveryServerId()).orElse(null);
            if (discCfg != null) {
                menu.getItems().addAll(buildDiscoveryContextMenu(discCfg).getItems());
            }
        }

        return menu;
    }

    /**
     * Appends Actuator endpoint menu items to {@code menu}.
     *
     * @param menu      target context menu
     * @param srv       target Spring Boot server
     * @param endpoints exposed Actuator endpoint names
     */
    private void populateActuatorMenuItems(ContextMenu menu, DiscoveredSpringServer srv, List<String> endpoints) {
        menu.getItems().addAll(createActuatorMenuItems(srv, endpoints));
    }

    /**
     * Creates menu items for each exposed Spring Boot Actuator endpoint, distinguishing read-only
     * GET inspection endpoints from mutating POST endpoints ({@code shutdown}, {@code refresh})
     * which require operator confirmation.
     *
     * @param srv       target Spring Boot server
     * @param endpoints exposed Actuator endpoint IDs
     * @return list of {@link MenuItem}s
     */
    private List<MenuItem> createActuatorMenuItems(DiscoveredSpringServer srv, List<String> endpoints) {
        List<MenuItem> items = new java.util.ArrayList<>();
        for (String ep : endpoints) {
            boolean isMutatingPost = "shutdown".equalsIgnoreCase(ep) || "refresh".equalsIgnoreCase(ep);
            String label = formatActuatorEndpointLabel(ep);
            MenuItem item = new MenuItem(label);
            item.setOnAction(e -> {
                if (isMutatingPost) {
                    String title = "shutdown".equalsIgnoreCase(ep) ? "Graceful Shutdown" : "Refresh Context";
                    String body = "Send POST /actuator/" + ep + " to '" + srv.appName() + "' (" + srv.actuatorUrl() + ")?";
                    if (!confirmAction(title, body)) {
                        return;
                    }
                }
                invokeAndShowActuatorEndpoint(srv, ep, isMutatingPost);
            });
            items.add(item);
        }
        return items;
    }

    /**
     * Returns a friendly icon + label for a Spring Boot Actuator endpoint ID.
     *
     * @param endpoint Actuator endpoint name
     * @return display label
     */
    private static String formatActuatorEndpointLabel(String endpoint) {
        return switch (endpoint.toLowerCase(java.util.Locale.ROOT)) {
            case "health" -> "💓 Health (/health)";
            case "info" -> "ℹ App Info (/info)";
            case "metrics" -> "📊 Metrics (/metrics)";
            case "env" -> "⚙ Environment (/env)";
            case "loggers" -> "📝 Loggers (/loggers)";
            case "threaddump" -> "🧵 Thread Dump (/threaddump)";
            case "mappings" -> "🗺 Request Mappings (/mappings)";
            case "beans" -> "☕ Spring Beans (/beans)";
            case "scheduledtasks" -> "⏰ Scheduled Tasks (/scheduledtasks)";
            case "caches" -> "⚡ Caches (/caches)";
            case "configprops" -> "🔧 Config Props (/configprops)";
            case "conditions" -> "📋 Conditions (/conditions)";
            case "httpexchanges", "httptrace" -> "🌐 HTTP Exchanges (/" + endpoint + ")";
            case "flyway", "liquibase" -> "🗄 DB Migrations (/" + endpoint + ")";
            case "prometheus" -> "📈 Prometheus Metrics (/prometheus)";
            case "refresh" -> "🔄 Refresh Context (POST /refresh)";
            case "shutdown" -> "⏻ Graceful Shutdown (POST /shutdown)";
            default -> "🔌 Actuator /" + endpoint;
        };
    }

    /**
     * Calls an Actuator endpoint asynchronously and presents the pretty-printed response in a
     * themed modal dialog with a Copy to Clipboard button.
     *
     * @param srv      target Spring Boot server
     * @param endpoint Actuator endpoint ID
     * @param isPost   {@code true} for POST, {@code false} for GET
     */
    private void invokeAndShowActuatorEndpoint(DiscoveredSpringServer srv, String endpoint, boolean isPost) {
        emitSystemAction(srv.appName(), (isPost ? "actuator_post:" : "actuator_get:") + "/" + endpoint,
                "Invoked " + (isPost ? "POST " : "GET ") + srv.actuatorUrl() + "/" + endpoint);
        statusLabel.setText("⏳ " + (isPost ? "POST " : "GET ") + srv.appName() + " /" + endpoint + "...");
        Thread.ofVirtual().name("noc-actuator-ep-" + endpoint).start(() -> {
            SpringDiscoveryService.ActuatorEndpointResponse resp =
                    discoveryService.invokeActuatorEndpoint(srv, endpoint, isPost);
            Platform.runLater(() -> {
                statusLabel.setText(resp.isSuccess()
                        ? "✅ " + srv.appName() + " /" + endpoint + " (HTTP " + resp.statusCode() + ")"
                        : "⚠ " + srv.appName() + " /" + endpoint + ": " + resp.error());
                showActuatorResponseDialog(srv, endpoint, isPost, resp);
            });
        });
    }

    /**
     * Displays the response from an Actuator endpoint in a themed modal dialog with a Copy button.
     *
     * @param srv      target server
     * @param endpoint invoked endpoint ID
     * @param isPost   whether POST was used
     * @param resp     endpoint response
     */
    private void showActuatorResponseDialog(DiscoveredSpringServer srv,
                                            String endpoint,
                                            boolean isPost,
                                            SpringDiscoveryService.ActuatorEndpointResponse resp) {
        Dialog<Void> dialog = new Dialog<>();
        String title = srv.appName() + " — Actuator /" + endpoint;
        String header = (isPost ? "POST " : "GET ") + srv.actuatorUrl() + "/" + endpoint
                + "  •  " + (resp.isSuccess() ? "HTTP " + resp.statusCode() + " OK" : "Error: " + resp.error());
        FxUi.configureDialog(
                dialog,
                getScene() != null ? getScene().getWindow() : null,
                getScene(),
                title,
                header);

        ButtonType copyType = new ButtonType("📋 Copy", ButtonBar.ButtonData.LEFT);
        dialog.getDialogPane().getButtonTypes().addAll(copyType, ButtonType.CLOSE);

        TextArea area = new TextArea(resp.body() != null && !resp.body().isBlank()
                ? resp.body()
                : (resp.error() != null ? resp.error() : "(empty response)"));
        area.setEditable(false);
        area.setWrapText(false);
        area.setPrefWidth(640);
        area.setPrefHeight(420);
        area.setStyle("-fx-font-family: 'Consolas', 'Courier New', monospace; -fx-font-size: 11.5px; "
                + "-fx-control-inner-background: -input-bg; -fx-text-fill: -text-color; "
                + "-fx-border-color: -input-border; -fx-border-radius: 6px;");
        dialog.getDialogPane().setContent(area);

        Button copyBtn = (Button) dialog.getDialogPane().lookupButton(copyType);
        if (copyBtn != null) {
            copyBtn.addEventFilter(javafx.event.ActionEvent.ACTION, ev -> {
                ClipboardContent cc = new ClipboardContent();
                cc.putString(area.getText());
                Clipboard.getSystemClipboard().setContent(cc);
                copyBtn.setText("✅ Copied");
                ev.consume();
            });
        }
        dialog.showAndWait();
    }

    /**
     * Opens a themed modal dialog to add or edit a Spring Discovery Server along with its
     * Discovery authentication and Spring Boot Actuator authentication settings.
     *
     * @param existing existing configuration to edit, or {@code null} to add a new one
     */
    public void openDiscoveryServerDialog(SpringDiscoveryServerConfig existing) {
        Dialog<SpringDiscoveryServerConfig> dialog = new Dialog<>();
        String dialogTitle = existing == null
                ? PluginI18n.t("plugin.network.ui.add_discovery_dialog_title", "Add Spring Discovery Server")
                : PluginI18n.t("plugin.network.ui.edit_discovery_dialog_title", "Edit Spring Discovery Server");
        String dialogHeader = PluginI18n.t(
                "plugin.network.ui.discovery_dialog_header",
                "Configure a Spring Discovery Server and Spring Boot Actuator authentication.");

        FxUi.configureDialog(
                dialog,
                getScene() != null ? getScene().getWindow() : null,
                getScene(),
                dialogTitle,
                dialogHeader);

        ButtonType saveType = new ButtonType(
                PluginI18n.t("plugin.network.ui.save_and_discover", "Save & Discover"),
                ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(saveType, ButtonType.CANCEL);

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(8);
        grid.setPadding(new Insets(12, 14, 10, 14));

        // --- Section 1: Discovery Server Connection ---
        Label sec1 = sectionHeader(PluginI18n.t("plugin.network.ui.discovery_server_section", "Discovery Server Connection"));
        TextField nameField = styledField(existing != null ? existing.name() : "", "Production Eureka");
        ComboBox<DiscoveryType> typeBox = new ComboBox<>();
        typeBox.getItems().setAll(DiscoveryType.values());
        typeBox.setValue(existing != null ? existing.discoveryType() : DiscoveryType.EUREKA);
        typeBox.getStyleClass().add("settings-choice-box");
        typeBox.setMaxWidth(Double.MAX_VALUE);

        TextField urlField = styledField(
                existing != null ? existing.baseUrl() : "",
                typeBox.getValue().getDefaultUrlPlaceholder());
        TextField nsField = styledField(existing != null ? existing.namespace() : "", "default (optional)");
        nsField.setDisable(!typeBox.getValue().supportsNamespace());
        typeBox.setOnAction(e -> {
            DiscoveryType sel = typeBox.getValue();
            if (sel != null) {
                urlField.setPromptText(sel.getDefaultUrlPlaceholder());
                nsField.setDisable(!sel.supportsNamespace());
            }
        });

        ComboBox<AuthType> discAuthBox = new ComboBox<>();
        discAuthBox.getItems().setAll(AuthType.values());
        discAuthBox.setValue(existing != null ? existing.discoveryAuthType() : AuthType.NONE);
        discAuthBox.getStyleClass().add("settings-choice-box");
        discAuthBox.setMaxWidth(Double.MAX_VALUE);

        TextField discUserField = styledField(existing != null ? existing.discoveryUsername() : "", "Username");
        TextField discHeaderField = styledField(existing != null ? existing.discoveryHeaderName() : "", "X-Consul-Token / X-API-Key");
        PasswordField discSecretField = styledPasswordField(existing != null ? existing.discoveryPasswordOrToken() : "", "Password / Token");
        wireAuthFieldEnablement(discAuthBox, discUserField, discHeaderField, discSecretField);

        // --- Section 2: Spring Boot Actuator Connection ---
        Label sec2 = sectionHeader(PluginI18n.t("plugin.network.ui.actuator_connection_section", "Spring Boot Actuator Connection"));
        TextField actPathField = styledField(existing != null ? existing.actuatorBasePath() : "/actuator", "/actuator");
        TextField actPortField = styledField(
                existing != null && existing.actuatorPortOverride() > 0 ? String.valueOf(existing.actuatorPortOverride()) : "",
                "Auto (discovered port)");
        CheckBox actHttpsBox = new CheckBox(PluginI18n.t("plugin.network.ui.actuator_use_https", "Use HTTPS for Actuator"));
        actHttpsBox.setSelected(existing != null && existing.actuatorUseHttps());
        actHttpsBox.setStyle("-fx-text-fill: -text-color;");

        ComboBox<AuthType> actAuthBox = new ComboBox<>();
        actAuthBox.getItems().setAll(AuthType.values());
        actAuthBox.setValue(existing != null ? existing.actuatorAuthType() : AuthType.NONE);
        actAuthBox.getStyleClass().add("settings-choice-box");
        actAuthBox.setMaxWidth(Double.MAX_VALUE);

        TextField actUserField = styledField(existing != null ? existing.actuatorUsername() : "", "Actuator Username");
        TextField actHeaderField = styledField(existing != null ? existing.actuatorHeaderName() : "", "X-Actuator-Key");
        PasswordField actSecretField = styledPasswordField(existing != null ? existing.actuatorPasswordOrToken() : "", "Actuator Password / Token");
        wireAuthFieldEnablement(actAuthBox, actUserField, actHeaderField, actSecretField);

        int r = 0;
        grid.add(sec1, 0, r++, 2, 1);
        grid.add(fieldLabel("Name:"), 0, r); grid.add(nameField, 1, r++);
        grid.add(fieldLabel("Discovery Type:"), 0, r); grid.add(typeBox, 1, r++);
        grid.add(fieldLabel("Server URL:"), 0, r); grid.add(urlField, 1, r++);
        grid.add(fieldLabel("Namespace:"), 0, r); grid.add(nsField, 1, r++);
        grid.add(fieldLabel("Discovery Auth:"), 0, r); grid.add(discAuthBox, 1, r++);
        grid.add(fieldLabel("Discovery User:"), 0, r); grid.add(discUserField, 1, r++);
        grid.add(fieldLabel("Discovery Header:"), 0, r); grid.add(discHeaderField, 1, r++);
        grid.add(fieldLabel("Discovery Secret:"), 0, r); grid.add(discSecretField, 1, r++);

        grid.add(new Separator(), 0, r++, 2, 1);
        grid.add(sec2, 0, r++, 2, 1);
        grid.add(fieldLabel("Actuator Path:"), 0, r); grid.add(actPathField, 1, r++);
        grid.add(fieldLabel("Port Override:"), 0, r); grid.add(actPortField, 1, r++);
        grid.add(actHttpsBox, 1, r++);
        grid.add(fieldLabel("Actuator Auth:"), 0, r); grid.add(actAuthBox, 1, r++);
        grid.add(fieldLabel("Actuator User:"), 0, r); grid.add(actUserField, 1, r++);
        grid.add(fieldLabel("Actuator Header:"), 0, r); grid.add(actHeaderField, 1, r++);
        grid.add(fieldLabel("Actuator Secret:"), 0, r); grid.add(actSecretField, 1, r++);

        ScrollPane dialogScroll = new ScrollPane(grid);
        dialogScroll.setFitToWidth(true);
        dialogScroll.setPrefViewportHeight(470);
        dialogScroll.setPrefViewportWidth(440);
        dialogScroll.setStyle("-fx-background-color: -window-bg; -fx-background: -window-bg;");
        dialog.getDialogPane().setContent(dialogScroll);

        dialog.setResultConverter(btn -> {
            if (btn != saveType) {
                return null;
            }
            String url = urlField.getText() != null ? urlField.getText().trim() : "";
            if (url.isBlank()) {
                return null;
            }
            int portOverride = 0;
            try {
                if (actPortField.getText() != null && !actPortField.getText().isBlank()) {
                    portOverride = Integer.parseInt(actPortField.getText().trim());
                }
            } catch (NumberFormatException ignored) {
                portOverride = 0;
            }
            return new SpringDiscoveryServerConfig(
                    existing != null ? existing.id() : UUID.randomUUID().toString(),
                    nameField.getText(),
                    typeBox.getValue(),
                    url,
                    nsField.getText(),
                    discAuthBox.getValue(),
                    discUserField.getText(),
                    discSecretField.getText(),
                    discHeaderField.getText(),
                    actPathField.getText(),
                    actAuthBox.getValue(),
                    actUserField.getText(),
                    actSecretField.getText(),
                    actHeaderField.getText(),
                    actHttpsBox.isSelected(),
                    portOverride
            );
        });

        dialog.showAndWait().ifPresent(saved -> {
            discoveryService.saveDiscoveryServer(saved);
            rebuildTree();
            refreshSingleDiscoveryServer(saved);
        });
    }

    /**
     * Builds the compact Green / Yellow / Red status legend shown at the top of the panel.
     *
     * @return styled {@link HBox} legend
     */
    private static HBox buildStatusLegend() {
        HBox box = new HBox(10);
        box.setAlignment(Pos.CENTER_LEFT);
        box.getChildren().addAll(
                legendItem(ConnectivityStatus.GREEN, PluginI18n.t("plugin.network.ui.status_green_short", "Actuator")),
                legendItem(ConnectivityStatus.YELLOW, PluginI18n.t("plugin.network.ui.status_yellow_short", "IP Only")),
                legendItem(ConnectivityStatus.RED, PluginI18n.t("plugin.network.ui.status_red_short", "Offline"))
        );
        return box;
    }

    /**
     * Builds one dot + label pair for the connectivity status legend.
     *
     * @param status connectivity status
     * @param text   short label text
     * @return {@link HBox}
     */
    private static HBox legendItem(ConnectivityStatus status, String text) {
        Circle c = new Circle(3.5, Color.web(status.getHexColor()));
        Label l = new Label(text);
        l.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 10px;");
        HBox item = new HBox(4, c, l);
        item.setAlignment(Pos.CENTER_LEFT);
        return item;
    }

    /**
     * Collects all monitored systems (Spring Discovery servers, Direct Actuator servers, and Docker containers).
     *
     * @return unified list of monitored systems
     */
    private List<DiscoveredSpringServer> collectAllMonitoredSystems() {
        List<DiscoveredSpringServer> all = new java.util.ArrayList<>(discoveryService.getAllCachedServers());
        for (DockerContainerInfo c : dockerMonitorService.getCachedContainers()) {
            all.add(c.toMonitoredSystem());
        }
        return List.copyOf(all);
    }

    /**
     * Notifies the parent NOC view of the current flattened list of monitored systems.
     */
    private void notifyServersUpdated() {
        if (onServersUpdated != null) {
            onServersUpdated.accept(collectAllMonitoredSystems());
        }
    }

    /**
     * Enables/disables username, header, and secret inputs dynamically based on selected {@link AuthType}.
     *
     * @param authBox     auth type selector
     * @param userField   Basic auth username field
     * @param headerField API key header name field
     * @param secretField password/token field
     */
    private static void wireAuthFieldEnablement(ComboBox<AuthType> authBox,
                                                TextField userField,
                                                TextField headerField,
                                                PasswordField secretField) {
        Runnable update = () -> {
            AuthType t = authBox.getValue() != null ? authBox.getValue() : AuthType.NONE;
            userField.setDisable(t != AuthType.BASIC);
            headerField.setDisable(t != AuthType.API_KEY_HEADER);
            secretField.setDisable(t == AuthType.NONE);
        };
        authBox.setOnAction(e -> update.run());
        update.run();
    }

    /**
     * Creates a compact icon button for discovery server row actions.
     *
     * @param icon    single-codepoint Unicode icon
     * @param tooltip hover tooltip
     * @param action  click handler
     * @return styled {@link Button}
     */
    private static Button iconBtn(String icon, String tooltip, Runnable action) {
        Button b = new Button(icon);
        b.setTooltip(new Tooltip(tooltip));
        b.setStyle("-fx-background-color: transparent; -fx-text-fill: -text-muted; "
                + "-fx-border-color: -input-border; -fx-border-radius: 4px; -fx-background-radius: 4px; "
                + "-fx-font-size: 10.5px; -fx-padding: 1 5; -fx-cursor: hand;");
        b.setOnAction(e -> action.run());
        return b;
    }

    /**
     * Creates a themed section heading label for the Add/Edit Discovery Server dialog.
     *
     * @param text heading text
     * @return styled {@link Label}
     */
    private static Label sectionHeader(String text) {
        Label l = new Label(text);
        l.setStyle("-fx-text-fill: -title-color; -fx-font-size: 12px; -fx-font-weight: bold;");
        return l;
    }

    /**
     * Creates a themed form field label.
     *
     * @param text label text
     * @return styled {@link Label}
     */
    private static Label fieldLabel(String text) {
        Label l = new Label(text);
        l.setStyle("-fx-text-fill: -text-color; -fx-font-size: 11.5px; -fx-font-weight: bold;");
        return l;
    }

    /**
     * Creates a themed {@link TextField} styled with {@code settings-input}.
     *
     * @param value  initial value
     * @param prompt prompt text
     * @return styled {@link TextField}
     */
    private static TextField styledField(String value, String prompt) {
        TextField f = new TextField(value != null ? value : "");
        f.setPromptText(prompt);
        f.getStyleClass().add("settings-input");
        f.setPrefWidth(250);
        return f;
    }

    /**
     * Creates a themed {@link PasswordField} styled with {@code settings-input}.
     *
     * @param value  initial value
     * @param prompt prompt text
     * @return styled {@link PasswordField}
     */
    private static PasswordField styledPasswordField(String value, String prompt) {
        PasswordField f = new PasswordField();
        f.setText(value != null ? value : "");
        f.setPromptText(prompt);
        f.getStyleClass().add("settings-input");
        f.setPrefWidth(250);
        return f;
    }
}
