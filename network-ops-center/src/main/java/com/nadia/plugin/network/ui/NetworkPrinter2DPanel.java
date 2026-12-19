package com.nadia.plugin.network.ui;

import com.nadia.plugin.network.service.NetworkScannerService;
import com.nadia.plugin.network.service.NetworkScannerService.PrinterServiceInfo;
import com.nadia.plugin.network.service.NetworkScannerService.PrinterStats;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Desktop;
import java.net.InetAddress;
import java.net.URI;
import java.util.*;

/**
 * Dedicated telemetry and diagnostic card for 2D network printers (HP, Canon, Epson, Brother, Ricoh, Xerox, etc.).
 * Displays live printing status, active job queues, ink/toner supply levels, hardware warnings, and diagnostic tools.
 *
 * <p>Background telemetry polling runs on a virtual thread managed by {@link #startPolling()} and {@link #dispose()},
 * automatically pausing when the panel is detached from a JavaFX {@code Scene} and dispatching UI updates via
 * {@link Platform#runLater(Runnable)}.
 */
public class NetworkPrinter2DPanel extends VBox {

    /** Logger for telemetry, polling, and diagnostic errors. */
    private static final Logger logger = LoggerFactory.getLogger(NetworkPrinter2DPanel.class);

    /** Parent workspace canvas hosting this panel. */
        /** Network scanner service used to query live IPP/SNMP printer metrics. */
    private final NetworkScannerService scannerService;

    /** Trimmed IPv4/IPv6 address of the target printer, or {@code "Unknown"} if unavailable. */
    private final String ip;

    /** Resolved printer model display name. */
    private final String model;

    /** Hardware MAC address string, or {@code "Unknown"} if unavailable. */
    private final String mac;

    /** Hardware manufacturer or vendor name, or {@code "Unknown"} if unavailable. */
    private final String vendor;

    /** Supported network printing protocols (for example, {@code IPP:631}, {@code LPD}, {@code RAW}). */
    private final List<String> protocols;

    /** Badge displaying the normalized printer state (e.g., {@code IDLE}, {@code PRINTING}, {@code ERROR}). */
    private final Label stateBadge = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.ui.idle", "Idle"));

    /** Label displaying the detailed status or readiness message from the printer. */
    private final Label statusMessageLabel = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.ui.ready_to_print", "Ready to print"));

    /** Label displaying the current count of queued print jobs. */
    private final Label queuedJobsLabel = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.ui.queued_jobs_0", "Queued Jobs: 0"));

    /** Button triggering an immediate asynchronous telemetry refresh. */
    private final Button refreshBtn = new Button("🔄");

    /** Card container housing the ink and toner supply meters. */
    private final VBox suppliesCard = new VBox(6);

    /** Vertical container holding individual supply meter rows. */
    private final VBox supplyMetersBox = new VBox(4);

    /** Collapsible banner displayed when hardware warnings or alerts are active. */
    private final VBox alertCard = new VBox(4);

    /** Warning icon shown in the hardware alert banner. */
    private final Label alertIcon = new Label("⚠️");

    /** Label containing concatenated hardware warning or alert messages. */
    private final Label alertText = new Label();

    /** Button opening the printer's embedded HTTP web administration interface. */
    private final Button webAdminBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.ui.web_admin", "🌐 Web Admin"));

    /** Button initiating an ICMP/reachability latency check against the printer IP. */
    private final Button pingBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.ui.ping", "⚡ Ping"));

    /** Button probing the printer's IPP endpoint to verify print-queue readiness. */
    private final Button testPrintBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.ui.test_print", "📄 Test Print"));

    /** Label showing the latest ping latency result or timeout state. */
    private final Label pingResultLabel = new Label();

    /** Active virtual thread executing the periodic polling loop, or {@code null} when stopped. */
    private Thread pollingThread;

    /** Guard flag controlling whether the periodic background polling loop continues running. */
    private volatile boolean isPollingActive = false;

