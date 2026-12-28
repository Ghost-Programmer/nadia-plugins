package com.nadia.plugin.network.ui;

import com.nadia.plugin.network.service.NetworkScannerService;
import com.nadia.plugin.network.service.PassiveNetworkListenerService;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.List;

/**
 * Interactive Network Operations Center (NOC) JavaFX workspace view featuring
 * Zero-Trust network approval and live 2D LAN topology visualization.
 *
 * <p>2D Network Printer cards and per-device quick actions are hosted in Nadia's unified
 * {@code 🏠 Smart Home & Devices Hub}.</p>
 */
public class NetworkOpsWindowView extends BorderPane {

    /** Network scanning and Zero-Trust approval service. */
    private final NetworkScannerService scannerService;
    /** Optional passive mDNS/SSDP network listener service. */
    private final PassiveNetworkListenerService passiveListener;
    /** Optional callback notifying the Smart Home &amp; Devices Hub to refresh after a LAN scan or approval. */
    private final Runnable onHubRefreshRequested;

    /** Status pill displaying Zero-Trust approval state for the active subnet. */
    private final Label networkStatusLabel = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.ui.detecting_network", "Detecting network..."));
    /** Action button approving the current LAN subnet under Zero-Trust policy. */
    private final Button approveBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.ui.approve_current_network", "✅ Approve Current Network"));
    /** Action button triggering a full LAN device scan and topology refresh. */
    private final Button scanBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.ui.scan_lan", "🔍 Scan LAN"));
    /** Interactive 2D LAN topology graph canvas. */
    private final NetworkTopologyGraphView topologyView;

    /**
     * Constructs a {@code NetworkOpsWindowView} without a Hub refresh callback.
     *
     * @param scannerService  network scanning service
     * @param passiveListener optional passive network listener
     */
    public NetworkOpsWindowView(NetworkScannerService scannerService,
                                PassiveNetworkListenerService passiveListener) {
        this(scannerService, passiveListener, null);
    }

    /**
     * Constructs a themed {@code NetworkOpsWindowView}.
     *
     * @param scannerService        network scanning service
     * @param passiveListener       optional passive network listener
     * @param onHubRefreshRequested optional callback to refresh Smart Home &amp; Devices Hub cards
     */
    public NetworkOpsWindowView(NetworkScannerService scannerService,
                                PassiveNetworkListenerService passiveListener,
                                Runnable onHubRefreshRequested) {
        this.scannerService = scannerService;
        this.passiveListener = passiveListener;
        this.onHubRefreshRequested = onHubRefreshRequested;
        this.topologyView = new NetworkTopologyGraphView();

        getStyleClass().add("settings-tab-content");
        setStyle("-fx-background-color: -window-bg;");
        setPadding(new Insets(12));
        setTop(buildToolbar());

        // Wrap topology graph in a themed card container
        VBox topoCard = new VBox(topologyView);
        VBox.setVgrow(topologyView, Priority.ALWAYS);
        topoCard.setStyle("-fx-background-color: -input-bg; -fx-border-color: -window-border; "
                + "-fx-border-width: 1px; -fx-border-radius: 10px; -fx-background-radius: 10px; -fx-padding: 6px;");
        setCenter(topoCard);

        refreshCurrentNetwork();
    }

    /**
     * Builds the themed NOC top toolbar with title, Zero-Trust status pill, Approve button, and Scan LAN button.
     *
     * @return styled {@link HBox} toolbar
     */
    private HBox buildToolbar() {
        HBox bar = new HBox(10);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(10, 14, 10, 14));
        bar.setStyle("-fx-background-color: -header-bg; -fx-border-color: -window-border; "
                + "-fx-border-width: 1px; -fx-border-radius: 10px; -fx-background-radius: 10px;");
        BorderPane.setMargin(bar, new Insets(0, 0, 12, 0));

        Label title = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.ui.network_operations_center", "🌐 Network Operations Center"));
        title.setStyle("-fx-font-size: 15px; -fx-font-weight: bold; -fx-text-fill: -title-color;");

        networkStatusLabel.setStyle("-fx-font-size: 11.5px; -fx-font-weight: bold; -fx-text-fill: -text-muted; "
                + "-fx-background-color: -input-bg; -fx-border-color: -input-border; "
                + "-fx-border-radius: 12px; -fx-background-radius: 12px; -fx-padding: 3 10;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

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
            if (onHubRefreshRequested != null) {
                onHubRefreshRequested.run();
            }
        }));

        scanBtn.getStyleClass().add("settings-btn");
        scanBtn.setStyle("-fx-background-color: -accent-color; -fx-text-fill: #ffffff; -fx-font-weight: bold; "
                + "-fx-background-radius: 6px; -fx-font-size: 11.5px; -fx-padding: 6 14; -fx-cursor: hand;");
        scanBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.tooltip.scan_the_local_network_for_connected", "Scan the local network for connected devices and update topology")));
        scanBtn.setOnAction(e -> {
            scanBtn.setDisable(true);
            scanBtn.setText("⏳ Scanning...");
            Thread.ofVirtual().name("noc-scan-lan").start(() -> {
                try {
                    List<NetworkScannerService.Device> devices = scannerService.scanDevices();
                    NetworkScannerService.CurrentNetwork net = scannerService.detectCurrentNetwork();
                    String localIp = net != null ? net.localIp() : "localhost";
                    String gwIp = net != null ? net.gatewayIp() : "";
                    Platform.runLater(() -> {
                        topologyView.updateTopology(localIp, gwIp, List.of(), devices);
                        scanBtn.setText("🔍 Scan LAN (" + devices.size() + ")");
                        scanBtn.setDisable(false);
                    });
                    if (onHubRefreshRequested != null) {
                        onHubRefreshRequested.run();
                    }
                } catch (Exception ex) {
                    Platform.runLater(() -> {
                        scanBtn.setText("🔍 Scan LAN");
                        scanBtn.setDisable(false);
                    });
                }
            });
        });

        bar.getChildren().addAll(title, networkStatusLabel, spacer, approveBtn, scanBtn);
        return bar;
    }

    /**
     * Queries the current LAN interface and Zero-Trust approval status asynchronously and updates the status pill.
     */
    private void refreshCurrentNetwork() {
        Thread.ofVirtual().name("noc-detect-net").start(() -> {
            NetworkScannerService.CurrentNetwork net = scannerService.detectCurrentNetwork();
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
}
