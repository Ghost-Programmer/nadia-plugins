package com.nadia.plugin.cleanup.ui;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.ui.CommandPaletteProgressOverlay;
import com.nadia.app.plugin.api.ui.FxUi;
import com.nadia.plugin.cleanup.model.CleanupModels.AccessSortOrder;
import com.nadia.plugin.cleanup.model.CleanupModels.CleanupDirectoryEntry;
import com.nadia.plugin.cleanup.model.CleanupModels.CleanupFileEntry;
import com.nadia.plugin.cleanup.model.CleanupModels.DeletionResult;
import com.nadia.plugin.cleanup.model.CleanupModels.ProjectScanResult;
import com.nadia.plugin.cleanup.service.ProjectCleanupService;
import javafx.application.Platform;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Direct-launch Command-Palette-style modal overlay for inspecting Nadia's Project Files,
 * browsing directories sorted by date last accessed, viewing created/modified/accessed file
 * timestamps, and multi-selecting folders and files across directories for safe deletion.
 *
 * <p><b>Threading Model:</b> JavaFX nodes are constructed and updated on the JavaFX Application
 * Thread; filesystem scanning and deletion run on background virtual threads.</p>
 */
public final class ProjectCleanupDialog extends StackPane {

    /** Human-readable local timestamp format for created, modified, and last-accessed columns. */
    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
            .withZone(ZoneId.systemDefault());

    /** Host plugin context for workspace overlay mounting, paths, notifications, and i18n. */
    private final NadiaPluginContext context;
    /** Filesystem scanning and safe deletion service. */
    private final ProjectCleanupService cleanupService;

    /** Selected directories queued for deletion (persists across directory navigation). */
    private final Set<Path> selectedDirectories = new LinkedHashSet<>();
    /** Selected files queued for deletion (persists across directory navigation). */
    private final Set<Path> selectedFiles = new LinkedHashSet<>();

    /** Left-pane directory list (sorted by date last accessed). */
    private final ListView<DirListItem> directoryList = new ListView<>();
    /** Right-pane file table displaying Created, Modified, Last Accessed, and Size. */
    private final TableView<CleanupFileEntry> fileTable = new TableView<>();
    /** Search filter box filtering both directories and files. */
    private final TextField filterField = new TextField();
    /** Scope selector allowing switch between Active Project and All Project Files (~/.nadia/session). */
    private final ComboBox<ScopeOption> scopeCombo = new ComboBox<>();
    /** Directory sort order toggle button. */
    private final Button sortToggleBtn;
    /** Status and root path banner label. */
    private final Label statusLabel = new Label();
    /** Live selection summary label in the footer. */
    private final Label selectionSummaryLabel = new Label();
    /** Primary destructive delete trigger button. */
    private final Button deleteBtn;
    /** Inline confirmation bar shown before executing permanent deletion. */
    private final HBox confirmBar = new HBox(10);
    /** Inline confirmation prompt text. */
    private final Label confirmLabel = new Label();

    /** Current directory sort order (defaults to oldest accessed first). */
    private AccessSortOrder sortOrder = AccessSortOrder.OLDEST_FIRST;
    /** Most recent filesystem scan result. */
    private volatile ProjectScanResult currentScan;
    /** Active directory filter (null means show all files under root). */
    private String activeDirectoryRelPath = null;
    /** Fallback stage when shown outside a live {@code WorkspaceCanvas}. */
    private Stage fallbackStage;

    /** Scope dropdown item. */
    private record ScopeOption(String label, Path rootPath) {
        @Override
        public String toString() {
            return label;
        }
    }

    /** Wrapper item in the left directory list (either the "All Files" sentinel or a real directory). */
    private record DirListItem(boolean allSentinel, CleanupDirectoryEntry entry) {}