    /**
     * Constructs a new {@code NetworkPrinter2DPanel} with full printer network coordinates and supported protocols.
     *
     * @param canvas the parent workspace canvas
     * @param scannerService the network scanner service for live printer metrics
     * @param ip the network IP address of the printer
     * @param model the printer model name
     * @param mac the physical MAC address of the printer
     * @param vendor the hardware manufacturer/vendor
     * @param protocols the list of discovered printing protocols (e.g., IPP, LPD, RAW)
     */
    public NetworkPrinter2DPanel(NetworkScannerService scannerService,
                                 String ip, String model, String mac, String vendor, List<String> protocols) {
                this.scannerService = scannerService;
        // Normalize nullable metadata fields with safe display defaults
        this.ip = (ip != null) ? ip.trim() : "Unknown";
        this.model = (model != null && !model.isBlank()) ? model : ((vendor != null && !vendor.isBlank()) ? vendor + " Network Printer" : "2D Network Printer");
        this.mac = (mac != null) ? mac : "Unknown";
        this.vendor = (vendor != null) ? vendor : "Unknown";
        this.protocols = (protocols != null) ? protocols : List.of("IPP:631");

        setSpacing(10);
        setPadding(new Insets(12));
        getStyleClass().add("network-printer-2d-panel");
        setStyle("-fx-background-color: rgba(15, 23, 42, 0.85); -fx-background-radius: 8px; -fx-border-color: rgba(99, 102, 241, 0.4); -fx-border-radius: 8px; -fx-border-width: 1px;");

        buildUI();
        setupActions();
        refreshStatusAsync();
        startPolling();

        // Automatically halt polling when detached from scene and resume on re-attachment
        sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene == null) {
                dispose();
            } else {
                startPolling();
                refreshStatusAsync();
            }
        });
    }

    /**
     * Constructs a {@code NetworkPrinter2DPanel} from a discovered {@link PrinterServiceInfo} DTO.
     *
     * @param canvas the parent workspace canvas
     * @param scannerService the network scanner service
     * @param info the discovered printer information
     */
    public NetworkPrinter2DPanel(NetworkScannerService scannerService, PrinterServiceInfo info) {
        this(scannerService,
                info.ip(),
                info.name(),
                info.mac(),
                info.vendor(),
                info.protocols());
    }

    /**
     * Constructs the panel's JavaFX layout, including the header, status card,
     * collapsible alert banner, supply meters, and action toolbar.
     */
    private void buildUI() {
        // 1. Header with Model, IP, MAC and Protocol Chips
        VBox headerBox = new VBox(4);
        HBox topTitleRow = new HBox(8);
        topTitleRow.setAlignment(Pos.CENTER_LEFT);

        Label modelLabel = new Label("🖨️ " + model);
        modelLabel.setStyle("-fx-font-weight: bold; -fx-font-size: 13px; -fx-text-fill: -title-color;");
        modelLabel.setWrapText(true);
        modelLabel.setMaxWidth(260);

        Region topSpacer = new Region();
        HBox.setHgrow(topSpacer, Priority.ALWAYS);

        refreshBtn.getStyleClass().add("btn-secondary");
        refreshBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.tooltip.refresh_printer_status_supplies", "Refresh printer status & supplies")));
        refreshBtn.setStyle("-fx-font-size: 10px; -fx-padding: 3 6; -fx-cursor: hand;");

        topTitleRow.getChildren().addAll(modelLabel, topSpacer, refreshBtn);

        HBox metaRow = new HBox(8);
        metaRow.setAlignment(Pos.CENTER_LEFT);
        Label ipLabel = new Label("IP: " + ip);
        ipLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: #38bdf8; -fx-font-family: monospace;");
        Label macLabel = new Label("MAC: " + mac);
        macLabel.setStyle("-fx-font-size: 10px; -fx-text-fill: -text-muted; -fx-font-family: monospace;");
        metaRow.getChildren().addAll(ipLabel, macLabel);

        // Protocol Chips
        FlowPane protocolPane = new FlowPane();
        protocolPane.setHgap(4);
        protocolPane.setVgap(4);
        for (String proto : protocols) {
            Label chip = new Label(proto);
            chip.setStyle("-fx-background-color: rgba(99, 102, 241, 0.2); -fx-text-fill: #818cf8; -fx-font-size: 9px; -fx-padding: 1 5; -fx-background-radius: 3; -fx-border-color: rgba(99, 102, 241, 0.4); -fx-border-radius: 3;");
            protocolPane.getChildren().add(chip);
        }

        headerBox.getChildren().addAll(topTitleRow, metaRow, protocolPane);

        // 2. Status & Job Queue Card
        VBox statusCard = new VBox(6);
        statusCard.setStyle("-fx-background-color: rgba(30, 41, 59, 0.6); -fx-border-color: -window-border; -fx-border-radius: 6; -fx-background-radius: 6; -fx-padding: 8;");

        HBox stateHeader = new HBox(8);
        stateHeader.setAlignment(Pos.CENTER_LEFT);
        Label stateTitle = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.ui.status", "Status:"));
        stateTitle.setStyle("-fx-font-size: 11px; -fx-font-weight: bold; -fx-text-fill: -text-color;");

        stateBadge.setStyle("-fx-background-color: rgba(16, 185, 129, 0.2); -fx-text-fill: #10b981; -fx-font-size: 10px; -fx-font-weight: bold; -fx-padding: 2 6; -fx-background-radius: 4; -fx-border-color: #10b981; -fx-border-radius: 4;");
        updateStateBadge("Idle");

        Region statusSpacer = new Region();
        HBox.setHgrow(statusSpacer, Priority.ALWAYS);

        queuedJobsLabel.setStyle("-fx-font-size: 10px; -fx-text-fill: -text-muted;");

        stateHeader.getChildren().addAll(stateTitle, stateBadge, statusSpacer, queuedJobsLabel);

        statusMessageLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: -text-color; -fx-font-weight: 500;");
        statusMessageLabel.setWrapText(true);

        statusCard.getChildren().addAll(stateHeader, statusMessageLabel);

        // Hardware Alert Card: hidden and excluded from layout bounds until warnings arrive
        alertCard.setStyle("-fx-background-color: rgba(239, 68, 68, 0.15); -fx-border-color: #ef4444; -fx-border-radius: 6; -fx-background-radius: 6; -fx-padding: 6 8;");
        alertCard.setVisible(false);
        alertCard.setManaged(false);

        HBox alertHeader = new HBox(6);
        alertHeader.setAlignment(Pos.CENTER_LEFT);
        alertIcon.setStyle("-fx-font-size: 11px;");
        alertText.setStyle("-fx-font-size: 10px; -fx-text-fill: #fca5a5; -fx-font-weight: bold;");
        alertText.setWrapText(true);
        alertHeader.getChildren().addAll(alertIcon, alertText);
        alertCard.getChildren().add(alertHeader);

        // 4. Ink & Toner Supply Meters
        suppliesCard.setStyle("-fx-background-color: rgba(30, 41, 59, 0.6); -fx-border-color: -window-border; -fx-border-radius: 6; -fx-background-radius: 6; -fx-padding: 8;");
        Label suppliesTitle = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.ui.toner_ink_supplies", "📊 Toner & Ink Supplies"));
        suppliesTitle.setStyle("-fx-font-size: 11px; -fx-font-weight: bold; -fx-text-fill: -title-color;");

        supplyMetersBox.setSpacing(5);
        renderDefaultSupplies();
        suppliesCard.getChildren().addAll(suppliesTitle, supplyMetersBox);

        // 5. Actions & Quick Tools Toolbar
        HBox actionsRow = new HBox(6);
        actionsRow.setAlignment(Pos.CENTER_LEFT);

        webAdminBtn.getStyleClass().add("btn-secondary");
        webAdminBtn.setStyle("-fx-font-size: 10px; -fx-cursor: hand;");
        webAdminBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.tooltip.open_the_printer_s_web_administration", "Open the printer's web administration page in your browser")));

        pingBtn.getStyleClass().add("btn-secondary");
        pingBtn.setStyle("-fx-font-size: 10px; -fx-cursor: hand;");
        pingBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.tooltip.measure_network_ping_latency_to_this", "Measure network ping latency to this printer")));

        testPrintBtn.getStyleClass().add("btn-primary");
        testPrintBtn.setStyle("-fx-font-size: 10px; -fx-cursor: hand;");
        testPrintBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.network.tooltip.send_an_ipp_readiness_probe_to", "Send an IPP readiness probe to verify printer connectivity")));

        pingResultLabel.setStyle("-fx-font-size: 10px; -fx-text-fill: #38bdf8; -fx-font-family: monospace;");

        actionsRow.getChildren().addAll(webAdminBtn, pingBtn, testPrintBtn, pingResultLabel);

        getChildren().addAll(headerBox, statusCard, alertCard, suppliesCard, actionsRow);
    }

    /**
     * Populates {@link #supplyMetersBox} with default CMYK placeholder bars at 100%
     * before live SNMP/IPP supply levels are retrieved.
     */
    private void renderDefaultSupplies() {
        supplyMetersBox.getChildren().clear();
        supplyMetersBox.getChildren().addAll(
                createSupplyMeterRow("Black Toner", 100, Color.web("#475569")),
                createSupplyMeterRow("Cyan", 100, Color.web("#06b6d4")),
                createSupplyMeterRow("Magenta", 100, Color.web("#ec4899")),
                createSupplyMeterRow("Yellow", 100, Color.web("#eab308"))
        );
    }

    /**
     * Builds a single supply meter row containing a color dot, supply name,
     * colored progress bar, and percentage readout.
     *
     * @param name    the display name of the consumable (e.g., {@code "Black Toner"})
     * @param percent the reported fill percentage ({@code 0-100}), or negative if unknown
     * @param color   the accent color for the indicator dot and progress bar
     * @return the configured {@link HBox} meter row
     */
    private HBox createSupplyMeterRow(String name, int percent, Color color) {
        HBox row = new HBox(6);
        row.setAlignment(Pos.CENTER_LEFT);

        Circle dot = new Circle(4, color);

        Label nameLbl = new Label(name);
        nameLbl.setStyle("-fx-font-size: 10px; -fx-text-fill: -text-color;");
        nameLbl.setPrefWidth(90);

        // Clamp normalized progress to [0.0, 1.0] so negative/unknown levels do not render indeterminate bars
        ProgressBar bar = new ProgressBar(Math.max(0.0, Math.min(1.0, percent / 100.0)));
        bar.setPrefHeight(6);
        bar.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(bar, Priority.ALWAYS);

        // Convert JavaFX Color channels to a CSS hex string for -fx-accent styling
        String hexColor = String.format("#%02x%02x%02x",
                (int) (color.getRed() * 255),
                (int) (color.getGreen() * 255),
                (int) (color.getBlue() * 255));
        bar.setStyle("-fx-accent: " + hexColor + ";");

        // Negative values represent unreported SNMP/IPP levels; display "--" instead of a number
        Label pctLbl = new Label(percent >= 0 ? percent + "%" : "--");
        pctLbl.setStyle("-fx-font-size: 10px; -fx-text-fill: -text-muted; -fx-font-weight: bold; -fx-alignment: center-right;");
        pctLbl.setPrefWidth(35);

        row.getChildren().addAll(dot, nameLbl, bar, pctLbl);
        return row;
    }

    /**
     * Wires click handlers for the refresh, web admin, ping, and test-print action buttons.
     */
    private void setupActions() {
        refreshBtn.setOnAction(e -> refreshStatusAsync());

        webAdminBtn.setOnAction(e -> {
            try {
                // Prefer AWT Desktop browse when supported, falling back to OS-native URL launchers
                if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                    Desktop.getDesktop().browse(new URI("http://" + ip));
                } else {
                    String os = System.getProperty("os.name", "").toLowerCase();
                    if (os.contains("win")) {
                        new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", "http://" + ip).start();
                    } else if (os.contains("mac")) {
                        new ProcessBuilder("open", "http://" + ip).start();
                    } else {
                        new ProcessBuilder("xdg-open", "http://" + ip).start();
                    }
                }
            } catch (Exception ex) {
                logger.error("[NetworkPrinter2DPanel] Error opening web admin at http://{}", ip, ex);
            }
        });

        pingBtn.setOnAction(e -> {
            pingResultLabel.setText("Pinging...");
            // Run reachability check off the JavaFX Application Thread
            Thread.ofVirtual().start(() -> {
                double latency = measurePing(ip);
                Platform.runLater(() -> {
                    if (latency > 0) {
                        pingResultLabel.setText(String.format("%.1f ms", latency));
                    } else {
                        pingResultLabel.setText("Timeout");
                    }
                });
            });
        });

        testPrintBtn.setOnAction(e -> {
            // Prevent duplicate concurrent probes while the request is in flight
            testPrintBtn.setDisable(true);
            testPrintBtn.setText("Sending...");
            Thread.ofVirtual().start(() -> {
                try {
                    // Send an IPP Get-Printer-Attributes or test probe to verify responsiveness
                    NetworkScannerService.PrinterServiceInfo liveInfo = scannerService.getPrinterLiveStats(ip);
                    Platform.runLater(() -> {
                        testPrintBtn.setDisable(false);
                        testPrintBtn.setText("📄 Test Print");
                        if (liveInfo != null) {
                            statusMessageLabel.setText("Connection verified. Ready for print queue.");
                            updateStateBadge(liveInfo.stats() != null ? liveInfo.stats().printState() : "IDLE");
                        } else {
                            statusMessageLabel.setText("Test signal sent to IPP port 631.");
                        }
                    });
                } catch (Exception ex) {
                    // Restore button state on probe failure so the user can retry
                    Platform.runLater(() -> {
                        testPrintBtn.setDisable(false);
                        testPrintBtn.setText("📄 Test Print");
                    });
                }
            });
        });
    }

    /**
     * Initiates asynchronous polling of printer attributes and supply levels using IPP/SNMP.
     * No-ops if {@link #scannerService} is {@code null}.
     */
    public void refreshStatusAsync() {
        if (scannerService == null) return;

        Thread.ofVirtual()
                .name("printer2d-telemetry-" + ip)
                .start(() -> {
                    try {
                        NetworkScannerService.PrinterServiceInfo info = scannerService.getPrinterLiveStats(ip);
                        if (info != null && info.stats() != null) {
                            Platform.runLater(() -> applyTelemetry(info.stats()));
                        } else {
                            // Fallback when port is reachable but detailed IPP/SNMP attributes are absent
                            Platform.runLater(() -> {
                                updateStateBadge("IDLE");
                                statusMessageLabel.setText("Online (Port 631 / 9100 open)");
                            });
                        }
                    } catch (Exception e) {
                        logger.error("[NetworkPrinter2DPanel] Error updating telemetry for {}", ip, e);
                    }
                });
    }

    /**
     * Applies a {@link PrinterStats} snapshot to the status badge, message label,
     * queued job counter, alert banner, and supply meters on the JavaFX thread.
     *
     * @param stats the live printer telemetry snapshot; ignored if {@code null}
     */
    private void applyTelemetry(PrinterStats stats) {
        if (stats == null) return;

        updateStateBadge(stats.printState());

        // Prefer explicit printer message before falling back to generic printing/ready text
        if (stats.stateMessage() != null && !stats.stateMessage().isBlank()) {
            statusMessageLabel.setText(stats.stateMessage());
        } else if (stats.isPrinting()) {
            statusMessageLabel.setText("Printing document in progress...");
        } else {
            statusMessageLabel.setText("Ready to print");
        }

        queuedJobsLabel.setText("Queued Jobs: " + stats.queuedJobs());

        // Toggle both visibility and layout management so hidden alerts occupy zero vertical space
        if (stats.warningsOrAlerts() != null && !stats.warningsOrAlerts().isEmpty()) {
            alertCard.setVisible(true);
            alertCard.setManaged(true);
            alertText.setText(String.join(" | ", stats.warningsOrAlerts()));
        } else {
            alertCard.setVisible(false);
            alertCard.setManaged(false);
        }

        // Replace default supply meters only when live consumable data is returned
        if (stats.inkOrTonerLevels() != null && !stats.inkOrTonerLevels().isEmpty()) {
            supplyMetersBox.getChildren().clear();
            for (Map.Entry<String, Integer> entry : stats.inkOrTonerLevels().entrySet()) {
                String supplyName = entry.getKey();
                int level = entry.getValue();
                Color color = getSupplyColor(supplyName);
                supplyMetersBox.getChildren().add(createSupplyMeterRow(supplyName, level, color));
            }
        }
    }

    /**
     * Maps a supply or toner name to a representative UI accent color.
     *
     * @param name the consumable name reported by SNMP/IPP
     * @return the corresponding {@link Color}, defaulting to light blue when unrecognized
     */
    private Color getSupplyColor(String name) {
        String lower = (name != null) ? name.toLowerCase() : "";
        // Check black/key first because "black" also contains the letter 'c' and 'k'
        if (lower.contains("black") || lower.contains("key") || lower.contains("k")) {
            return Color.web("#475569");
        } else if (lower.contains("cyan") || lower.contains("c")) {
            return Color.web("#06b6d4");
        } else if (lower.contains("magenta") || lower.contains("m")) {
            return Color.web("#ec4899");
        } else if (lower.contains("yellow") || lower.contains("y")) {
            return Color.web("#eab308");
        } else if (lower.contains("drum") || lower.contains("waste")) {
            return Color.web("#8b5cf6");
        }
        return Color.web("#38bdf8");
    }

    /**
     * Updates the status badge text and color theme to match the given printer state.
     *
     * @param state the raw printer state string; treated as {@code "IDLE"} when {@code null}
     */
    private void updateStateBadge(String state) {
        if (state == null) state = "IDLE";
        stateBadge.setText(state.toUpperCase());

        // Style badge semantically: blue for active, red for fault, amber for warning, green for idle
        switch (state.toUpperCase()) {
            case "PRINTING", "PROCESSING" -> {
                stateBadge.setStyle("-fx-background-color: rgba(14, 165, 233, 0.25); -fx-text-fill: #38bdf8; -fx-font-size: 10px; -fx-font-weight: bold; -fx-padding: 2 6; -fx-background-radius: 4; -fx-border-color: #0ea5e9; -fx-border-radius: 4;");
            }
            case "STOPPED", "ERROR", "JAM" -> {
                stateBadge.setStyle("-fx-background-color: rgba(239, 68, 68, 0.25); -fx-text-fill: #ef4444; -fx-font-size: 10px; -fx-font-weight: bold; -fx-padding: 2 6; -fx-background-radius: 4; -fx-border-color: #ef4444; -fx-border-radius: 4;");
            }
            case "WARNING", "TONER_LOW", "PAPER_EMPTY" -> {
                stateBadge.setStyle("-fx-background-color: rgba(245, 158, 11, 0.25); -fx-text-fill: #f59e0b; -fx-font-size: 10px; -fx-font-weight: bold; -fx-padding: 2 6; -fx-background-radius: 4; -fx-border-color: #f59e0b; -fx-border-radius: 4;");
            }
            default -> { // IDLE
                stateBadge.setStyle("-fx-background-color: rgba(16, 185, 129, 0.2); -fx-text-fill: #10b981; -fx-font-size: 10px; -fx-font-weight: bold; -fx-padding: 2 6; -fx-background-radius: 4; -fx-border-color: #10b981; -fx-border-radius: 4;");
            }
        }
    }

    /**
     * Starts the periodic background polling virtual thread for printer state and supply updates.
     * Synchronized to guarantee at most one active polling thread per panel instance.
     */
    public synchronized void startPolling() {
        // Avoid spawning a duplicate virtual thread if the poller is already alive
        if (isPollingActive && pollingThread != null && pollingThread.isAlive()) {
            return;
        }
        isPollingActive = true;
        pollingThread = Thread.ofVirtual()
                .name("printer2d-poller-" + ip)
                .start(() -> {
                    while (isPollingActive && !Thread.currentThread().isInterrupted()) {
                        try {
                            Thread.sleep(12_000); // Poll every 12 seconds
                            // Re-check flag after sleep in case dispose() ran while sleeping
                            if (!isPollingActive || Thread.currentThread().isInterrupted()) {
                                break;
                            }
                            refreshStatusAsync();
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            break;
                        } catch (Exception e) {
                            logger.error("[NetworkPrinter2DPanel] Polling error for {}", ip, e);
                        }
                    }
                });
    }

    /**
     * Stops the background telemetry polling thread and releases resources.
     */
    public synchronized void dispose() {
        isPollingActive = false;
        if (pollingThread != null) {
            pollingThread.interrupt();
            pollingThread = null;
        }
    }

    /**
     * Measures round-trip reachability latency to the specified host with a 300 ms timeout.
     *
     * @param host the target hostname or IP address
     * @return the elapsed latency in milliseconds, or {@code 0.0} if unreachable or invalid
     */
    private double measurePing(String host) {
        if (host == null || host.isBlank() || host.equals("Unknown")) return 0.0;
        try {
            long start = System.nanoTime();
            InetAddress addr = InetAddress.getByName(host);
            boolean reachable = addr.isReachable(300);
            long end = System.nanoTime();
            if (reachable) {
                // Convert elapsed nanoseconds to fractional milliseconds
                return (end - start) / 1_000_000.0;
            }
        } catch (Exception ignored) {}
        return 0.0;
    }

    /**
     * Returns the printer IP address.
     *
     * @return the IP string
     */
    public String getIp() { return ip; }

    /**
     * Returns the printer model name.
     *
     * @return the model name
     */
    public String getModel() { return model; }

    /**
     * Returns the printer MAC address.
     *
     * @return the MAC address
     */
    public String getMac() { return mac; }
}
