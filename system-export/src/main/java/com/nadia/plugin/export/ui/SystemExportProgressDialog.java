package com.nadia.plugin.export.ui;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.ui.CommandPaletteProgressOverlay;
import com.nadia.app.plugin.api.ui.CommandPaletteProgressOverlay.StepStatus;
import com.nadia.plugin.export.model.SystemExportManifest.ExportOptions;
import com.nadia.plugin.export.model.SystemExportManifest.ExportResult;
import com.nadia.plugin.export.service.SystemExportService;
import com.nadia.plugin.export.service.SystemExportService.ExportProgressListener;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

import java.awt.Desktop;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Command-Palette-style modal overlay for configuring and running a full Nadia System Export
 * with real-time step-by-step progress tracking.
 *
 * <p><b>Threading Model:</b> Constructed and displayed on the JavaFX Application Thread; actual
 * archive generation runs on a dedicated virtual thread while marshaling progress updates safely
 * through {@link CommandPaletteProgressOverlay}.</p>
 */
public final class SystemExportProgressDialog {

    /** Host plugin context for overlay mounting, paths, and localization. */
    private final NadiaPluginContext context;
    /** Export execution engine. */
    private final SystemExportService exportService;
    /** Reusable Command-Palette-styled progress overlay. */
    private final CommandPaletteProgressOverlay overlay;
    /** Guard preventing concurrent exports from the same overlay instance. */
    private final AtomicBoolean running = new AtomicBoolean(false);
    /** Output archive path field. */
    private final TextField pathField;
    /** Subsystem inclusion checkboxes. */
    private final CheckBox cbSettings;
    private final CheckBox cbConfig;
    private final CheckBox cbDatabase;
    private final CheckBox cbPlugins;
    private final CheckBox cbSkills;
    private final CheckBox cbStaff;
    /** Footer action buttons. */
    private final Button startButton;
    private final Button openFolderButton;
    private final Button closeButton;
    /** Path of the most recently completed export archive. */
    private volatile Path completedArchivePath;

