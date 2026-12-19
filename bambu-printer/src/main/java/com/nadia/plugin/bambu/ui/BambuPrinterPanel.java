package com.nadia.plugin.bambu.ui;

import com.nadia.plugin.bambu.model.BambuPrinterEntity;
import com.nadia.plugin.bambu.service.BambuService;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Sidebar panel displaying complete real-time status and controls for an online Bambu 3D printer.
 * <p>
 * Displays AMS multi-color filament slots, layer progress, chamber climate, fan speeds,
 * live TLS camera stream viewport launcher, and HMS error alert diagnostics.
 * </p>
 * <p>
 * Lifecycle &amp; Threading: Telemetry polling runs on a virtual thread every 10 seconds while
 * attached to a JavaFX {@link javafx.scene.Scene}, automatically pausing on detach and resuming
 * on re-attach. Network actions and telemetry queries execute on virtual threads and marshal UI
 * updates back onto the JavaFX Application Thread via {@link Platform#runLater(Runnable)}.
 * </p>
 */
public class BambuPrinterPanel extends VBox {

    /** SLF4J logger for printer panel telemetry and user actions. */
    private static final Logger logger = LoggerFactory.getLogger(BambuPrinterPanel.class);

    /** Parent workspace canvas used to host dockable live camera windows. */
        /** Backend service coordinating Bambu printer communication and diagnostics. */
    private final BambuService bambuService;
    /** IPv4 address or hostname of the target Bambu printer. */
    private final String ip;
    /** Human-readable model identifier of the printer (e.g., X1C, P1S). */
    private final String model;
    /** Unique hardware serial number of the printer. */
    private final String serial;

    /** Pill badge showing the printer's normalized operational state. */
    private final Label stateBadge = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.idle", "Idle"));
    /** Label showing the currently loaded or printing G-code filename. */
    private final Label fileLabel = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.standard_model_gcode", "📄 standard_model.gcode"));
    /** Progress bar reflecting print completion from {@code 0.0} to {@code 1.0}. */
    private final ProgressBar progressBar = new ProgressBar(0);
    /** Percentage text readout accompanying {@link #progressBar}. */
    private final Label progressText = new Label("0.0%");
    /** Compact layer counter readout ({@code L: current/total}). */
    private final Label layerLabel = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.layer_0_0", "Layer: 0/0"));
    /** Estimated time remaining or completion status label. */
    private final Label etaText = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.eta", "ETA: --"));

    /** Collapsible alert banner displayed when active HMS hardware errors exist. */
    private final VBox hmsAlertCard = new VBox(3);
    /** Label showing the HMS error severity and diagnostic code. */
    private final Label hmsCodeLabel = new Label();
    /** Wrapped human-readable description of the active HMS error. */
    private final Label hmsDescLabel = new Label();
    /** Badge indicating whether specialist AI diagnosis is pending or available to view. */
    private final Label hmsStaffBadge = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.dispatched_to_3d_printer_specialist", "🤖 Dispatched to 3D Printer Specialist"));

    /** Container card holding the AMS filament hub header and tray chips. */
    private final VBox amsCard = new VBox(4);
    /** Title label displaying AMS status and chamber humidity classification. */
    private final Label amsTitle = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.ams_4_color_hub", "🧵 AMS 4-Color Hub"));
    /** Horizontal row of filament tray chips populated dynamically from telemetry. */
    private final HBox amsTraysBox = new HBox(4);

    /** Current and target nozzle temperature readout ({@code actual / target}). */
    private final Label nozzleTempLabel = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.0_c_0_c", "0°C / 0°C"));
    /** Current and target heated bed temperature readout ({@code actual / target}). */
    private final Label bedTempLabel = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.0_c_0_c", "0°C / 0°C"));
    /** Current enclosure chamber temperature readout. */
    private final Label chamberTempLabel = new Label("0°C");
    /** Active print speed profile label (e.g., Silent, Standard, Sport, Ludicrous). */
    private final Label speedModeLabel = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.standard", "Standard"));
    /** Formatted part, auxiliary, and chamber fan speed percentages. */
    private final Label fansLabel = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.p_0_a_0_c_0", "P: 0% | A: 0% | C: 0%"));
    /** Formatted elapsed or total print duration readout. */
    private final Label totalTimeLabel = new Label("0m");

    /** Action button to initiate a print job on the printer. */
    private final Button startBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.start", "▶ Start"));
    /** Action button to pause an actively printing job. */
    private final Button pauseBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.pause", "⏸ Pause"));
    /** Action button to resume a paused print job. */
    private final Button resumeBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.resume", "⏯ Resume"));
    /** Action button to abort and stop the active print job after confirmation. */
    private final Button stopBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.stop", "⏹ Stop"));
    /** Manual telemetry refresh button that bypasses offline backoff. */
    private final Button refreshBtn = new Button("🔄");
    /** Button that opens or focuses the dockable live TLS camera viewport. */
    private final Button videoBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.live_camera_stream", "📹 Live Camera Stream"));
    /** Button that marks this printer as ignored in fleet monitoring. */
    private final Button ignoreBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.ignore", "🚫 Ignore"));

    /** Background virtual thread executing the 10-second telemetry polling loop. */
    private Thread pollingThread;
    /** Volatile flag controlling whether the polling loop should remain active. */
    private volatile boolean isPollingActive = false;
    /** Guard preventing overlapping non-forced telemetry refresh requests. */
    private final java.util.concurrent.atomic.AtomicBoolean isRefreshInProgress = new java.util.concurrent.atomic.AtomicBoolean(false);

    /**
     * Constructs a new {@code BambuPrinterPanel} control widget for the specified Bambu 3D printer.
     *
     * @param canvas the parent workspace canvas
     * @param bambuService the service used to query and control the printer
     * @param ip the IPv4 address or hostname of the printer
     * @param model the model identifier of the printer
     * @param serial the serial number of the printer
     */
    public BambuPrinterPanel(BambuService bambuService, String ip, String model, String serial) {
                this.bambuService = bambuService;
        this.ip = ip;
        this.model = model != null ? model : "3D Printer";
        this.serial = serial != null ? serial : "Unknown";

        setSpacing(8);
        setPadding(new Insets(10, 8, 10, 8));
        getStyleClass().add("bambu-printer-panel");

        buildUI();
        setupActions();
        startPolling();

        // Ensure polling stops when detached from scene, and starts when attached
        sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene == null) {
                dispose();
            } else {
                startPolling();
            }
        });
    }

    /**
     * Constructs and initializes the panel's JavaFX node hierarchy, including the header,
     * collapsible HMS alert card, status/progress cards, AMS tray bar, telemetry grid,
     * and job/camera control buttons.
     */
    private void buildUI() {
        // 1. Header with Model, Ignore button & IP/Serial
        VBox headerBox = new VBox(2);

        HBox topRow = new HBox(6);
        topRow.setAlignment(Pos.CENTER_LEFT);

        Label modelLabel = new Label("🖨️ " + model);
        modelLabel.setStyle("-fx-font-weight: bold; -fx-font-size: 13px; -fx-text-fill: -title-color;");
        HBox.setHgrow(modelLabel, Priority.ALWAYS);

        Region headerSpacer = new Region();
        HBox.setHgrow(headerSpacer, Priority.ALWAYS);

        ignoreBtn.getStyleClass().addAll("bambu-action-btn", "btn-ignore");
        ignoreBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.tooltip.ignore_printer_hides_from_network_screen", "Ignore printer (hides from network screen and fleet monitoring)")));
        ignoreBtn.setStyle("-fx-font-size: 10px; -fx-padding: 2 6; -fx-cursor: hand; -fx-background-color: rgba(239, 68, 68, 0.2); -fx-text-fill: #ef4444; -fx-border-color: #ef4444; -fx-border-radius: 4; -fx-background-radius: 4;");

        topRow.getChildren().addAll(modelLabel, headerSpacer, ignoreBtn);

        HBox subHeader = new HBox(6);
        subHeader.setAlignment(Pos.CENTER_LEFT);
        Label ipLabel = new Label("IP: " + ip);
        ipLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: -text-muted;");
        // Truncate long serial numbers in the compact sidebar header to prevent wrapping
        Label serialLabel = new Label("SN: " + (serial.length() > 8 ? serial.substring(0, 8) + "..." : serial));
        serialLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: -text-muted;");
        subHeader.getChildren().addAll(ipLabel, serialLabel);

        headerBox.getChildren().addAll(topRow, subHeader);

        // 2. HMS Alert Card (Hidden by default, shown when active HMS errors exist)
        hmsAlertCard.setStyle("-fx-background-color: rgba(239, 68, 68, 0.15); -fx-border-color: #ef4444; -fx-border-radius: 6; -fx-background-radius: 6; -fx-padding: 6 8;");
        hmsAlertCard.setVisible(false);
        hmsAlertCard.setManaged(false);

        HBox hmsHeaderRow = new HBox(4);
        hmsHeaderRow.setAlignment(Pos.CENTER_LEFT);
        Label hmsIcon = new Label("⚠️");
        hmsIcon.setStyle("-fx-font-size: 11px;");
        hmsCodeLabel.setStyle("-fx-font-weight: bold; -fx-font-size: 11px; -fx-text-fill: #ef4444;");
        hmsHeaderRow.getChildren().addAll(hmsIcon, hmsCodeLabel);

        hmsDescLabel.setStyle("-fx-font-size: 10px; -fx-text-fill: -text-color;");
        hmsDescLabel.setWrapText(true);
        hmsDescLabel.setMaxWidth(230);

        hmsStaffBadge.setStyle("-fx-font-size: 9px; -fx-text-fill: #22c55e; -fx-font-weight: bold;");

        hmsAlertCard.getChildren().addAll(hmsHeaderRow, hmsDescLabel, hmsStaffBadge);

        // 3. Status Badge & Active File Card
        VBox statusCard = new VBox(6);
        statusCard.getStyleClass().add("bambu-status-card");
        statusCard.setStyle("-fx-background-color: -input-bg; -fx-border-color: -window-border; -fx-border-radius: 6; -fx-background-radius: 6; -fx-padding: 8;");

        HBox stateHeader = new HBox(6);
        stateHeader.setAlignment(Pos.CENTER_LEFT);
        Label stateTitle = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.status", "Status:"));
        stateTitle.setStyle("-fx-font-size: 11px; -fx-font-weight: bold; -fx-text-fill: -text-color;");

        stateBadge.getStyleClass().add("bambu-state-badge");
        updateStateBadge("Idle");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        refreshBtn.getStyleClass().add("bambu-btn-refresh");
        refreshBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.tooltip.refresh_telemetry", "Refresh telemetry")));
        refreshBtn.setStyle("-fx-font-size: 10px; -fx-padding: 2 6; -fx-cursor: hand;");

        stateHeader.getChildren().addAll(stateTitle, stateBadge, spacer, refreshBtn);

        fileLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: -text-color; -fx-font-weight: 500;");
        fileLabel.setMaxWidth(230);
        fileLabel.setWrapText(true);

        statusCard.getChildren().addAll(stateHeader, fileLabel);

        // 4. Progress Bar, Layer Counter & ETA Card
        VBox progressBox = new VBox(4);
        HBox progressHeader = new HBox(4);
        progressHeader.setAlignment(Pos.CENTER_LEFT);

        progressText.setStyle("-fx-font-size: 11px; -fx-font-weight: bold; -fx-text-fill: -text-color;");
        layerLabel.setStyle("-fx-font-size: 10px; -fx-text-fill: -text-muted; -fx-padding: 0 4;");

        Region progSpacer = new Region();
        HBox.setHgrow(progSpacer, Priority.ALWAYS);

        etaText.setStyle("-fx-font-size: 11px; -fx-text-fill: -text-muted;");
        progressHeader.getChildren().addAll(progressText, layerLabel, progSpacer, etaText);

        progressBar.setMaxWidth(Double.MAX_VALUE);
        progressBar.setPrefHeight(8);
        progressBar.getStyleClass().add("bambu-progress-bar");

        progressBox.getChildren().addAll(progressHeader, progressBar);

        // 5. AMS Multi-Color Filament Bar
        amsCard.setStyle("-fx-background-color: -input-bg; -fx-border-color: -window-border; -fx-border-radius: 6; -fx-background-radius: 6; -fx-padding: 6 8;");
        amsTitle.setStyle("-fx-font-size: 10px; -fx-text-fill: -text-muted; -fx-font-weight: bold;");
        amsTraysBox.setAlignment(Pos.CENTER_LEFT);
        amsCard.getChildren().addAll(amsTitle, amsTraysBox);

        // 6. Complete Telemetry & Climate Grid (Nozzle, Bed, Chamber, Speed, Fans, Duration)
        GridPane telemGrid = new GridPane();
        telemGrid.setHgap(6);
        telemGrid.setVgap(4);
        telemGrid.setStyle("-fx-background-color: -console-bg; -fx-border-color: -window-border; -fx-border-radius: 6; -fx-background-radius: 6; -fx-padding: 6;");

        ColumnConstraints col1 = new ColumnConstraints();
        col1.setPrefWidth(70);
        ColumnConstraints col2 = new ColumnConstraints();
        col2.setHgrow(Priority.ALWAYS);
        telemGrid.getColumnConstraints().addAll(col1, col2);

        Label nozzleTitle = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.nozzle", "🔥 Nozzle:"));
        nozzleTitle.setStyle("-fx-font-size: 10px; -fx-text-fill: -text-muted;");
        nozzleTempLabel.setStyle("-fx-font-size: 11px; -fx-font-weight: bold; -fx-text-fill: -text-color;");

        Label bedTitle = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.bed", "🛏️ Bed:"));
        bedTitle.setStyle("-fx-font-size: 10px; -fx-text-fill: -text-muted;");
        bedTempLabel.setStyle("-fx-font-size: 11px; -fx-font-weight: bold; -fx-text-fill: -text-color;");

        Label chamberTitle = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.chamber", "🌡️ Chamber:"));
        chamberTitle.setStyle("-fx-font-size: 10px; -fx-text-fill: -text-muted;");
        chamberTempLabel.setStyle("-fx-font-size: 11px; -fx-font-weight: bold; -fx-text-fill: -text-color;");

        Label speedTitle = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.speed", "⚡ Speed:"));
        speedTitle.setStyle("-fx-font-size: 10px; -fx-text-fill: -text-muted;");
        speedModeLabel.setStyle("-fx-font-size: 11px; -fx-font-weight: bold; -fx-text-fill: -text-color;");

        Label fansTitle = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.fans", "🌀 Fans:"));
        fansTitle.setStyle("-fx-font-size: 10px; -fx-text-fill: -text-muted;");
        fansLabel.setStyle("-fx-font-size: 10px; -fx-font-weight: bold; -fx-text-fill: -text-color;");

        Label durationTitle = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.duration", "⏱️ Duration:"));
        durationTitle.setStyle("-fx-font-size: 10px; -fx-text-fill: -text-muted;");
        totalTimeLabel.setStyle("-fx-font-size: 11px; -fx-font-weight: bold; -fx-text-fill: -text-color;");

        telemGrid.add(nozzleTitle, 0, 0);
        telemGrid.add(nozzleTempLabel, 1, 0);
        telemGrid.add(bedTitle, 0, 1);
        telemGrid.add(bedTempLabel, 1, 1);
        telemGrid.add(chamberTitle, 0, 2);
        telemGrid.add(chamberTempLabel, 1, 2);
        telemGrid.add(speedTitle, 0, 3);
        telemGrid.add(speedModeLabel, 1, 3);
        telemGrid.add(fansTitle, 0, 4);
        telemGrid.add(fansLabel, 1, 4);
        telemGrid.add(durationTitle, 0, 5);
        telemGrid.add(totalTimeLabel, 1, 5);

        // 7. Action Control Buttons & Live Camera Stream Launcher
        VBox controlsBox = new VBox(6);

        HBox primaryButtons = new HBox(4);
        primaryButtons.setAlignment(Pos.CENTER);

        startBtn.getStyleClass().addAll("btn-primary", "bambu-action-btn", "btn-start");
        startBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.tooltip.start_a_new_3d_print_job", "Start a new 3D print job on this printer")));
        startBtn.setStyle("-fx-font-size: 11px; -fx-padding: 5 6; -fx-cursor: hand; -fx-background-color: #10b981; -fx-text-fill: white; -fx-font-weight: bold;");
        HBox.setHgrow(startBtn, Priority.ALWAYS);
        startBtn.setMaxWidth(Double.MAX_VALUE);

        pauseBtn.getStyleClass().addAll("bambu-action-btn", "btn-pause");
        pauseBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.tooltip.pause_the_active_3d_print_job", "Pause the active 3D print job")));
        pauseBtn.setStyle("-fx-font-size: 11px; -fx-padding: 5 6; -fx-cursor: hand; -fx-background-color: #f59e0b; -fx-text-fill: white; -fx-font-weight: bold;");
        HBox.setHgrow(pauseBtn, Priority.ALWAYS);
        pauseBtn.setMaxWidth(Double.MAX_VALUE);

        resumeBtn.getStyleClass().addAll("bambu-action-btn", "btn-resume");
        resumeBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.tooltip.resume_the_paused_3d_print_job", "Resume the paused 3D print job")));
        resumeBtn.setStyle("-fx-font-size: 11px; -fx-padding: 5 6; -fx-cursor: hand; -fx-background-color: #3b82f6; -fx-text-fill: white; -fx-font-weight: bold;");
        HBox.setHgrow(resumeBtn, Priority.ALWAYS);
        resumeBtn.setMaxWidth(Double.MAX_VALUE);

        stopBtn.getStyleClass().addAll("bambu-action-btn", "btn-stop");
        stopBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.tooltip.cancel_and_stop_the_active_3d", "Cancel and stop the active 3D print job")));
        stopBtn.setStyle("-fx-font-size: 11px; -fx-padding: 5 6; -fx-cursor: hand; -fx-background-color: #ef4444; -fx-text-fill: white; -fx-font-weight: bold;");
        HBox.setHgrow(stopBtn, Priority.ALWAYS);
        stopBtn.setMaxWidth(Double.MAX_VALUE);

        primaryButtons.getChildren().addAll(startBtn, pauseBtn, resumeBtn, stopBtn);

        // Live Camera Stream Button
        videoBtn.getStyleClass().addAll("btn-secondary", "bambu-action-btn", "btn-camera-stream");
        videoBtn.setStyle("-fx-font-size: 11px; -fx-padding: 6 8; -fx-cursor: hand; -fx-background-color: #6366f1; -fx-text-fill: white; -fx-font-weight: bold; -fx-background-radius: 4;");
        videoBtn.setMaxWidth(Double.MAX_VALUE);
        videoBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t(
                "plugin.bambu.tooltip.open_tls_camera",
                "Open Live TLS Camera Stream Viewport (tls://{0}:6000)", ip)));

        controlsBox.getChildren().addAll(primaryButtons, videoBtn);

        getChildren().addAll(headerBox, hmsAlertCard, statusCard, progressBox, amsCard, telemGrid, controlsBox);
    }

    /**
     * Binds button click handlers for manual refresh, live camera launch, ignore action,
     * and print job lifecycle controls.
     */
    private void setupActions() {
        refreshBtn.setOnAction(e -> refreshStatus(true));
        videoBtn.setOnAction(e -> handleOpenLiveCamera());
        ignoreBtn.setOnAction(e -> handleIgnorePrinter());

        startBtn.setOnAction(e -> handleStartJob());
        pauseBtn.setOnAction(e -> handlePauseJob());
        resumeBtn.setOnAction(e -> handleResumeJob());
        stopBtn.setOnAction(e -> handleStopJob());
    }

    /**
     * Prompts the user for confirmation and, if confirmed, stops polling and marks
     * the printer as ignored in {@link BambuService} so it is hidden from fleet views.
     */
    private void handleIgnorePrinter() {
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.ignore_printer", "Ignore Printer"));
        confirm.setHeaderText("Ignore Bambu Printer (" + ip + ")?");
        confirm.setContentText("Are you sure you want to ignore this printer at IP " + ip + "?\n\nIt will no longer appear on the Network screen or in active fleet monitoring.\nYou can manage or unignore it at any time in Settings -> Bambu Printers.");

        DialogPane dp = confirm.getDialogPane();
        styleDialog(dp);
        dp.getStyleClass().add("confirm-dialog-danger");

        Optional<ButtonType> res = confirm.showAndWait();
        if (res.isPresent() && res.get() == ButtonType.OK) {
            logger.info("[BambuPrinterPanel] User marked printer {} as ignored", ip);
            // Stop telemetry polling before mutating service state to avoid racing UI updates
            dispose();
            if (bambuService != null) {
                bambuService.setPrinterIgnored(ip, true);
            }
        }
    }

    /**
     * Opens or brings to front the dockable {@link BambuCameraWindowView} for this printer's
     * live TLS camera feed on the parent {@link WorkspaceCanvas}.
     */
    private void handleOpenLiveCamera() {
        logger.info("[BambuPrinterPanel] Opening Live Camera Stream window for IP: {}", ip);
        javafx.stage.Stage camStage = new javafx.stage.Stage(); camStage.setTitle("📹 " + model + " (" + ip + ")"); camStage.setScene(new javafx.scene.Scene(new BambuCameraWindowView(bambuService, ip, serial, model), 800, 600)); camStage.show();
    }

    /**
     * Prompts the user for a G-code filename and dispatches an asynchronous start-print
     * command on a virtual thread, falling back to {@code gear_assembly.gcode} if blank.
     */
    private void handleStartJob() {
        TextInputDialog dialog = new TextInputDialog("gear_assembly.gcode");
        dialog.setTitle(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.start_3d_print_job", "Start 3D Print Job"));
        dialog.setHeaderText("Start Print on " + model + " (" + ip + ")");
        dialog.setContentText(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.enter_g_code_or_model_filename", "Enter G-code or model filename:"));

        styleDialog(dialog.getDialogPane());

        Optional<String> result = dialog.showAndWait();
        result.ifPresent(filename -> {
            logger.info("[BambuPrinterPanel] Starting print job '{}' on printer IP: {}", filename, ip);
            Thread.ofVirtual().name("bambu-action-start-" + ip.replace(".", "_")).start(() -> {
                bambuService.startPrintJob(ip, filename.trim().isEmpty() ? "gear_assembly.gcode" : filename.trim());
                refreshStatus();
            });
        });
    }

    /**
     * Dispatches an asynchronous pause-print command for this printer on a virtual thread
     * and refreshes telemetry afterwards.
     */
    private void handlePauseJob() {
        logger.info("[BambuPrinterPanel] Pausing print job on printer IP: {}", ip);
        Thread.ofVirtual().name("bambu-action-pause-" + ip.replace(".", "_")).start(() -> {
            bambuService.pausePrintJob(ip);
            refreshStatus();
        });
    }

    /**
     * Dispatches an asynchronous resume-print command for this printer on a virtual thread
     * and refreshes telemetry afterwards.
     */
    private void handleResumeJob() {
        logger.info("[BambuPrinterPanel] Resuming print job on printer IP: {}", ip);
        Thread.ofVirtual().name("bambu-action-resume-" + ip.replace(".", "_")).start(() -> {
            bambuService.resumePrintJob(ip);
            refreshStatus();
        });
    }

    /**
     * Displays a danger-styled confirmation dialog and, if confirmed, aborts the active
     * print job asynchronously on a virtual thread.
     */
    private void handleStopJob() {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        alert.setTitle(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.confirm_stop_print_job", "Confirm Stop Print Job"));
        alert.setHeaderText(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.stop_active_print_job", "Stop Active Print Job?"));
        alert.setContentText("Are you sure you want to cancel and stop the active print on " + model + " (" + ip + ")?\n\nThis will immediately abort printing.");

        DialogPane dp = alert.getDialogPane();
        styleDialog(dp);
        dp.getStyleClass().add("confirm-dialog-danger");

        Optional<ButtonType> res = alert.showAndWait();
        if (res.isPresent() && res.get() == ButtonType.OK) {
            logger.info("[BambuPrinterPanel] Stopping print job on printer IP: {}", ip);
            Thread.ofVirtual().name("bambu-action-stop-" + ip.replace(".", "_")).start(() -> {
                bambuService.stopPrintJob(ip);
                refreshStatus();
            });
        }
    }

    /**
     * Triggers an asynchronous status refresh using a Virtual Thread and the JBambuAPI.
     */
    public void refreshStatus() {
        refreshStatus(false);
    }

    /**
     * Triggers an asynchronous status refresh using a Virtual Thread and the JBambuAPI.
     *
     * @param forceRetry {@code true} to clear any offline backoff and immediately probe the printer
     */
    public void refreshStatus(boolean forceRetry) {
        if (bambuService == null) {
            return;
        }
        // Coalesce overlapping periodic refreshes unless the caller explicitly forces an immediate probe
        if (!forceRetry && !isRefreshInProgress.compareAndSet(false, true)) {
            return;
        }
        if (forceRetry) {
            isRefreshInProgress.set(true);
        }
        Thread.ofVirtual().name("bambu-status-fetch-" + ip.replace(".", "_")).start(() -> {
            try {
                Map<String, Object> stats = forceRetry
                        ? bambuService.forceRefreshPrinterStats(ip)
                        : bambuService.refreshPrinterStats(ip);
                logger.trace("[BambuPrinterPanel] Fetched stats for {}: state={}, progress={}%, nozzle={}",
                        ip, stats.get("current_state"), stats.get("progress"), stats.get("nozzle_temp"));
                // Marshal all JavaFX node mutations back to the FX Application Thread
                Platform.runLater(() -> applyStats(stats));
            } catch (Exception e) {
                logger.error("[BambuPrinterPanel] Error fetching printer stats for IP: {}", ip, e);
            } finally {
                isRefreshInProgress.set(false);
            }
        });
    }

    /**
     * Applies a telemetry map returned by {@link BambuService} to all UI labels,
     * progress indicators, AMS trays, HMS alerts, and control button enablement states.
     * Must be invoked on the JavaFX Application Thread.
     *
     * @param stats telemetry key-value map from the printer service, or {@code null} on failure
     */
    private void applyStats(Map<String, Object> stats) {
        if (stats == null || stats.containsKey("error")) {
            // Distinguish network approval blocks from general unreachable/offline errors
            if (stats != null && "unapproved_network".equals(stats.get("status"))) {
                updateStateBadge("Unapproved Network");
            } else {
                updateStateBadge("Offline");
            }
            return;
        }

        String state = stats.get("current_state") != null ? String.valueOf(stats.get("current_state")) : "Idle";
        updateStateBadge(state);

        String filename = stats.get("filename") != null ? String.valueOf(stats.get("filename")) : "standard_model.gcode";
        fileLabel.setText("📄 " + filename);

        // Progress & Layer: clamp normalized progress into [0.0, 1.0] for ProgressBar
        double progress = 0.0;
        if (stats.get("progress") instanceof Number num) {
            progress = num.doubleValue();
        }
        progressBar.setProgress(Math.max(0.0, Math.min(1.0, progress / 100.0)));
        progressText.setText(String.format("%.1f%%", progress));

        int layerNum = stats.get("layer_num") instanceof Number l ? l.intValue() : 0;
        int totalLayers = stats.get("total_layer_num") instanceof Number tl ? tl.intValue() : 0;
        if (totalLayers > 0) {
            layerLabel.setText(String.format("L: %d/%d", layerNum, totalLayers));
        } else {
            layerLabel.setText("");
        }

        // ETA: only display numeric countdown during active/preparing/paused states
        int etaMinutes = stats.get("eta_minutes") instanceof Number num ? num.intValue() : 0;
        if ("Completed".equalsIgnoreCase(state)) {
            etaText.setText("Done");
        } else if ("Printing".equalsIgnoreCase(state) || "Paused".equalsIgnoreCase(state) || "Preparing".equalsIgnoreCase(state)) {
            etaText.setText("ETA: " + formatDuration(etaMinutes));
        } else {
            etaText.setText("ETA: --");
        }

        // Duration
        int totalTimeMinutes = stats.get("total_time_minutes") instanceof Number num ? num.intValue() : 0;
        totalTimeLabel.setText(formatDuration(totalTimeMinutes));

        // Temperatures
        double nozzle = stats.get("nozzle_temp") instanceof Number n ? n.doubleValue() : 0.0;
        double nozzleTarget = stats.get("nozzle_target_temp") instanceof Number nt ? nt.doubleValue() : 0.0;
        nozzleTempLabel.setText(String.format("%.0f°C / %.0f°C", nozzle, nozzleTarget));

        double bed = stats.get("bed_temp") instanceof Number b ? b.doubleValue() : 0.0;
        double bedTarget = stats.get("bed_target_temp") instanceof Number bt ? bt.doubleValue() : 0.0;
        bedTempLabel.setText(String.format("%.0f°C / %.0f°C", bed, bedTarget));

        double chamber = stats.get("chamber_temp") instanceof Number c ? c.doubleValue() : 0.0;
        chamberTempLabel.setText(String.format("%.0f°C", chamber));

        // Speed
        String speed = stats.get("speed_mode") != null ? String.valueOf(stats.get("speed_mode")) : "Standard";
        speedModeLabel.setText(speed);

        // Fan speeds
        int partFan = stats.get("cooling_fan_speed") instanceof Number pf ? pf.intValue() : 0;
        int auxFan = stats.get("aux_fan_speed") instanceof Number af ? af.intValue() : 0;
        int chamberFan = stats.get("chamber_fan_speed") instanceof Number cf ? cf.intValue() : 0;
        fansLabel.setText(String.format("P: %d%% | A: %d%% | C: %d%%", partFan, auxFan, chamberFan));

        // AMS Trays
        updateAmsTrays(stats.get("ams_trays"), stats.get("ams_humidity_idx"));

        // HMS Errors
        updateHmsErrors(stats.get("hms_errors"));

        // Update button states depending on current print state
        boolean isPrinting = "Printing".equalsIgnoreCase(state);
        boolean isPaused = "Paused".equalsIgnoreCase(state);
        boolean isIdle = "Idle".equalsIgnoreCase(state) || "Completed".equalsIgnoreCase(state) || "Cancelled".equalsIgnoreCase(state);

        startBtn.setDisable(isPrinting || isPaused);
        pauseBtn.setDisable(!isPrinting);
        resumeBtn.setDisable(!isPaused);
        stopBtn.setDisable(isIdle);
    }

    /**
     * Normalizes a raw color string (including 8-character {@code RRGGBBAA} values from
     * Bambu telemetry) into a valid CSS {@code #RRGGBB} or {@code #RGB} hex string.
     *
     * @param raw raw color string from printer telemetry, may be {@code null}
     * @return CSS-safe hex color string, defaulting to slate {@code #64748b} if invalid
     */
    private String normalizeHexColor(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return "#64748b";
        }
        String cleaned = raw.trim();
        if (cleaned.startsWith("#")) {
            cleaned = cleaned.substring(1);
        } else if (cleaned.startsWith("0x") || cleaned.startsWith("0X")) {
            cleaned = cleaned.substring(2);
        }

        // Bambu Lab sends 8-character RRGGBBAA (e.g. 00AE42FF or FFFFFFFF); strip alpha for JavaFX CSS
        if (cleaned.length() == 8) {
            cleaned = cleaned.substring(0, 6);
        }

        if (cleaned.matches("^[0-9a-fA-F]{6}$")) {
            return "#" + cleaned;
        } else if (cleaned.matches("^[0-9a-fA-F]{3}$")) {
            return "#" + cleaned;
        }
        return "#64748b";
    }

    /**
     * Rebuilds the AMS filament tray chips and updates the chamber humidity indicator.
     * Falls back to a single-spool placeholder when no AMS trays are reported.
     *
     * @param amsTraysObj list of tray attribute maps from printer telemetry
     * @param humidityObj numeric AMS humidity index where {@code 1} indicates dry conditions
     */
    private void updateAmsTrays(Object amsTraysObj, Object humidityObj) {
        amsTraysBox.getChildren().clear();
        String humText = (humidityObj instanceof Number h && h.intValue() == 1) ? "Dry" : "Normal";
        amsTitle.setText("🧵 AMS 4-Color Hub (Humidity: " + humText + ")");

        if (amsTraysObj instanceof List<?> trayList && !trayList.isEmpty()) {
            for (Object item : trayList) {
                if (item instanceof Map<?, ?> trayMap) {
                    int trayId = trayMap.get("tray_id") instanceof Number id ? id.intValue() : 1;
                    // Support both normalized ("color"/"type") and raw Bambu ("tray_color"/"tray_type") keys
                    String rawColor = trayMap.get("color") != null ? String.valueOf(trayMap.get("color"))
                            : (trayMap.get("tray_color") != null ? String.valueOf(trayMap.get("tray_color")) : "#64748b");
                    String hexColor = normalizeHexColor(rawColor);
                    String type = trayMap.get("type") != null ? String.valueOf(trayMap.get("type"))
                            : (trayMap.get("tray_type") != null ? String.valueOf(trayMap.get("tray_type")) : "PLA");
                    int remain = trayMap.get("remain") instanceof Number r ? r.intValue() : 100;
                    boolean active = Boolean.TRUE.equals(trayMap.get("active"))
                            || (trayMap.get("is_active") != null && Boolean.parseBoolean(String.valueOf(trayMap.get("is_active"))));

                    HBox trayChip = new HBox(4);
                    trayChip.setAlignment(Pos.CENTER_LEFT);
                    HBox.setHgrow(trayChip, Priority.ALWAYS);

                    Region colorDot = new Region();
                    colorDot.setPrefSize(10, 10);
                    colorDot.setMaxSize(10, 10);
                    colorDot.setMinSize(10, 10);
                    colorDot.setStyle("-fx-background-color: " + hexColor + "; -fx-background-radius: 5; -fx-border-color: rgba(255,255,255,0.4); -fx-border-radius: 5; -fx-border-width: 1px;");

                    Label tagLabel = new Label(trayId + ": " + type + " " + remain + "%");
                    tagLabel.setStyle("-fx-font-size: 9px; -fx-text-fill: -text-color; -fx-font-weight: " + (active ? "bold" : "normal") + ";");

                    trayChip.getChildren().addAll(colorDot, tagLabel);
                    if (active) {
                        trayChip.setStyle("-fx-background-color: rgba(59, 130, 246, 0.25); -fx-border-color: #3b82f6; -fx-border-width: 1.5px; -fx-border-radius: 4; -fx-background-radius: 4; -fx-padding: 2 4;");
                    } else {
                        trayChip.setStyle("-fx-background-color: -input-bg; -fx-border-color: -window-border; -fx-border-radius: 4; -fx-background-radius: 4; -fx-padding: 2 4;");
                    }
                    Tooltip.install(trayChip, new Tooltip("Slot " + trayId + ": " + type + " (" + hexColor + ") - " + remain + "% remaining" + (active ? " [FEEDING NOZZLE]" : "")));
                    amsTraysBox.getChildren().add(trayChip);
                }
            }
        } else {
            // Default placeholder if no AMS connected
            Label noAms = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.single_spool_external", "Single Spool External"));
            noAms.setStyle("-fx-font-size: 10px; -fx-text-fill: -text-muted;");
            amsTraysBox.getChildren().add(noAms);
        }
    }

    /**
     * Updates the visibility and content of the HMS alert card based on active printer errors.
     * When a cached AI specialist diagnosis exists for the first error code, makes the banner
     * clickable to inspect the remediation report; otherwise displays a pending-dispatch badge.
     *
     * @param hmsErrorsObj list of HMS error maps from telemetry, or {@code null}/empty when healthy
     */
    private void updateHmsErrors(Object hmsErrorsObj) {
        if (hmsErrorsObj instanceof List<?> errors && !errors.isEmpty()) {
            // Surface the primary (first) active HMS alert in the compact sidebar banner
            Object firstErr = errors.get(0);
            if (firstErr instanceof Map<?, ?> errMap) {
                String code = String.valueOf(errMap.get("code"));
                String desc = String.valueOf(errMap.get("description"));
                String severity = errMap.get("severity") != null ? String.valueOf(errMap.get("severity")) : "WARNING";

                hmsCodeLabel.setText(severity + ": " + code);
                hmsDescLabel.setText(desc);

                if (bambuService != null && bambuService.getErrorAnalysisService() != null) {
                    Optional<com.nadia.plugin.bambu.model.BambuErrorAnalysisEntity> analysis =
                            bambuService.getErrorAnalysisService().getExistingAnalysis(ip, code);
                    if (analysis.isPresent() && analysis.get().hasAnalysis()) {
                        // Stored diagnosis found: wire click-to-view modal report
                        hmsStaffBadge.setText("💡 Stored Diagnosis (Click to view)");
                        hmsStaffBadge.setStyle("-fx-font-size: 9px; -fx-text-fill: #38bdf8; -fx-font-weight: bold; -fx-cursor: hand;");
                        String fullAnalysis = analysis.get().getAnalysisResponse();
                        hmsAlertCard.setOnMouseClicked(e -> {
                            Alert alert = new Alert(Alert.AlertType.INFORMATION);
                            alert.setTitle(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.3d_printer_hardware_diagnosis", "3D Printer Hardware Diagnosis"));
                            alert.setHeaderText("Diagnostic Report for " + code + " on " + ip);
                            TextArea area = new TextArea(fullAnalysis);
                            area.setEditable(false);
                            area.setWrapText(true);
                            area.setPrefSize(500, 300);
                            alert.getDialogPane().setContent(area);
                            alert.show();
                        });
                        Tooltip.install(hmsAlertCard, new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.tooltip.click_to_view_cached_3d_printer", "Click to view cached 3D printer specialist remediation steps")));
                    } else {
                        hmsStaffBadge.setText("🤖 Dispatched to 3D Printer Specialist");
                        hmsStaffBadge.setStyle("-fx-font-size: 9px; -fx-text-fill: #22c55e; -fx-font-weight: bold;");
                        hmsAlertCard.setOnMouseClicked(null);
                    }
                } else {
                    hmsStaffBadge.setText("🤖 Dispatched to 3D Printer Specialist");
                    hmsStaffBadge.setStyle("-fx-font-size: 9px; -fx-text-fill: #22c55e; -fx-font-weight: bold;");
                    hmsAlertCard.setOnMouseClicked(null);
                }

                hmsAlertCard.setVisible(true);
                hmsAlertCard.setManaged(true);
                return;
            }
        }
        // Hide and exclude banner from layout flow when no HMS errors are active
        hmsAlertCard.setVisible(false);
        hmsAlertCard.setManaged(false);
    }

    /**
     * Formats a duration in minutes into a compact human-readable string (e.g., {@code "1h 05m"} or {@code "42m"}).
     *
     * @param minutes duration in minutes
     * @return formatted duration string, or {@code "0m"} when {@code minutes <= 0}
     */
    private String formatDuration(int minutes) {
        if (minutes <= 0) {
            return "0m";
        }
        int hours = minutes / 60;
        int mins = minutes % 60;
        if (hours > 0) {
            return String.format("%dh %02dm", hours, mins);
        } else {
            return String.format("%dm", mins);
        }
    }

    /**
     * Updates the status badge text and background pill color corresponding to the printer state.
     *
     * @param state printer state string (e.g., {@code "Printing"}, {@code "Paused"}, {@code "Offline"})
     */
    private void updateStateBadge(String state) {
        stateBadge.setText(state);
        String bgColor;
        String textColor = "#ffffff";

        switch (state.toLowerCase()) {
            case "printing" -> bgColor = "#10b981"; // Emerald
            case "preparing" -> bgColor = "#3b82f6"; // Blue
            case "paused" -> bgColor = "#f59e0b"; // Amber
            case "cancelled" -> bgColor = "#ef4444"; // Red
            case "completed" -> bgColor = "#8b5cf6"; // Purple
            case "unapproved network", "unapproved_network" -> bgColor = "#ef4444"; // Red / Warning
            default -> {
                bgColor = "#64748b"; // Slate
                textColor = "#ffffff";
            }
        }
        stateBadge.setStyle(String.format("-fx-background-color: %s; -fx-text-fill: %s; -fx-font-size: 10px; -fx-font-weight: bold; -fx-padding: 2 8; -fx-background-radius: 10;", bgColor, textColor));
    }

    /**
     * Copies active scene stylesheets and {@code theme-*} style classes onto a modal
     * {@link DialogPane} so confirmation and input dialogs match the application theme.
     *
     * @param dp dialog pane to style
     */
    private void styleDialog(DialogPane dp) {
        if (getScene() != null && getScene().getStylesheets() != null) {
            dp.getStylesheets().addAll(getScene().getStylesheets());
        }
        dp.getStyleClass().add("settings-dialog");

        // Propagate root theme-* marker classes for dark/light theme variable resolution
        if (getScene() != null && getScene().getRoot() != null) {
            for (String sc : getScene().getRoot().getStyleClass()) {
                if (sc.startsWith("theme-")) {
                    dp.getStyleClass().add(sc);
                }
            }
        }
    }

    /**
     * Returns the container holding active HMS error alert messages.
     *
     * @return the HMS alert {@link VBox} card
     */
    public VBox getHmsAlertCard() {
        return hmsAlertCard;
    }

    /**
     * Returns the container displaying AMS filament spool slots and statuses.
     *
     * @return the AMS tray {@link VBox} card
     */
    public VBox getAmsCard() {
        return amsCard;
    }

    /**
     * Returns the button used to launch the live TLS camera stream viewport.
     *
     * @return the camera stream {@link Button}
     */
    public Button getVideoBtn() {
        return videoBtn;
    }

    /**
     * Returns the button used to ignore and hide this printer from the network fleet.
     *
     * @return the ignore {@link Button}
     */
    public Button getIgnoreBtn() {
        return ignoreBtn;
    }

    /**
     * Starts the virtual thread to update stats every 10 seconds for live responsive telemetry.
     * No-ops if a live polling thread is already active.
     */
    public synchronized void startPolling() {
        // Avoid spawning duplicate polling threads if already running
        if (isPollingActive && pollingThread != null && pollingThread.isAlive()) {
            return;
        }
        isPollingActive = true;
        refreshStatus();
        pollingThread = Thread.ofVirtual()
                .name("bambu-poll-" + ip.replace(".", "_"))
                .start(() -> {
                    logger.info("[BambuPrinterPanel] Starting 10s virtual thread polling for IP: {}", ip);
                    while (isPollingActive && !Thread.currentThread().isInterrupted()) {
                        try {
                            Thread.sleep(10_000); // 10 seconds for responsive telemetry updates
                            if (!isPollingActive || Thread.currentThread().isInterrupted()) {
                                break;
                            }
                            refreshStatus();
                        } catch (InterruptedException e) {
                            // Preserve interrupt status and exit cleanly when disposed/paused
                            Thread.currentThread().interrupt();
                            break;
                        } catch (Exception e) {
                            logger.error("[BambuPrinterPanel] Error during virtual thread polling for IP: {}", ip, e);
                        }
                    }
                    logger.info("[BambuPrinterPanel] Virtual thread polling terminated for IP: {}", ip);
                });
    }

    /**
     * Pauses the virtual thread polling.
     */
    public synchronized void pausePolling() {
        isPollingActive = false;
        if (pollingThread != null) {
            pollingThread.interrupt();
            pollingThread = null;
        }
    }

    /**
     * Disposes resources and terminates polling.
     */
    public synchronized void dispose() {
        pausePolling();
    }
}
