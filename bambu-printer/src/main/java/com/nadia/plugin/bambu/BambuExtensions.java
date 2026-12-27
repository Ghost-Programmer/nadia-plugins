package com.nadia.plugin.bambu;

import com.nadia.app.plugin.api.NadiaBackgroundServiceExtension;
import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaUiExtension;
import com.nadia.app.plugin.api.PluginDeviceCardDescriptor;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import com.nadia.app.plugin.api.PluginDockableDescriptor;
import com.nadia.app.plugin.api.PluginScheduledTask;
import com.nadia.plugin.bambu.model.BambuPrinterEntity;
import com.nadia.plugin.bambu.service.BambuService;
import com.nadia.plugin.bambu.ui.BambuMonitorWindowView;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import org.pf4j.Extension;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * PF4J UI, Background Inspection, and Diagnostic extensions for {@code bambu-printer},
 * contributing live per-printer 3D printer cards with full controls (Resume, Pause, Stop,
 * Chamber Light, temps, progress, refresh) directly onto Nadia's Smart Home &amp; Devices Hub.
 */
@Extension
public class BambuExtensions implements NadiaUiExtension, NadiaDiagnosticExtension, NadiaBackgroundServiceExtension {

    /**
     * Resolves a localized string via {@link NadiaPluginContext#translate(String, Object...)},
     * falling back to {@code fallback} when no context is bound or the key is undefined.
     *
     * @param ctx      optional host plugin context
     * @param key      i18n message key
     * @param fallback default English label when translation is unavailable
     * @return localized string or fallback
     */
    private static String tr(NadiaPluginContext ctx, String key, String fallback) {
        if (ctx == null) return fallback;
        String resolved = ctx.translate(key);
        return (resolved == null || resolved.equals(key)) ? fallback : resolved;
    }

    @Override
    public Optional<PluginDockableDescriptor> createDockableWindow(NadiaPluginContext context) {
        BambuRuntime rt = BambuRuntime.getOrCreate(context);
        return Optional.of(new PluginDockableDescriptor(
                BambuRuntime.DOCKABLE_ID,
                tr(context, "plugin.bambu.title", "🖨️ Bambu 3D Printer Hub"),
                "center-right",
                () -> {
                    var printers = rt.getPrinterStore().findByIgnoredFalse();
                    String ip = printers.isEmpty() ? "" : printers.get(0).getHostname();
                    return new BambuMonitorWindowView(rt.getBambuService(), ip);
                }));
    }

    /**
     * Pushes one full-control device card per configured Bambu Lab 3D printer directly onto
     * Nadia's Smart Home &amp; Devices Hub.
     *
     * @param context host {@link NadiaPluginContext}
     * @return list of per-printer {@link PluginDeviceCardDescriptor} instances
     */
    @Override
    public List<PluginDeviceCardDescriptor> createDeviceCards(NadiaPluginContext context) {
        BambuRuntime rt = BambuRuntime.getOrCreate(context);
        List<BambuPrinterEntity> printers = rt.getPrinterStore().findByIgnoredFalse();
        if (printers == null || printers.isEmpty()) {
            return List.of();
        }

        List<PluginDeviceCardDescriptor> cards = new ArrayList<>();
        for (BambuPrinterEntity printer : printers) {
            String ip = printer.getHostname();
            String model = printer.getModel() != null && !printer.getModel().isBlank() ? printer.getModel() : "Bambu Lab";
            cards.add(new PluginDeviceCardDescriptor(
                    "bambu-3d-" + ip,
                    "🖨️",
                    printer.getName(),
                    model + " • " + ip,
                    "3D Printers",
                    () -> build3dPrinterCardBody(rt.getBambuService(), ip)
            ));
        }
        return cards;
    }