    /**
     * Creates a new System Export Command-Palette-style progress dialog.
     *
     * @param context       host {@link NadiaPluginContext}
     * @param exportService export execution service
     */
    public SystemExportProgressDialog(NadiaPluginContext context, SystemExportService exportService) {
        this.context = context;
        this.exportService = exportService != null ? exportService : new SystemExportService();

        List<String> localizedSteps = List.of(
                tr("plugin.sysexport.step.inspect", SystemExportService.DEFAULT_STEP_TITLES.get(0)),
                tr("plugin.sysexport.step.settings", SystemExportService.DEFAULT_STEP_TITLES.get(1)),
                tr("plugin.sysexport.step.config", SystemExportService.DEFAULT_STEP_TITLES.get(2)),
                tr("plugin.sysexport.step.database", SystemExportService.DEFAULT_STEP_TITLES.get(3)),
                tr("plugin.sysexport.step.plugins", SystemExportService.DEFAULT_STEP_TITLES.get(4)),
                tr("plugin.sysexport.step.skills", SystemExportService.DEFAULT_STEP_TITLES.get(5)),
                tr("plugin.sysexport.step.staff", SystemExportService.DEFAULT_STEP_TITLES.get(6))
        );

        this.overlay = new CommandPaletteProgressOverlay(
                "📦",
                tr("plugin.sysexport.dialog.title", "System Export"),
                tr("plugin.sysexport.dialog.subtitle",
                        "Package System Settings, configuration files, database, plugins, skills, and staff"),
                localizedSteps
        );

        // Output destination chooser row
        pathField = new TextField(SystemExportService.buildDefaultExportPath(context).toString());
        pathField.setStyle(
                "-fx-background-color: #070b14; -fx-text-fill: #f8fafc; -fx-border-color: #1e293b;"
                        + " -fx-border-radius: 6; -fx-background-radius: 6; -fx-padding: 6 8; -fx-font-size: 12px;");
        HBox.setHgrow(pathField, Priority.ALWAYS);

        Button browseBtn = CommandPaletteProgressOverlay.secondaryPaletteButton(
                tr("plugin.sysexport.btn.browse", "Browse…"), this::chooseOutputFile);
        Label destLabel = new Label(tr("plugin.sysexport.label.destination", "Output Archive:"));
        destLabel.setStyle("-fx-text-fill: #cbd5e1; -fx-font-size: 11.5px; -fx-font-weight: bold;");
        HBox pathRow = new HBox(8, destLabel, pathField, browseBtn);
        pathRow.setAlignment(Pos.CENTER_LEFT);

        // Subsystem toggle checkboxes (all selected by default)
        cbSettings = styledCheckBox(tr("plugin.sysexport.opt.settings", "System Settings"), true);
        cbConfig = styledCheckBox(tr("plugin.sysexport.opt.config", "Config Files"), true);
        cbDatabase = styledCheckBox(tr("plugin.sysexport.opt.database", "Database"), true);
        cbPlugins = styledCheckBox(tr("plugin.sysexport.opt.plugins", "Plugins & Data"), true);
        cbSkills = styledCheckBox(tr("plugin.sysexport.opt.skills", "Skills"), true);
        cbStaff = styledCheckBox(tr("plugin.sysexport.opt.staff", "Staff"), true);

        FlowPane optionsRow = new FlowPane(12, 6, cbSettings, cbConfig, cbDatabase, cbPlugins, cbSkills, cbStaff);
        optionsRow.setPadding(new Insets(2, 0, 2, 0));

        VBox controlsCard = new VBox(8, pathRow, optionsRow);
        controlsCard.setPadding(new Insets(8));
        controlsCard.setStyle(
                "-fx-background-color: #0b1120; -fx-background-radius: 8;"
                        + " -fx-border-color: #1e293b; -fx-border-radius: 8;");
        overlay.setControlsContent(controlsCard);

        // Footer buttons
        startButton = CommandPaletteProgressOverlay.primaryPaletteButton(
                tr("plugin.sysexport.btn.start", "Start System Export"), this::startExport);
        openFolderButton = CommandPaletteProgressOverlay.secondaryPaletteButton(
                tr("plugin.sysexport.btn.open_folder", "Open Folder"), this::openExportFolder);
        openFolderButton.setVisible(false);
        openFolderButton.setManaged(false);
        closeButton = CommandPaletteProgressOverlay.secondaryPaletteButton(
                tr("plugin.sysexport.btn.close", "Close"), overlay::dismiss);

        overlay.setFooterButtons(openFolderButton, startButton, closeButton);
    }

    /**
     * Displays the Command-Palette-style System Export progress dialog on top of Nadia's workspace.
     */
    public void show() {
        overlay.show(context);
    }

