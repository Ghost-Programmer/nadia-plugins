package com.nadia.plugin.network.ui;

import com.nadia.plugin.network.service.NetworkScannerService;
import com.nadia.plugin.network.service.PassiveNetworkListenerService;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.List;

/**
 * Interactive Network Operations Center (NOC) JavaFX workspace view featuring
 * Zero-Trust network approval, 2D LAN topology graph, and 2D network printer telemetry.
 */
public class NetworkOpsWindowView extends BorderPane {

    private final NetworkScannerService scannerService;
    private final PassiveNetworkListenerService passiveListener;
    private final Label networkStatusLabel = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.ui.detecting_network", "Detecting network..."));
    private final Button approveBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.ui.approve_current_network", "✅ Approve Current Network"));
    private final Button scanBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.ui.scan_lan", "🔍 Scan LAN"));
    private final NetworkTopologyGraphView topologyView;
    private final VBox printerPanel = new VBox(8);

    public NetworkOpsWindowView(NetworkScannerService scannerService,
                                PassiveNetworkListenerService passiveListener) {
        this.scannerService = scannerService;
        this.passiveListener = passiveListener;
        this.topologyView = new NetworkTopologyGraphView();
        this.printerPanel.setPadding(new Insets(10));

        setPadding(new Insets(10));
        setTop(buildToolbar());

        TabPane tabs = new TabPane();
        Tab topoTab = new Tab(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.ui.lan_topology", "🗺️ LAN Topology"), topologyView);
        topoTab.setClosable(false);

        ScrollPane printerScroll = new ScrollPane(printerPanel);
        printerScroll.setFitToWidth(true);
        Tab printerTab = new Tab(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.ui.2d_network_printers", "🖨️ 2D Network Printers"), printerScroll);
        printerTab.setClosable(false);

        tabs.getTabs().addAll(topoTab, printerTab);
        setCenter(tabs);

        refreshCurrentNetwork();
    }

    private HBox buildToolbar() {
        HBox bar = new HBox(10);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(0, 0, 10, 0));

        Label title = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.ui.network_operations_center", "🌐 Network Operations Center"));
        title.setStyle("-fx-font-size: 14px; -fx-font-weight: bold;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        approveBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.tooltip.approve_the_current_network_for_trusted", "Approve the current network for trusted LAN discovery and device control")));
        approveBtn.setOnAction(e -> Thread.ofVirtual().start(() -> {
            NetworkScannerService.CurrentNetwork cur = scannerService.detectCurrentNetwork();
            if (cur != null && cur.isConnected()) {
                scannerService.approveNetwork(cur.subnetPrefix(), cur.gatewayIp(), cur.gatewayMac(),
                        "Home/Office LAN", "Operator", "Approved via NOC UI");
            }
            refreshCurrentNetwork();
        }));

        scanBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.tooltip.scan_the_local_network_for_connected", "Scan the local network for connected devices and update topology")));
        scanBtn.setOnAction(e -> {
            scanBtn.setDisable(true);
            scanBtn.setText("Scanning...");
            Thread.ofVirtual().start(() -> {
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

    private void refreshCurrentNetwork() {
        Thread.ofVirtual().start(() -> {
            NetworkScannerService.CurrentNetwork net = scannerService.detectCurrentNetwork();
            Platform.runLater(() -> {
                if (net == null || !net.isConnected()) {
                    networkStatusLabel.setText("⚪ Disconnected");
                    approveBtn.setDisable(true);
                } else if (net.isApproved()) {
                    networkStatusLabel.setText("🟢 Approved: " + net.subnetPrefix() + " (GW " + net.gatewayIp() + ")");
                    approveBtn.setDisable(true);
                } else {
                    networkStatusLabel.setText("🟡 Unapproved: " + net.subnetPrefix());
                    approveBtn.setDisable(false);
                }
            });
        });
    }
}
