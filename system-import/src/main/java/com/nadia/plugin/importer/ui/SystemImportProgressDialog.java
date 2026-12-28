package com.nadia.plugin.importer.ui;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.ui.CommandPaletteProgressOverlay;
import com.nadia.app.plugin.api.ui.CommandPaletteProgressOverlay.StepStatus;
import com.nadia.plugin.importer.model.SystemImportModels.ArchiveInspection;
import com.nadia.plugin.importer.model.SystemImportModels.ImportOptions;
import com.nadia.plugin.importer.model.SystemImportModels.ImportResult;
import com.nadia.plugin.importer.service.SystemImportService;
import com.nadia.plugin.importer.service.SystemImportService.ImportProgressListener;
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

import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Command-Palette-style modal overlay for inspecting a Nadia System Export archive, requesting
 * mandatory Action Inbox HITL approval, and watching all 8 System Import steps execute live.
 *
 * <p><b>Action Inbox UX:</b> While paused at Step 2 ({@code AWAITING_APPROVAL}), the overlay
 * surfaces a prominent <b>Open Action Inbox</b> button and automatically expands Nadia's right-side
 * Action Inbox drawer above the backdrop so the user can review and click <b>Approve</b> or
 * <b>Deny</b> without leaving the progress view.</p>
 */
public final class SystemImportProgressDialog {

    /** Host plugin context for overlay mounting, Action Inbox control, and i18n. */
    private final NadiaPluginContext context;
    /** System Import execution service. */
    private final SystemImportService importService;
    /** Shared Command-Palette-styled progress overlay. */
    private final CommandPaletteProgressOverlay overlay;
    /** Guard preventing concurrent imports from the same overlay instance. */
    private final AtomicBoolean active = new AtomicBoolean(false);
    /** Source archive path text field. */
    private final TextField archivePathField;
    /** Inline archive summary preview label populated when an archive is chosen. */
    private final Label previewLabel;
    /** Subsystem restore toggles. */
    private final CheckBox cbConfig;
    private final CheckBox cbSettings;
    private final CheckBox cbDatabase;
    private final CheckBox cbClearDb;
    private final CheckBox cbPlugins;
    private final CheckBox cbSkills;
    private final CheckBox cbStaff;
    /** Footer action buttons. */
    private final Button requestApprovalBtn;
    private final Button openInboxBtn;
    private final Button closeBtn;