    /**
     * Opens a native JavaFX Save dialog so the user can choose the target {@code .zip} file.
     */
    private void chooseOutputFile() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(tr("plugin.sysexport.chooser.title", "Save Nadia System Export Archive"));
        chooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("Nadia System Export (*.zip)", "*.zip"));
        try {
            Path current = Path.of(pathField.getText().trim());
            if (current.getParent() != null && current.getParent().toFile().isDirectory()) {
                chooser.setInitialDirectory(current.getParent().toFile());
            }
            if (current.getFileName() != null) {
                chooser.setInitialFileName(current.getFileName().toString());
            }
        } catch (Exception ignored) {
            // Keep default directory when path text is custom/unusual
        }
        File chosen = chooser.showSaveDialog(overlay.getScene() != null ? overlay.getScene().getWindow() : null);
        if (chosen != null) {
            String path = chosen.getAbsolutePath();
            if (!path.toLowerCase().endsWith(".zip")) {
                path = path + ".zip";
            }
            pathField.setText(path);
        }
    }

    /**
     * Starts the System Export pipeline asynchronously on a virtual thread and streams live step
     * updates to the Command-Palette-style overlay.
     */
    private void startExport() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        String rawPath = pathField.getText() != null ? pathField.getText().trim() : "";
        Path outputPath = rawPath.isBlank()
                ? SystemExportService.buildDefaultExportPath(context)
                : Path.of(rawPath);

        ExportOptions options = new ExportOptions(
                cbSettings.isSelected(),
                cbConfig.isSelected(),
                cbDatabase.isSelected(),
                cbPlugins.isSelected(),
                cbSkills.isSelected(),
                cbStaff.isSelected()
        );

        overlay.resetAllSteps();
        overlay.setCloseable(false);
        setInputsDisabled(true);
        openFolderButton.setVisible(false);
        openFolderButton.setManaged(false);

        Thread.ofVirtual().name("nadia-system-export").start(() -> {
            try {
                ExportResult result = exportService.exportSystem(context, outputPath, options, new ExportProgressListener() {
                    @Override
                    public void onStepStarted(int stepIndex, String detail) {
                        overlay.setStepState(stepIndex, StepStatus.RUNNING, detail);
                    }

                    @Override
                    public void onStepCompleted(int stepIndex, String detail) {
                        overlay.setStepState(stepIndex, StepStatus.COMPLETED, detail);
                    }

                    @Override
                    public void onStepSkipped(int stepIndex, String detail) {
                        overlay.setStepState(stepIndex, StepStatus.SKIPPED, detail);
                    }

                    @Override
                    public void onStepFailed(int stepIndex, String error) {
                        overlay.setStepState(stepIndex, StepStatus.FAILED, error);
                    }

                    @Override
                    public void onOverallProgress(double fraction, String statusText) {
                        overlay.setOverallProgress(fraction, statusText);
                    }

                    @Override
                    public void onLog(String line) {
                        overlay.appendLog(line);
                    }
                });
                completedArchivePath = Path.of(result.outputFilePath());
                Platform.runLater(() -> {
                    openFolderButton.setVisible(true);
                    openFolderButton.setManaged(true);
                    startButton.setText(tr("plugin.sysexport.btn.export_again", "Export Again"));
                });
            } catch (Exception ex) {
                overlay.setOverallProgress(0.0, tr("plugin.sysexport.status.failed", "Export failed: {0}", ex.getMessage()));
            } finally {
                running.set(false);
                overlay.setCloseable(true);
                Platform.runLater(() -> setInputsDisabled(false));
            }
        });
    }

    /**
     * Opens the directory containing the completed export archive in the OS file explorer.
     */
    private void openExportFolder() {
        Path p = completedArchivePath;
        if (p == null || p.getParent() == null) {
            return;
        }
        try {
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(p.getParent().toFile());
            }
        } catch (Exception ignored) {
            // Safe fallback on headless platforms
        }
    }

    /** Enables or disables input controls while an export is actively running. */
    private void setInputsDisabled(boolean disabled) {
        pathField.setDisable(disabled);
        cbSettings.setDisable(disabled);
        cbConfig.setDisable(disabled);
        cbDatabase.setDisable(disabled);
        cbPlugins.setDisable(disabled);
        cbSkills.setDisable(disabled);
        cbStaff.setDisable(disabled);
        startButton.setDisable(disabled);
        closeButton.setDisable(disabled);
    }

    /** Creates a themed checkbox matching the Command Palette card palette. */
    private static CheckBox styledCheckBox(String label, boolean selected) {
        CheckBox cb = new CheckBox(label);
        cb.setSelected(selected);
        cb.setStyle("-fx-text-fill: #e2e8f0; -fx-font-size: 11.5px;");
        return cb;
    }

    /** Resolves a localized string via {@link NadiaPluginContext} with fallback. */
    private String tr(String key, String fallback, Object... args) {
        if (context == null) {
            return fallback;
        }
        String resolved = context.translate(key, args);
        return (resolved == null || resolved.equals(key)) ? fallback : resolved;
    }
}
