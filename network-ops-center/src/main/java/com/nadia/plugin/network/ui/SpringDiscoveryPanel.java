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
import com.nadia.plugin.network.service.SpringDiscoveryService;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;

import java.util.List;
import java.util.UUID;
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
     * Refreshes all configured Spring Discovery Servers asynchronously on a virtual thread.
     */
    public void refreshAllDiscoveryServers() {
        statusLabel.setText(PluginI18n.t(
                "plugin.network.ui.discovering_spring_servers",
                "Refreshing monitored systems..."));
        Thread.ofVirtual().name("noc-spring-discover-all").start(() -> {
            discoveryService.discoverAll();
            dockerMonitorService.refreshContainers();
            List<DiscoveredSpringServer> all = collectAllMonitoredSystems();
            Platform.runLater(() -> {
                rebuildTree();
                notifyServersUpdated();
                if (all.isEmpty()) {
                    statusLabel.setText(PluginI18n.t(
                            "plugin.network.ui.no_discovery_servers",
                            "No monitored systems found yet."));
                } else {
                    statusLabel.setText(PluginI18n.t(
                            "plugin.network.ui.discovered_servers_count",
                            "Monitoring {0} system(s)", all.size()));
                }
            });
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
        return group;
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
            selectedInstanceId = srv.instanceId();
            rebuildTree();
            if (onServerSelected != null) {
                onServerSelected.accept(srv);
            }
        });
        return row;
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