    /**
     * Creates a new System Import Command-Palette-style progress dialog.
     *
     * @param context       host {@link NadiaPluginContext}
     * @param importService import execution service
     */
    public SystemImportProgressDialog(NadiaPluginContext context, SystemImportService importService) {
        this.context = context;
        this.importService = importService != null ? importService : new SystemImportService();

        List<String> localizedSteps = List.of(
                tr("plugin.sysimport.step.validate", SystemImportService.DEFAULT_STEP_TITLES.get(0)),
                tr("plugin.sysimport.step.approval", SystemImportService.DEFAULT_STEP_TITLES.get(1)),
                tr("plugin.sysimport.step.config", SystemImportService.DEFAULT_STEP_TITLES.get(2)),
                tr("plugin.sysimport.step.settings", SystemImportService.DEFAULT_STEP_TITLES.get(3)),
                tr("plugin.sysimport.step.database", SystemImportService.DEFAULT_STEP_TITLES.get(4)),
                tr("plugin.sysimport.step.plugins", SystemImportService.DEFAULT_STEP_TITLES.get(5)),
                tr("plugin.sysimport.step.skills", SystemImportService.DEFAULT_STEP_TITLES.get(6)),
                tr("plugin.sysimport.step.staff", SystemImportService.DEFAULT_STEP_TITLES.get(7))
        );

        this.overlay = new CommandPaletteProgressOverlay(
                "📥",
                tr("plugin.sysimport.dialog.title", "System Import"),
                tr("plugin.sysimport.dialog.subtitle",
                        "Validate archive, approve via Action Inbox, and restore Nadia configuration, DB, plugins, skills & staff"),
                localizedSteps
        );

        // Archive selector row
        archivePathField = new TextField();
        archivePathField.setPromptText(tr("plugin.sysimport.prompt.archive", "Select a Nadia System Export (.zip) archive…"));
        archivePathField.setStyle(
                "-fx-background-color: #070b14; -fx-text-fill: #f8fafc; -fx-prompt-text-fill: #64748b;"
                        + " -fx-border-color: #1e293b; -fx-border-radius: 6; -fx-background-radius: 6;"
                        + " -fx-padding: 6 8; -fx-font-size: 12px;");
        HBox.setHgrow(archivePathField, Priority.ALWAYS);

        Button browseBtn = CommandPaletteProgressOverlay.secondaryPaletteButton(
                tr("plugin.sysimport.btn.browse", "Browse…"), this::chooseArchiveFile);
        Label srcLabel = new Label(tr("plugin.sysimport.label.archive", "Export Archive:"));
        srcLabel.setStyle("-fx-text-fill: #cbd5e1; -fx-font-size: 11.5px; -fx-font-weight: bold;");
        HBox pathRow = new HBox(8, srcLabel, archivePathField, browseBtn);
        pathRow.setAlignment(Pos.CENTER_LEFT);

        previewLabel = new Label(tr("plugin.sysimport.preview.empty",
                "🛡 Action Inbox approval is required before any system state is modified."));
        previewLabel.setWrapText(true);
        previewLabel.setStyle("-fx-text-fill: #a78bfa; -fx-font-size: 11px;");

        // Restore options
        cbConfig = styledCheckBox(tr("plugin.sysimport.opt.config", "Config Files"), true);
        cbSettings = styledCheckBox(tr("plugin.sysimport.opt.settings", "System Settings"), true);
        cbDatabase = styledCheckBox(tr("plugin.sysimport.opt.database", "Database"), true);
        cbClearDb = styledCheckBox(tr("plugin.sysimport.opt.clear_db", "Replace Existing DB Rows"), true);
        cbPlugins = styledCheckBox(tr("plugin.sysimport.opt.plugins", "Plugins & Data"), true);
        cbSkills = styledCheckBox(tr("plugin.sysimport.opt.skills", "Skills"), true);
        cbStaff = styledCheckBox(tr("plugin.sysimport.opt.staff", "Staff"), true);

        FlowPane optionsRow = new FlowPane(12, 6, cbConfig, cbSettings, cbDatabase, cbClearDb, cbPlugins, cbSkills, cbStaff);
        optionsRow.setPadding(new Insets(2, 0, 2, 0));

        VBox controlsCard = new VBox(7, pathRow, previewLabel, optionsRow);
        controlsCard.setPadding(new Insets(8));
        controlsCard.setStyle(
                "-fx-background-color: #0b1120; -fx-background-radius: 8;"
                        + " -fx-border-color: #1e293b; -fx-border-radius: 8;");
        overlay.setControlsContent(controlsCard);

        // Footer buttons
        openInboxBtn = CommandPaletteProgressOverlay.approvalPaletteButton(
                "🔔 " + tr("plugin.sysimport.btn.open_inbox", "Open Action Inbox"), () -> {
                    if (context != null) {
                        context.openActionInbox();
                    }
                });
        openInboxBtn.setVisible(false);
        openInboxBtn.setManaged(false);

        requestApprovalBtn = CommandPaletteProgressOverlay.primaryPaletteButton(
                tr("plugin.sysimport.btn.request_import", "Request Approval & Import"), this::startImportFlow);
        closeBtn = CommandPaletteProgressOverlay.secondaryPaletteButton(
                tr("plugin.sysimport.btn.close", "Close"), overlay::dismiss);

        overlay.setFooterButtons(openInboxBtn, requestApprovalBtn, closeBtn);
    }

    /**
     * Displays the Command-Palette-style System Import progress dialog over Nadia's workspace.
     */
    public void show() {
        overlay.show(context);
    }