    /**
     * Builds an interactive 3D printer control card displaying live telemetry (state, job, progress,
     * nozzle &amp; bed temperatures) and direct controls (Resume, Pause, Stop, Chamber Light, Refresh).
     *
     * @param bambuService Bambu MQTT/control service
     * @param ip           target printer IP/hostname
     * @return JavaFX {@link VBox} card body
     */
    private static VBox build3dPrinterCardBody(BambuService bambuService, String ip) {
        Label stateLbl = new Label("⏳ Checking printer telemetry...");
        stateLbl.setStyle("-fx-text-fill: #94a3b8; -fx-font-size: 11.5px; -fx-font-weight: bold;");

        Label tempsLbl = new Label("🔥 Nozzle: --°C  |  🛏 Bed: --°C");
        tempsLbl.setStyle("-fx-text-fill: #cbd5e1; -fx-font-size: 11px;");

        ProgressBar progressBar = new ProgressBar(0.0);
        progressBar.setMaxWidth(Double.MAX_VALUE);
        progressBar.setPrefHeight(10);

        Label feedbackLbl = new Label("");
        feedbackLbl.setStyle("-fx-text-fill: #7dd3fc; -fx-font-size: 10.5px;");

        Runnable refreshStats = () -> Thread.ofVirtual().name("bambu-card-stats").start(() -> {
            try {
                Map<String, Object> stats = bambuService.getPrinterStats(ip);
                Platform.runLater(() -> {
                    if (stats == null || stats.isEmpty() || "error".equalsIgnoreCase(String.valueOf(stats.get("status")))) {
                        stateLbl.setText("⚪ Offline / Standby");
                        return;
                    }
                    String gcodeState = String.valueOf(stats.getOrDefault("gcode_state",
                            stats.getOrDefault("state", "IDLE")));
                    Object pctObj = stats.getOrDefault("mc_percent", stats.getOrDefault("progress", 0));
                    double pct = 0.0;
                    try {
                        pct = Double.parseDouble(String.valueOf(pctObj));
                    } catch (Exception ignored) {}
                    String job = String.valueOf(stats.getOrDefault("subtask_name",
                            stats.getOrDefault("file", "")));
                    Object nozzle = stats.getOrDefault("nozzle_temper", stats.getOrDefault("nozzleTemp", "--"));
                    Object bed = stats.getOrDefault("bed_temper", stats.getOrDefault("bedTemp", "--"));

                    stateLbl.setText("🟢 " + gcodeState + (job != null && !job.isBlank() ? " • " + job : "")
                            + " (" + (int) Math.round(pct) + "%)");
                    stateLbl.setStyle("-fx-text-fill: #6ee7b7; -fx-font-size: 11.5px; -fx-font-weight: bold;");
                    tempsLbl.setText("🔥 Nozzle: " + nozzle + "°C  |  🛏 Bed: " + bed + "°C");
                    progressBar.setProgress(Math.max(0.0, Math.min(1.0, pct / 100.0)));
                });
            } catch (Exception ex) {
                Platform.runLater(() -> stateLbl.setText("⚪ Unavailable"));
            }
        });

        Button resumeBtn = printerBtn("▶", "Resume Print", "#10b981", () -> {
            bambuService.resumePrintJob(ip);
            Platform.runLater(() -> feedbackLbl.setText("▶ Resume sent"));
        });
        Button pauseBtn = printerBtn("⏸", "Pause Print", "#f59e0b", () -> {
            bambuService.pausePrintJob(ip);
            Platform.runLater(() -> feedbackLbl.setText("⏸ Pause sent"));
        });
        Button stopBtn = printerBtn("⏹", "Stop Print", "#ef4444", () -> {
            bambuService.stopPrintJob(ip);
            Platform.runLater(() -> feedbackLbl.setText("⏹ Stop sent"));
        });

        ToggleButton lightBtn = new ToggleButton("💡 Light");
        lightBtn.setTooltip(new Tooltip("Toggle Chamber Light"));
        lightBtn.setStyle("-fx-background-color: #334155; -fx-text-fill: #f8fafc; -fx-font-size: 11px; "
                + "-fx-font-weight: bold; -fx-background-radius: 6; -fx-padding: 4 8; -fx-cursor: hand;");
        lightBtn.setOnAction(e -> {
            boolean on = lightBtn.isSelected();
            Thread.ofVirtual().name("bambu-card-light").start(() -> {
                bambuService.setChamberLight(ip, on);
                Platform.runLater(() -> feedbackLbl.setText(on ? "💡 Light ON" : "💡 Light OFF"));
            });
        });

        Button refreshBtn = printerBtn("↻", "Refresh Telemetry", "#38bdf8", refreshStats);

        HBox controlsRow = new HBox(6, resumeBtn, pauseBtn, stopBtn, lightBtn, refreshBtn);
        controlsRow.setAlignment(Pos.CENTER_LEFT);

        refreshStats.run();
        return new VBox(7, stateLbl, tempsLbl, progressBar, controlsRow, feedbackLbl);
    }

    /**
     * Creates an async printer control button.
     *
     * @param text     button label
     * @param tooltip  hover tooltip
     * @param hexColor accent hex color
     * @param action   background action
     * @return styled {@link Button}
     */
    private static Button printerBtn(String text, String tooltip, String hexColor, Runnable action) {
        Button b = new Button(text);
        b.setTooltip(new Tooltip(tooltip));
        b.setStyle("-fx-background-color: " + hexColor + "33; -fx-text-fill: #f8fafc; "
                + "-fx-border-color: " + hexColor + "88; -fx-border-radius: 6; -fx-background-radius: 6; "
                + "-fx-font-size: 11px; -fx-font-weight: bold; -fx-padding: 4 9; -fx-cursor: hand;");
        b.setOnAction(e -> Thread.ofVirtual().name("bambu-card-cmd").start(action));
        return b;
    }

    @Override
    public String getServiceName() {
        return "Bambu Lab 3D Print Inspection Watcher";
    }

    @Override
    public List<PluginScheduledTask> getScheduledTasks(NadiaPluginContext context) {
        return List.of(
                new PluginScheduledTask(
                        "bambu-print-inspection",
                        "Inspect active Bambu 3D prints via chamber camera",
                        Duration.ofMinutes(1),
                        () -> BambuRuntime.getOrCreate(context).getInspectionService().inspectActivePrints()
                )
        );
    }

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(
                PluginDiagnosticProbe.of(
                        "bambu_fleet",
                        "Bambu Lab: Configured 3D Printers",
                        PluginDiagnosticCategory.EXTERNAL,
                        "Verifies plugin-local Bambu Lab printer fleet configuration and error store",
                        ctx -> {
                            BambuRuntime rt = BambuRuntime.getOrCreate(ctx);
                            int count = rt.getPrinterStore().findByIgnoredFalse().size();
                            return PluginDiagnosticResult.passed("Bambu Lab runtime initialized (" + count + " active printer(s))");
                        }
                )
        );
    }
}