    /**
     * Constructs the Project Cleanup Command-Palette-style dialog.
     *
     * @param context        host {@link NadiaPluginContext}
     * @param cleanupService cleanup service instance
     */
    public ProjectCleanupDialog(NadiaPluginContext context, ProjectCleanupService cleanupService) {
        this.context = context;
        this.cleanupService = cleanupService != null ? cleanupService : new ProjectCleanupService();

        setStyle("-fx-background-color: rgba(4, 7, 15, 0.62);");
        setAlignment(Pos.TOP_CENTER);
        setPadding(new Insets(36, 20, 20, 20));

        VBox modal = new VBox(10);
        modal.setMaxWidth(980);
        modal.setPrefWidth(940);
        modal.setMaxHeight(680);
        modal.setPrefHeight(640);
        modal.setPadding(new Insets(14));
        modal.setStyle(
                "-fx-background-color: #0f172a; -fx-background-radius: 12;"
                        + " -fx-border-color: #38bdf8; -fx-border-width: 1.5; -fx-border-radius: 12;"
                        + " -fx-effect: dropshadow(gaussian, rgba(0,0,0,0.75), 28, 0.25, 0, 10);");

        // 1. Header row matching CommandPaletteOverlay
        HBox headerRow = new HBox(10);
        headerRow.setAlignment(Pos.CENTER_LEFT);
        Label iconLbl = new Label("🧹");
        iconLbl.setStyle("-fx-font-size: 18px;");

        VBox titleCol = new VBox(2);
        Label titleLbl = new Label(tr("plugin.cleanup.dialog.title", "Project Files Cleanup"));
        titleLbl.setStyle("-fx-text-fill: #f8fafc; -fx-font-size: 15px; -fx-font-weight: bold;");
        Label subLbl = new Label(tr("plugin.cleanup.dialog.subtitle",
                "Directories sorted by date last accessed · Inspect created/modified dates · Select folders & files to delete"));
        subLbl.setStyle("-fx-text-fill: #94a3b8; -fx-font-size: 11px;");
        titleCol.getChildren().addAll(titleLbl, subLbl);
        HBox.setHgrow(titleCol, Priority.ALWAYS);

        Button escBtn = new Button("ESC");
        escBtn.setStyle(
                "-fx-background-color: #1e293b; -fx-text-fill: #94a3b8; -fx-font-size: 10px;"
                        + " -fx-font-weight: bold; -fx-padding: 3 8; -fx-background-radius: 4; -fx-cursor: hand;");
        escBtn.setOnAction(_ -> dismiss());
        headerRow.getChildren().addAll(iconLbl, titleCol, escBtn);

        // 2. Toolbar (Scope, Sort by Last Accessed, Search Filter, Refresh)
        Path sessionRoot = this.cleanupService.resolveSessionProjectsRoot(context);
        Optional<Path> activeProjectOpt = context != null ? context.getActiveProjectDir() : Optional.empty();
        scopeCombo.getStyleClass().add("settings-choice-box");
        scopeCombo.setStyle(
                "-fx-background-color: #070b14; -fx-border-color: #1e293b; -fx-border-radius: 6;"
                        + " -fx-background-radius: 6; -fx-font-size: 11.5px;");
        if (activeProjectOpt.isPresent() && !activeProjectOpt.get().toAbsolutePath().normalize().equals(sessionRoot)) {
            Path ap = activeProjectOpt.get().toAbsolutePath().normalize();
            scopeCombo.getItems().add(new ScopeOption(
                    tr("plugin.cleanup.scope.active", "Active Project: {0}", ap.getFileName().toString()), ap));
        }
        scopeCombo.getItems().add(new ScopeOption(
                tr("plugin.cleanup.scope.session", "All Project Files (~/.nadia/session)"), sessionRoot));
        scopeCombo.getSelectionModel().selectFirst();
        scopeCombo.setOnAction(_ -> refreshScan());

        sortToggleBtn = CommandPaletteProgressOverlay.secondaryPaletteButton(
                tr("plugin.cleanup.sort.oldest", "Last Accessed: Oldest First"), this::toggleSortOrder);

        filterField.setPromptText(tr("plugin.cleanup.filter.prompt", "Filter folders or files…"));
        filterField.setStyle(
                "-fx-background-color: #070b14; -fx-text-fill: #f8fafc; -fx-prompt-text-fill: #64748b;"
                        + " -fx-border-color: #1e293b; -fx-border-radius: 6; -fx-background-radius: 6;"
                        + " -fx-padding: 6 8; -fx-font-size: 12px;");
        HBox.setHgrow(filterField, Priority.ALWAYS);
        filterField.textProperty().addListener((_, _, _) -> applyViewFilter());

        Button refreshBtn = CommandPaletteProgressOverlay.secondaryPaletteButton(
                "↻ " + tr("plugin.cleanup.btn.refresh", "Refresh"), this::refreshScan);

        HBox toolbar = new HBox(8, scopeCombo, sortToggleBtn, filterField, refreshBtn);
        toolbar.setAlignment(Pos.CENTER_LEFT);

        statusLabel.setStyle("-fx-text-fill: #94a3b8; -fx-font-size: 11px;");

        // 3. SplitPane: Left = Directories sorted by Last Accessed, Right = Files with Created/Modified/Accessed
        VBox leftPane = buildDirectoryPane();
        VBox rightPane = buildFileTablePane();

        SplitPane splitPane = new SplitPane(leftPane, rightPane);
        splitPane.setDividerPositions(0.37);
        splitPane.setStyle("-fx-background-color: #0b1120; -fx-border-color: #1e293b; -fx-border-radius: 8;");
        VBox.setVgrow(splitPane, Priority.ALWAYS);

        // 4. Inline Confirmation Bar (hidden until Delete Selected is clicked)
        confirmBar.setAlignment(Pos.CENTER_LEFT);
        confirmBar.setPadding(new Insets(8, 10, 8, 10));
        confirmBar.setStyle(
                "-fx-background-color: rgba(239, 68, 68, 0.16); -fx-background-radius: 7;"
                        + " -fx-border-color: rgba(239, 68, 68, 0.55); -fx-border-radius: 7;");
        confirmLabel.setStyle("-fx-text-fill: #fecaca; -fx-font-size: 12px; -fx-font-weight: bold;");
        confirmLabel.setWrapText(true);
        HBox.setHgrow(confirmLabel, Priority.ALWAYS);

        Button confirmDeleteBtn = new Button(tr("plugin.cleanup.btn.confirm_delete", "Confirm Permanent Delete"));
        confirmDeleteBtn.setStyle(
                "-fx-background-color: #dc2626; -fx-text-fill: #ffffff; -fx-font-size: 11.5px;"
                        + " -fx-font-weight: bold; -fx-padding: 5 12; -fx-background-radius: 6; -fx-cursor: hand;");
        confirmDeleteBtn.setOnAction(_ -> executeDeletion());

        Button cancelConfirmBtn = CommandPaletteProgressOverlay.secondaryPaletteButton(
                tr("plugin.cleanup.btn.cancel", "Cancel"), this::hideConfirmBar);

        confirmBar.getChildren().addAll(confirmLabel, confirmDeleteBtn, cancelConfirmBtn);
        confirmBar.setVisible(false);
        confirmBar.setManaged(false);

        // 5. Footer bar: selection summary + Clear + Delete Selected + Close
        selectionSummaryLabel.setStyle("-fx-text-fill: #e2e8f0; -fx-font-size: 12px; -fx-font-weight: bold;");

        Button clearSelBtn = CommandPaletteProgressOverlay.secondaryPaletteButton(
                tr("plugin.cleanup.btn.clear_selection", "Clear Selection"), this::clearSelection);

        deleteBtn = new Button("🗑 " + tr("plugin.cleanup.btn.delete_selected", "Delete Selected…"));
        deleteBtn.setStyle(
                "-fx-background-color: rgba(239, 68, 68, 0.22); -fx-text-fill: #f87171; -fx-font-size: 12px;"
                        + " -fx-font-weight: bold; -fx-padding: 6 14; -fx-background-radius: 6;"
                        + " -fx-border-color: rgba(239, 68, 68, 0.55); -fx-border-radius: 6; -fx-cursor: hand;");
        deleteBtn.setDisable(true);
        deleteBtn.setOnAction(_ -> showConfirmBar());

        Button closeBtn = CommandPaletteProgressOverlay.secondaryPaletteButton(
                tr("plugin.cleanup.btn.close", "Close"), this::dismiss);

        HBox footerRow = new HBox(8, selectionSummaryLabel, FxUi.hSpacer(), clearSelBtn, deleteBtn, closeBtn);
        footerRow.setAlignment(Pos.CENTER_LEFT);

        modal.getChildren().addAll(headerRow, toolbar, statusLabel, splitPane, confirmBar, footerRow);
        getChildren().add(modal);

        // Backdrop click & ESC dismiss
        setOnMouseClicked(e -> {
            if (e.getTarget() == this) {
                dismiss();
            }
        });
        addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.ESCAPE) {
                dismiss();
                e.consume();
            }
        });

        updateSelectionSummary();
    }

    /** Builds the left pane showing project directories sorted by date last accessed. */
    private VBox buildDirectoryPane() {
        Label heading = new Label("📁 " + tr("plugin.cleanup.dirs.heading", "Directories (by Last Accessed)"));
        heading.setStyle("-fx-text-fill: #38bdf8; -fx-font-size: 12px; -fx-font-weight: bold;");

        directoryList.setStyle(
                "-fx-background-color: #070b14; -fx-control-inner-background: #070b14;"
                        + " -fx-border-color: #1e293b; -fx-border-radius: 6;");
        VBox.setVgrow(directoryList, Priority.ALWAYS);
        directoryList.setCellFactory(_ -> new DirectoryCell());
        directoryList.getSelectionModel().selectedItemProperty().addListener((_, _, sel) -> {
            if (sel == null || sel.allSentinel()) {
                activeDirectoryRelPath = null;
            } else {
                activeDirectoryRelPath = sel.entry().relativePath();
            }
            populateFileTable();
        });

        VBox box = new VBox(6, heading, directoryList);
        box.setPadding(new Insets(8));
        box.setStyle("-fx-background-color: #0b1120;");
        return box;
    }

    /** Builds the right pane showing files with Created, Modified, Last Accessed, and Size columns. */
    @SuppressWarnings("unchecked")
    private VBox buildFileTablePane() {
        Label heading = new Label("📄 " + tr("plugin.cleanup.files.heading", "Files"));
        heading.setStyle("-fx-text-fill: #38bdf8; -fx-font-size: 12px; -fx-font-weight: bold;");

        Button selectVisibleBtn = CommandPaletteProgressOverlay.secondaryPaletteButton(
                tr("plugin.cleanup.btn.select_visible", "Select Visible"), this::selectVisibleFiles);
        HBox headerRow = new HBox(8, heading, FxUi.hSpacer(), selectVisibleBtn);
        headerRow.setAlignment(Pos.CENTER_LEFT);

        fileTable.getStyleClass().add("settings-table-view");
        fileTable.setStyle(
                "-fx-background-color: #070b14; -fx-control-inner-background: #070b14;"
                        + " -fx-table-cell-border-color: #1e293b; -fx-border-color: #1e293b; -fx-border-radius: 6;");
        fileTable.setPlaceholder(new Label(tr("plugin.cleanup.files.empty", "No files in this directory.")));
        fileTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        VBox.setVgrow(fileTable, Priority.ALWAYS);

        // Checkbox selection column
        TableColumn<CleanupFileEntry, Boolean> selCol = new TableColumn<>("");
        selCol.setMinWidth(34);
        selCol.setMaxWidth(34);
        selCol.setSortable(false);
        selCol.setCellValueFactory(cell -> new SimpleBooleanProperty(selectedFiles.contains(cell.getValue().path())));
        selCol.setCellFactory(_ -> new TableCell<>() {
            private final CheckBox cb = new CheckBox();
            {
                cb.setOnAction(_ -> {
                    CleanupFileEntry item = getTableRow() != null ? getTableRow().getItem() : null;
                    if (item != null) {
                        if (cb.isSelected()) {
                            selectedFiles.add(item.path());
                        } else {
                            selectedFiles.remove(item.path());
                        }
                        updateSelectionSummary();
                    }
                });
            }

            @Override
            protected void updateItem(Boolean val, boolean empty) {
                super.updateItem(val, empty);
                if (empty || getTableRow() == null || getTableRow().getItem() == null) {
                    setGraphic(null);
                } else {
                    CleanupFileEntry item = getTableRow().getItem();
                    cb.setSelected(selectedFiles.contains(item.path()));
                    setGraphic(cb);
                    setAlignment(Pos.CENTER);
                }
            }
        });

        TableColumn<CleanupFileEntry, String> nameCol = new TableColumn<>(tr("plugin.cleanup.col.name", "File"));
        nameCol.setMinWidth(160);
        nameCol.setCellValueFactory(c -> new SimpleStringProperty(
                activeDirectoryRelPath == null ? c.getValue().relativePath() : c.getValue().name()));
        nameCol.setCellFactory(_ -> new TableCell<>() {
            @Override
            protected void updateItem(String text, boolean empty) {
                super.updateItem(text, empty);
                if (empty || text == null) {
                    setText(null);
                    setTooltip(null);
                } else {
                    setText(text);
                    setStyle("-fx-text-fill: #f8fafc; -fx-font-size: 11.5px;");
                    CleanupFileEntry item = getTableRow() != null ? getTableRow().getItem() : null;
                    if (item != null) {
                        setTooltip(new Tooltip(item.path().toString()));
                    }
                }
            }
        });

        TableColumn<CleanupFileEntry, String> createdCol = new TableColumn<>(tr("plugin.cleanup.col.created", "Created"));
        createdCol.setMinWidth(115);
        createdCol.setCellValueFactory(c -> new SimpleStringProperty(formatInstant(c.getValue().createdAt())));

        TableColumn<CleanupFileEntry, String> modifiedCol = new TableColumn<>(tr("plugin.cleanup.col.modified", "Modified"));
        modifiedCol.setMinWidth(115);
        modifiedCol.setCellValueFactory(c -> new SimpleStringProperty(formatInstant(c.getValue().modifiedAt())));

        TableColumn<CleanupFileEntry, String> accessedCol = new TableColumn<>(tr("plugin.cleanup.col.accessed", "Last Accessed"));
        accessedCol.setMinWidth(115);
        accessedCol.setCellValueFactory(c -> new SimpleStringProperty(formatInstant(c.getValue().lastAccessedAt())));

        TableColumn<CleanupFileEntry, String> sizeCol = new TableColumn<>(tr("plugin.cleanup.col.size", "Size"));
        sizeCol.setMinWidth(74);
        sizeCol.setCellValueFactory(c -> new SimpleStringProperty(ProjectCleanupService.formatBytes(c.getValue().sizeBytes())));

        fileTable.getColumns().addAll(selCol, nameCol, createdCol, modifiedCol, accessedCol, sizeCol);

        VBox box = new VBox(6, headerRow, fileTable);
        box.setPadding(new Insets(8));
        box.setStyle("-fx-background-color: #0b1120;");
        return box;
    }

    /**
     * Displays this dialog directly on top of Nadia's workspace (or fallback stage) and kicks off
     * an immediate background scan of Project Files.
     */
    public void show() {
        Platform.runLater(() -> {
            if (context != null) {
                context.showWorkspaceOverlay(this);
                if (getParent() != null) {
                    requestFocus();
                    refreshScan();
                    return;
                }
            }
            if (fallbackStage == null) {
                fallbackStage = new Stage(StageStyle.TRANSPARENT);
                fallbackStage.initModality(Modality.APPLICATION_MODAL);
                Scene scene = new Scene(this, 1020, 720);
                scene.setFill(Color.TRANSPARENT);
                fallbackStage.setScene(scene);
            }
            fallbackStage.show();
            fallbackStage.toFront();
            requestFocus();
            refreshScan();
        });
    }

    /** Dismisses this overlay from Nadia's workspace or closes the fallback stage. */
    public void dismiss() {
        if (context != null) {
            context.dismissWorkspaceOverlay(this);
        }
        if (fallbackStage != null) {
            fallbackStage.close();
            fallbackStage = null;
        }
    }

    /** Toggles directory sort order between oldest-accessed-first and newest-accessed-first. */
    private void toggleSortOrder() {
        sortOrder = (sortOrder == AccessSortOrder.OLDEST_FIRST)
                ? AccessSortOrder.NEWEST_FIRST
                : AccessSortOrder.OLDEST_FIRST;
        sortToggleBtn.setText(sortOrder == AccessSortOrder.OLDEST_FIRST
                ? tr("plugin.cleanup.sort.oldest", "Last Accessed: Oldest First")
                : tr("plugin.cleanup.sort.newest", "Last Accessed: Newest First"));
        refreshScan();
    }

    /** Scans the currently selected Project Files root on a background virtual thread. */
    private void refreshScan() {
        ScopeOption scope = scopeCombo.getSelectionModel().getSelectedItem();
        Path root = scope != null ? scope.rootPath() : cleanupService.resolveSessionProjectsRoot(context);
        AccessSortOrder activeOrder = sortOrder;
        hideConfirmBar();
        statusLabel.setText(tr("plugin.cleanup.status.scanning", "Scanning {0}…", root.toString()));

        Thread.ofVirtual().name("nadia-project-cleanup-scan").start(() -> {
            try {
                ProjectScanResult scan = cleanupService.scanProjectFiles(root, activeOrder);
                currentScan = scan;
                // Prune any previously selected paths that no longer exist on disk
                selectedDirectories.removeIf(p -> !p.startsWith(scan.rootDir()));
                selectedFiles.removeIf(p -> !p.startsWith(scan.rootDir()));
                Platform.runLater(() -> {
                    statusLabel.setText(tr("plugin.cleanup.status.summary",
                            "Root: {0}  •  {1} folder(s)  •  {2} file(s)  •  {3} total",
                            scan.rootDir().toString(),
                            scan.directories().size(),
                            scan.files().size(),
                            ProjectCleanupService.formatBytes(scan.totalBytes())));
                    applyViewFilter();
                    updateSelectionSummary();
                });
            } catch (Exception ex) {
                Platform.runLater(() -> statusLabel.setText("Error: " + ex.getMessage()));
            }
        });
    }

    /** Applies the current search filter to the left directory list and right file table. */
    private void applyViewFilter() {
        ProjectScanResult scan = currentScan;
        if (scan == null) {
            return;
        }
        String q = filterField.getText() != null ? filterField.getText().trim().toLowerCase(Locale.ROOT) : "";
        List<DirListItem> dirItems = new ArrayList<>();
        dirItems.add(new DirListItem(true, null));
        for (CleanupDirectoryEntry dir : scan.directories()) {
            if (q.isEmpty() || dir.relativePath().toLowerCase(Locale.ROOT).contains(q)) {
                dirItems.add(new DirListItem(false, dir));
            }
        }
        directoryList.getItems().setAll(dirItems);
        if (directoryList.getSelectionModel().getSelectedItem() == null && !dirItems.isEmpty()) {
            directoryList.getSelectionModel().selectFirst();
        }
        populateFileTable();
    }

    /** Populates the right-hand file table for the currently selected directory and search query. */
    private void populateFileTable() {
        ProjectScanResult scan = currentScan;
        if (scan == null) {
            fileTable.getItems().clear();
            return;
        }
        String q = filterField.getText() != null ? filterField.getText().trim().toLowerCase(Locale.ROOT) : "";
        List<CleanupFileEntry> matched = new ArrayList<>();
        for (CleanupFileEntry f : scan.files()) {
            boolean dirMatches = (activeDirectoryRelPath == null)
                    || f.parentRelPath().equals(activeDirectoryRelPath)
                    || f.parentRelPath().startsWith(activeDirectoryRelPath + "/");
            if (!dirMatches) {
                continue;
            }
            if (q.isEmpty() || f.relativePath().toLowerCase(Locale.ROOT).contains(q)) {
                matched.add(f);
            }
        }
        fileTable.getItems().setAll(matched);
    }

    /** Selects all files currently visible in the right-hand file table. */
    private void selectVisibleFiles() {
        for (CleanupFileEntry entry : fileTable.getItems()) {
            selectedFiles.add(entry.path());
        }
        fileTable.refresh();
        updateSelectionSummary();
    }

    /** Clears all selected folders and files. */
    private void clearSelection() {
        selectedDirectories.clear();
        selectedFiles.clear();
        hideConfirmBar();
        directoryList.refresh();
        fileTable.refresh();
        updateSelectionSummary();
    }

    /** Shows the inline permanent-deletion confirmation bar. */
    private void showConfirmBar() {
        int dirCount = selectedDirectories.size();
        int fileCount = selectedFiles.size();
        if (dirCount == 0 && fileCount == 0) {
            return;
        }
        confirmLabel.setText(tr("plugin.cleanup.confirm.prompt",
                "Permanently delete {0} folder(s) and {1} file(s)? This cannot be undone.",
                dirCount, fileCount));
        confirmBar.setVisible(true);
        confirmBar.setManaged(true);
    }

    /** Hides the inline deletion confirmation bar. */
    private void hideConfirmBar() {
        confirmBar.setVisible(false);
        confirmBar.setManaged(false);
    }

    /** Executes deletion of all selected folders and files on a background virtual thread. */
    private void executeDeletion() {
        ProjectScanResult scan = currentScan;
        if (scan == null) {
            return;
        }
        List<Path> targets = new ArrayList<>(selectedDirectories.size() + selectedFiles.size());
        targets.addAll(selectedDirectories);
        targets.addAll(selectedFiles);
        if (targets.isEmpty()) {
            return;
        }

        hideConfirmBar();
        deleteBtn.setDisable(true);
        statusLabel.setText(tr("plugin.cleanup.status.deleting", "Deleting selected items…"));

        Thread.ofVirtual().name("nadia-project-cleanup-delete").start(() -> {
            DeletionResult res = cleanupService.deleteSelected(scan.rootDir(), targets);
            selectedDirectories.clear();
            selectedFiles.clear();
            if (context != null) {
                context.publishActionInboxNotification(
                        res.errors().isEmpty() ? "SUCCESS" : "WARNING",
                        "Project Cleanup",
                        "Project Cleanup Completed",
                        "Deleted " + res.deletedDirectories() + " folder(s) and " + res.deletedFiles()
                                + " file(s), reclaiming " + ProjectCleanupService.formatBytes(res.reclaimedBytes())
                                + (res.errors().isEmpty() ? "." : " (" + res.errors().size() + " error(s))."),
                        "project-cleanup"
                );
            }
            Platform.runLater(() -> {
                refreshScan();
                statusLabel.setText(tr("plugin.cleanup.status.deleted",
                        "Deleted {0} folder(s), {1} file(s) · Freed {2}",
                        res.deletedDirectories(), res.deletedFiles(),
                        ProjectCleanupService.formatBytes(res.reclaimedBytes())));
            });
        });
    }

    /** Updates the footer selection counter and delete button enabled state. */
    private void updateSelectionSummary() {
        int dirs = selectedDirectories.size();
        int files = selectedFiles.size();
        selectionSummaryLabel.setText(tr("plugin.cleanup.selection.summary",
                "Selected: {0} folder(s), {1} file(s)", dirs, files));
        deleteBtn.setDisable(dirs == 0 && files == 0);
    }

    /** Formats an {@link Instant} into local {@code yyyy-MM-dd HH:mm}. */
    private static String formatInstant(Instant instant) {
        if (instant == null || instant.equals(Instant.EPOCH)) {
            return "—";
        }
        return TS_FMT.format(instant);
    }

    /** Resolves a localized string via {@link NadiaPluginContext} with fallback. */
    private String tr(String key, String fallback, Object... args) {
        if (context == null) {
            return fallback;
        }
        String resolved = context.translate(key, args);
        return (resolved == null || resolved.equals(key)) ? fallback : resolved;
    }

    /**
     * Custom {@link ListCell} for the left directory list showing a deletion checkbox, relative
     * folder path, date last accessed, direct file count, and recursive folder size.
     */
    private final class DirectoryCell extends ListCell<DirListItem> {
        @Override
        protected void updateItem(DirListItem item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setText(null);
                setGraphic(null);
                setStyle("-fx-background-color: transparent;");
                return;
            }
            if (item.allSentinel()) {
                Label lbl = new Label("🗂 " + tr("plugin.cleanup.dirs.all", "All Project Files"));
                lbl.setStyle("-fx-text-fill: #38bdf8; -fx-font-size: 12px; -fx-font-weight: bold;");
                lbl.setPadding(new Insets(5, 6, 5, 6));
                setGraphic(lbl);
                setStyle(isSelected()
                        ? "-fx-background-color: #1e293b; -fx-background-radius: 6;"
                        : "-fx-background-color: transparent;");
                return;
            }

            CleanupDirectoryEntry dir = item.entry();
            boolean checked = selectedDirectories.contains(dir.path());

            CheckBox cb = new CheckBox();
            cb.setSelected(checked);
            cb.setOnAction(_ -> {
                if (cb.isSelected()) {
                    selectedDirectories.add(dir.path());
                } else {
                    selectedDirectories.remove(dir.path());
                }
                updateSelectionSummary();
                directoryList.refresh();
            });

            VBox textCol = new VBox(1);
            Label nameLbl = new Label("📁 " + dir.relativePath());
            nameLbl.setStyle("-fx-text-fill: " + (checked ? "#fca5a5" : "#f8fafc")
                    + "; -fx-font-size: 11.5px; -fx-font-weight: bold;");
            Label metaLbl = new Label("Accessed: " + formatInstant(dir.lastAccessedAt())
                    + "  •  " + dir.directFileCount() + " file(s)  •  "
                    + ProjectCleanupService.formatBytes(dir.totalBytes()));
            metaLbl.setStyle("-fx-text-fill: #94a3b8; -fx-font-size: 10px;");
            textCol.getChildren().addAll(nameLbl, metaLbl);
            HBox.setHgrow(textCol, Priority.ALWAYS);

            HBox row = new HBox(8, cb, textCol);
            row.setAlignment(Pos.CENTER_LEFT);
            row.setPadding(new Insets(5, 6, 5, 6));
            setGraphic(row);

            if (checked) {
                setStyle("-fx-background-color: rgba(239, 68, 68, 0.16); -fx-background-radius: 6;");
            } else if (isSelected()) {
                setStyle("-fx-background-color: #1e293b; -fx-background-radius: 6;");
            } else {
                setStyle("-fx-background-color: transparent;");
            }
        }
    }
}