    /**
     * Opens a native JavaFX Open dialog to choose a Nadia System Export {@code .zip} archive and
     * runs a quick background inspection to preview its contents.
     */
    private void chooseArchiveFile() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(tr("plugin.sysimport.chooser.title", "Select Nadia System Export Archive"));
        chooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("Nadia System Export (*.zip)", "*.zip"));
        if (context != null && context.getNadiaHomeDir() != null) {
            File exportsDir = context.getNadiaHomeDir().resolve("exports").toFile();
            if (exportsDir.isDirectory()) {
                chooser.setInitialDirectory(exportsDir);
            }
        }
        File chosen = chooser.showOpenDialog(overlay.getScene() != null ? overlay.getScene().getWindow() : null);
        if (chosen != null) {
            archivePathField.setText(chosen.getAbsolutePath());
            previewArchiveAsync(chosen.toPath());
        }
    }

    /** Runs a quick non-destructive archive inspection on a virtual thread to update the preview banner. */
    private void previewArchiveAsync(Path archivePath) {
        previewLabel.setText(tr("plugin.sysimport.preview.inspecting", "Inspecting archive & verifying checksums…"));
        Thread.ofVirtual().name("nadia-import-preview").start(() -> {
            try {
                ArchiveInspection info = importService.inspectArchive(archivePath);
                String summary = String.format(
                        "✓ Verified (Nadia v%s) · %d settings · %d configs · %d tables (%d rows) · %d plugins · %d skills · %d staff",
                        info.nadiaVersion(), info.settingsCount(), info.configFileCount(),
                        info.databaseTables().size(), info.databaseRowCount(),
                        info.pluginCount(), info.skillCount(), info.staffCount());
                Platform.runLater(() -> {
                    previewLabel.setStyle("-fx-text-fill: #34d399; -fx-font-size: 11px;");
                    previewLabel.setText(summary);
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    previewLabel.setStyle("-fx-text-fill: #f87171; -fx-font-size: 11px;");
                    previewLabel.setText("✕ " + ex.getMessage());
                });
            }
        });
    }

    /**
     * Validates the selected archive and submits the mandatory Action Inbox approval request,
     * streaming all step transitions into the Command-Palette-style overlay.
     */
    private void startImportFlow() {
        String rawPath = archivePathField.getText() != null ? archivePathField.getText().trim() : "";
        if (rawPath.isBlank()) {
            previewLabel.setStyle("-fx-text-fill: #f59e0b; -fx-font-size: 11px;");
            previewLabel.setText(tr("plugin.sysimport.error.no_file", "Please select an export archive (.zip) first."));
            return;
        }
        if (!active.compareAndSet(false, true)) {
            return;
        }

        Path archivePath = Path.of(rawPath);
        ImportOptions options = new ImportOptions(
                cbConfig.isSelected(),
                cbSettings.isSelected(),
                cbDatabase.isSelected(),
                cbClearDb.isSelected(),
                cbPlugins.isSelected(),
                cbSkills.isSelected(),
                cbStaff.isSelected()
        );

        overlay.resetAllSteps();
        setInputsDisabled(true);
        openInboxBtn.setVisible(false);
        openInboxBtn.setManaged(false);

        Thread.ofVirtual().name("nadia-import-request").start(() -> {
            var future = importService.requestApprovalAndImport(context, archivePath, options, new ImportProgressListener() {
                @Override
                public void onStepStarted(int stepIndex, String detail) {
                    if (stepIndex >= SystemImportService.STEP_CONFIG) {
                        // Lock dismissal once post-approval restore mutations begin
                        overlay.setCloseable(false);
                    }
                    overlay.setStepState(stepIndex, StepStatus.RUNNING, detail);
                }

                @Override
                public void onStepAwaitingApproval(int stepIndex, long inboxItemId, String detail) {
                    overlay.setStepState(stepIndex, StepStatus.AWAITING_APPROVAL, detail, "Action Inbox");
                    Platform.runLater(() -> {
                        openInboxBtn.setVisible(true);
                        openInboxBtn.setManaged(true);
                    });
                    // Automatically open Nadia's Action Inbox right beside this overlay for 1-click approval
                    if (context != null) {
                        context.openActionInbox();
                    }
                }

                @Override
                public void onStepCompleted(int stepIndex, String detail) {
                    overlay.setStepState(stepIndex, StepStatus.COMPLETED, detail);
                    if (stepIndex == SystemImportService.STEP_APPROVAL) {
                        Platform.runLater(() -> {
                            openInboxBtn.setVisible(false);
                            openInboxBtn.setManaged(false);
                        });
                    }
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

                @Override
                public void onImportCompleted(ImportResult result) {
                    finishFlow();
                }

                @Override
                public void onImportDenied() {
                    finishFlow();
                }
            });

            future.whenComplete((_, err) -> {
                if (err != null) {
                    finishFlow();
                }
            });
        });
    }

    /** Re-enables controls and overlay dismissal once an import finishes, fails, or is denied. */
    private void finishFlow() {
        active.set(false);
        overlay.setCloseable(true);
        Platform.runLater(() -> {
            setInputsDisabled(false);
            openInboxBtn.setVisible(false);
            openInboxBtn.setManaged(false);
        });
    }

    /** Enables or disables form inputs while an import workflow is active. */
    private void setInputsDisabled(boolean disabled) {
        archivePathField.setDisable(disabled);
        cbConfig.setDisable(disabled);
        cbSettings.setDisable(disabled);
        cbDatabase.setDisable(disabled);
        cbClearDb.setDisable(disabled);
        cbPlugins.setDisable(disabled);
        cbSkills.setDisable(disabled);
        cbStaff.setDisable(disabled);
        requestApprovalBtn.setDisable(disabled);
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
