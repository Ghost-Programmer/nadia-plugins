package com.nadia.plugin.genealogy.ui;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.plugin.genealogy.GenealogyPlugin;
import com.nadia.plugin.genealogy.model.GedcomDocument;
import com.nadia.plugin.genealogy.model.GedcomPerson;
import com.nadia.plugin.genealogy.service.GedcomAuditService;
import com.nadia.plugin.genealogy.service.GedcomRagIngestionService;
import com.nadia.plugin.genealogy.service.GedcomReportService;
import com.nadia.plugin.genealogy.service.GedcomService;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.Separator;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

import java.io.File;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;

/**
 * Three-pane dockable Genealogy workspace:
 * <ul>
 *   <li><b>Left panel</b>: Live-filterable directory of every individual sorted
 *       {@code Last Name, First Name} with birth/death years and birthplace. Clicking any person
 *       locates, pans/centers the tree to them, and selects them.</li>
 *   <li><b>Center view</b>: Interactive, zoomable/pannable {@link GenealogyTreeCanvas} with
 *       person cards connected to parents and children.</li>
 *   <li><b>Right panel</b>: {@link GenealogyPersonDetailPanel} showing all details for the
 *       selected person and allowing edits and additions.</li>
 * </ul>
 */
public class GenealogyWindowView extends BorderPane {

    private static final String TOOLBAR_BTN_STYLE =
            "-fx-background-color: -input-bg;"
                    + "-fx-text-fill: -text-color;"
                    + "-fx-border-color: -input-border;"
                    + "-fx-border-width: 1;"
                    + "-fx-border-radius: 6;"
                    + "-fx-background-radius: 6;"
                    + "-fx-padding: 5 11;"
                    + "-fx-font-size: 12px;"
                    + "-fx-font-weight: bold;"
                    + "-fx-cursor: hand;";

    private static final String TOOLBAR_BTN_HOVER_STYLE =
            "-fx-background-color: -panel-bg;"
                    + "-fx-text-fill: -text-color;"
                    + "-fx-border-color: -accent-color;"
                    + "-fx-border-width: 1;"
                    + "-fx-border-radius: 6;"
                    + "-fx-background-radius: 6;"
                    + "-fx-padding: 5 11;"
                    + "-fx-font-size: 12px;"
                    + "-fx-font-weight: bold;"
                    + "-fx-cursor: hand;";

    private static final String PRIMARY_BTN_STYLE =
            "-fx-background-color: -accent-color;"
                    + "-fx-text-fill: white;"
                    + "-fx-border-color: transparent;"
                    + "-fx-border-radius: 6;"
                    + "-fx-background-radius: 6;"
                    + "-fx-padding: 5 12;"
                    + "-fx-font-size: 12px;"
                    + "-fx-font-weight: bold;"
                    + "-fx-cursor: hand;";

    private static final String ZOOM_BTN_STYLE =
            "-fx-background-color: -input-bg;"
                    + "-fx-text-fill: -text-color;"
                    + "-fx-border-color: -input-border;"
                    + "-fx-border-width: 1;"
                    + "-fx-border-radius: 5;"
                    + "-fx-background-radius: 5;"
                    + "-fx-padding: 4 9;"
                    + "-fx-min-width: 30;"
                    + "-fx-font-size: 12px;"
                    + "-fx-font-weight: bold;"
                    + "-fx-cursor: hand;";

    private final GedcomService gedcomService;
    private final ObservableList<GedcomPerson> allPeople = FXCollections.observableArrayList();
    private final FilteredList<GedcomPerson> filteredPeople = new FilteredList<>(allPeople, p -> true);

    private final TextField filterField = new TextField();
    private final Label dirCountBadge = new Label("0");
    private final ListView<GedcomPerson> directoryList = new ListView<>(filteredPeople);
    private final GenealogyTreeCanvas treeCanvas = new GenealogyTreeCanvas();
    private final GenealogyPersonDetailPanel detailPanel = new GenealogyPersonDetailPanel();
    private final Label statusLabel = new Label("No GEDCOM file loaded");
    private final Label zoomLabel = new Label("100%");
    private final ProgressBar toolbarProgressBar = new ProgressBar(0);
    private final VBox loadingOverlay = new VBox(10);
    private final Label loadingTitleLabel = new Label("Loading GEDCOM file...");
    private final ProgressBar overlayProgressBar = new ProgressBar(0);
    private final Label loadingDetailLabel = new Label("");
    private final Label loadingCountsLabel = new Label("");

    private Button openBtn;
    private Button makeDefaultBtn;
    private Button saveBtn;
    private Button addPersonBtn;
    private MenuButton reportsBtn;
    private Button analyzeBtn;
    private Button addToRagBtn;

    private String selectedPersonId;
    private boolean syncingSelection = false;
    private boolean loadingInProgress = false;

    public GenealogyWindowView(GedcomService gedcomService, File initialFile) {
        this.gedcomService = gedcomService;
        setStyle("-fx-background-color: -window-bg;");

        setTop(buildToolbar());
        StackPane centerStack = new StackPane(buildMainSplitPane(), buildLoadingOverlay());
        setCenter(centerStack);

        // Wire selection synchronization across Left List <-> Center Tree <-> Right Detail Panel
        directoryList.getSelectionModel().selectedItemProperty().addListener((obs, oldP, newP) -> {
            if (syncingSelection || newP == null) return;
            selectPerson(newP.getId(), true);
        });
        directoryList.setOnMouseClicked(ev -> {
            GedcomPerson sel = directoryList.getSelectionModel().getSelectedItem();
            if (sel != null) {
                selectPerson(sel.getId(), true);
            }
        });

        treeCanvas.setOnPersonSelected(id -> selectPerson(id, false));
        detailPanel.setOnNavigateToPerson(id -> selectPerson(id, true));
        detailPanel.setOnDocumentMutated(this::persistAndRefresh);

        // Listen for external updates (e.g., AI tools reading/modifying the GEDCOM)
        gedcomService.addChangeListener(() -> Platform.runLater(this::refreshFromService));

        // Auto-load the default GEDCOM file whenever the Genealogy view is opened
        sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (oldScene == null && newScene != null) {
                Platform.runLater(this::loadDefaultIfEmpty);
            }
        });

        if (initialFile != null && initialFile.exists()) {
            loadGedcomFile(initialFile.toPath());
        } else {
            refreshFromService();
        }
    }

    private void loadDefaultIfEmpty() {
        if (loadingInProgress) return;
        GedcomDocument doc = gedcomService.getActiveDocument();
        if (doc != null && !doc.getIndividuals().isEmpty()) {
            return;
        }
        Optional<Path> defaultGed = GenealogyPlugin.getDefaultGedcomFile();
        defaultGed.ifPresent(this::loadGedcomFile);
    }

    private HBox buildToolbar() {
        HBox bar = new HBox(8);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(8, 12, 8, 12));
        bar.setStyle("-fx-background-color: -header-bg; -fx-border-color: -window-border; -fx-border-width: 0 0 1 0;");

        openBtn = styledToolbarButton("📂 Open .ged");
        openBtn.setOnAction(e -> promptOpenFile());

        makeDefaultBtn = styledToolbarButton("⭐ Make Default");
        makeDefaultBtn.setOnAction(e -> handleMakeDefault());

        Button newBtn = styledToolbarButton("✨ New Tree");
        newBtn.setOnAction(e -> {
            gedcomService.setActiveDocument(new GedcomDocument());
            selectedPersonId = null;
            refreshFromService();
        });

        saveBtn = styledToolbarButton("💾 Save");
        saveBtn.setOnAction(e -> saveActiveDocument(false));

        Button saveAsBtn = styledToolbarButton("Save As...");
        saveAsBtn.setOnAction(e -> saveActiveDocument(true));

        addPersonBtn = new Button("➕ Add Person");
        addPersonBtn.setStyle(PRIMARY_BTN_STYLE);
        addPersonBtn.setOnAction(e -> showAddPersonDialog());

        reportsBtn = new MenuButton("📄 Reports");
        reportsBtn.setStyle(TOOLBAR_BTN_STYLE);
        reportsBtn.setOnMouseEntered(e -> reportsBtn.setStyle(TOOLBAR_BTN_HOVER_STYLE));
        reportsBtn.setOnMouseExited(e -> reportsBtn.setStyle(TOOLBAR_BTN_STYLE));
        MenuItem descReportItem = new MenuItem("⬇ Descendant Report (Selected Person)...");
        descReportItem.setOnAction(e -> showReportBuilderDialog(GedcomReportService.ReportType.DESCENDANT));
        MenuItem ancReportItem = new MenuItem("⬆ Ancestor Report (Selected Person)...");
        ancReportItem.setOnAction(e -> showReportBuilderDialog(GedcomReportService.ReportType.ANCESTOR));
        reportsBtn.getItems().addAll(descReportItem, ancReportItem);

        analyzeBtn = styledToolbarButton("🔍 Analyze Tree");
        analyzeBtn.setOnAction(e -> handleAnalyzeTree());

        addToRagBtn = styledToolbarButton("🧠 Add to RAG");
        addToRagBtn.setOnAction(e -> handleAddToRag());

        Button zoomOutBtn = new Button("−");
        zoomOutBtn.setStyle(ZOOM_BTN_STYLE);
        zoomOutBtn.setOnAction(e -> {
            treeCanvas.zoomOut();
            updateZoomLabel();
        });

        Button zoomResetBtn = new Button("100%");
        zoomResetBtn.setStyle(ZOOM_BTN_STYLE);
        zoomResetBtn.setOnAction(e -> {
            treeCanvas.resetZoom();
            updateZoomLabel();
        });

        Button zoomInBtn = new Button("+");
        zoomInBtn.setStyle(ZOOM_BTN_STYLE);
        zoomInBtn.setOnAction(e -> {
            treeCanvas.zoomIn();
            updateZoomLabel();
        });

        zoomLabel.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 11.5px; -fx-min-width: 38;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        statusLabel.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 11.5px;");

        toolbarProgressBar.setPrefWidth(130);
        toolbarProgressBar.setPrefHeight(12);
        toolbarProgressBar.setVisible(false);
        toolbarProgressBar.setManaged(false);

        bar.getChildren().addAll(
                openBtn, makeDefaultBtn, newBtn, saveBtn, saveAsBtn,
                new Separator(javafx.geometry.Orientation.VERTICAL),
                addPersonBtn, reportsBtn, analyzeBtn, addToRagBtn,
                new Separator(javafx.geometry.Orientation.VERTICAL),
                zoomOutBtn, zoomResetBtn, zoomInBtn, zoomLabel,
                spacer, toolbarProgressBar, statusLabel
        );
        return bar;
    }

    private static Button styledToolbarButton(String text) {
        Button btn = new Button(text);
        btn.setStyle(TOOLBAR_BTN_STYLE);
        btn.setOnMouseEntered(e -> btn.setStyle(TOOLBAR_BTN_HOVER_STYLE));
        btn.setOnMouseExited(e -> btn.setStyle(TOOLBAR_BTN_STYLE));
        return btn;
    }

    private VBox buildLoadingOverlay() {
        loadingOverlay.setAlignment(Pos.CENTER);
        loadingOverlay.setStyle("-fx-background-color: rgba(15, 23, 42, 0.78);");
        loadingOverlay.setVisible(false);
        loadingOverlay.setManaged(false);

        VBox card = new VBox(10);
        card.setAlignment(Pos.CENTER);
        card.setPadding(new Insets(22, 28, 22, 28));
        card.setMaxWidth(520);
        card.setStyle(
                "-fx-background-color: -panel-bg;"
                        + "-fx-background-radius: 10;"
                        + "-fx-border-color: -accent-color;"
                        + "-fx-border-width: 1.5;"
                        + "-fx-border-radius: 10;"
                        + "-fx-effect: dropshadow(gaussian, rgba(0,0,0,0.45), 18, 0.25, 0, 4);"
        );

        loadingTitleLabel.setStyle("-fx-font-size: 15px; -fx-font-weight: bold; -fx-text-fill: -title-color;");
        overlayProgressBar.setPrefWidth(420);
        overlayProgressBar.setPrefHeight(14);
        loadingDetailLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: -text-muted;");
        loadingCountsLabel.setStyle("-fx-font-size: 12.5px; -fx-font-weight: bold; -fx-text-fill: -accent-color;");

        card.getChildren().addAll(loadingTitleLabel, overlayProgressBar, loadingDetailLabel, loadingCountsLabel);
        loadingOverlay.getChildren().setAll(card);
        return loadingOverlay;
    }

    private SplitPane buildMainSplitPane() {
        // Left Panel: Directory with filter
        VBox leftPane = new VBox(8);
        leftPane.setPadding(new Insets(10));
        leftPane.setMinWidth(230);
        leftPane.setPrefWidth(275);
        leftPane.setStyle("-fx-background-color: -panel-bg; -fx-border-color: -window-border; -fx-border-width: 0 1 0 0;");

        HBox dirHeader = new HBox(8);
        dirHeader.setAlignment(Pos.CENTER_LEFT);
        Label dirTitle = new Label("People Directory");
        dirTitle.setStyle("-fx-font-size: 14px; -fx-font-weight: bold; -fx-text-fill: -title-color;");
        HBox.setHgrow(dirTitle, Priority.ALWAYS);
        dirTitle.setMaxWidth(Double.MAX_VALUE);

        dirCountBadge.setStyle(
                "-fx-background-color: -header-bg;"
                        + "-fx-text-fill: -accent-color;"
                        + "-fx-font-size: 11px;"
                        + "-fx-font-weight: bold;"
                        + "-fx-padding: 2 8;"
                        + "-fx-background-radius: 10;"
                        + "-fx-border-color: -window-border;"
                        + "-fx-border-radius: 10;"
        );
        dirHeader.getChildren().addAll(dirTitle, dirCountBadge);

        filterField.setPromptText("🔍 Filter name, year, or birthplace...");
        filterField.setStyle(
                "-fx-background-color: -input-bg;"
                        + "-fx-text-fill: -text-color;"
                        + "-fx-prompt-text-fill: -text-muted;"
                        + "-fx-border-color: -input-border;"
                        + "-fx-border-radius: 6;"
                        + "-fx-background-radius: 6;"
                        + "-fx-padding: 6 10;"
                        + "-fx-font-size: 12px;"
        );
        filterField.textProperty().addListener((obs, oldV, newV) -> applyDirectoryFilter(newV));

        directoryList.setCellFactory(lv -> new PersonDirectoryCell());
        directoryList.setStyle(
                "-fx-background-color: -panel-bg;"
                        + "-fx-control-inner-background: -panel-bg;"
                        + "-fx-control-inner-background-alt: -panel-bg;"
                        + "-fx-background-insets: 0;"
                        + "-fx-padding: 2 0 2 0;"
                        + "-fx-border-color: transparent;"
        );
        VBox.setVgrow(directoryList, Priority.ALWAYS);

        leftPane.getChildren().addAll(dirHeader, filterField, directoryList);

        // Right Panel sizing
        detailPanel.setMinWidth(270);
        detailPanel.setPrefWidth(340);

        SplitPane split = new SplitPane(leftPane, treeCanvas, detailPanel);
        split.setDividerPositions(0.22, 0.74);
        return split;
    }

    private void applyDirectoryFilter(String query) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        filteredPeople.setPredicate(p -> {
            if (q.isEmpty()) return true;
            return p.displayLastFirst().toLowerCase(Locale.ROOT).contains(q)
                    || p.displayFullName().toLowerCase(Locale.ROOT).contains(q)
                    || p.getBirthYear().contains(q)
                    || p.getDeathYear().contains(q)
                    || p.getBirthPlace().toLowerCase(Locale.ROOT).contains(q)
                    || p.getId().toLowerCase(Locale.ROOT).contains(q);
        });
        updateDirectoryCountBadge();
    }

    private void updateDirectoryCountBadge() {
        int total = allPeople.size();
        int shown = filteredPeople.size();
        if (shown == total) {
            dirCountBadge.setText(String.format("%,d", total));
        } else {
            dirCountBadge.setText(String.format("%,d / %,d", shown, total));
        }
    }

    private void selectPerson(String personId, boolean centerTree) {
        GedcomDocument doc = gedcomService.getActiveDocument();
        GedcomPerson person = doc != null ? doc.getPerson(personId) : null;
        this.selectedPersonId = person != null ? person.getId() : null;

        syncingSelection = true;
        try {
            if (person != null) {
                if (directoryList.getItems().contains(person)) {
                    directoryList.getSelectionModel().select(person);
                    directoryList.scrollTo(person);
                }
            } else {
                directoryList.getSelectionModel().clearSelection();
            }
        } finally {
            syncingSelection = false;
        }

        if (centerTree && selectedPersonId != null) {
            treeCanvas.selectAndCenterPerson(selectedPersonId);
        }
        detailPanel.setPerson(doc, person);
        GenealogyPlugin.updateSelectedPerson(person);
    }

    private void refreshFromService() {
        GedcomDocument doc = gedcomService.getActiveDocument();
        allPeople.setAll(doc.getPeopleSortedLastFirst());
        applyDirectoryFilter(filterField.getText());

        if (selectedPersonId != null && doc.getPerson(selectedPersonId) == null) {
            selectedPersonId = null;
        }
        if (selectedPersonId == null && !allPeople.isEmpty()) {
            selectedPersonId = allPeople.get(0).getId();
        }

        treeCanvas.renderTree(doc, selectedPersonId);
        detailPanel.setPerson(doc, selectedPersonId != null ? doc.getPerson(selectedPersonId) : null);

        String fileLabel = doc.getSourcePath() != null ? doc.getSourcePath().getFileName().toString() : "Unsaved Tree";
        if (!statusLabel.textProperty().isBound()) {
            statusLabel.setText(fileLabel + "  •  " + doc.getIndividuals().size() + " people, " + doc.getFamilies().size() + " families");
        }
    }

    private void promptOpenFile() {
        FileChooser fc = new FileChooser();
        fc.setTitle("Open GEDCOM File");
        fc.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("GEDCOM Files (*.ged, *.gedcom)", "*.ged", "*.gedcom"),
                new FileChooser.ExtensionFilter("All Files", "*.*")
        );
        File file = fc.showOpenDialog(getScene() != null ? getScene().getWindow() : null);
        if (file != null) {
            loadGedcomFile(file.toPath());
        }
    }

    private void handleMakeDefault() {
        GedcomDocument doc = gedcomService.getActiveDocument();
        Path currentPath = doc != null ? doc.getSourcePath() : null;
        if (currentPath == null || !java.nio.file.Files.exists(currentPath)) {
            showError("No GEDCOM File Loaded", "Please open or save a GEDCOM (.ged) file before setting it as the default.");
            return;
        }
        try {
            Path copiedPath = GenealogyPlugin.makeDefaultGedcomFile(currentPath);
            doc.setSourcePath(copiedPath);
            gedcomService.notifyListeners();
            refreshFromService();

            Alert info = new Alert(Alert.AlertType.INFORMATION);
            info.setTitle("Default GEDCOM Set");
            info.setHeaderText("Default GEDCOM File Configured");
            info.setContentText("Copied into Nadia project folder and set as default:\n" + copiedPath.toAbsolutePath());
            if (getScene() != null) {
                if (getScene().getWindow() != null) info.initOwner(getScene().getWindow());
                info.getDialogPane().getStylesheets().addAll(getScene().getStylesheets());
            }
            info.showAndWait();
        } catch (Exception ex) {
            showError("Failed to Set Default GEDCOM", ex.getMessage());
        }
    }

    private void handleAddToRag() {
        GedcomDocument doc = gedcomService.getActiveDocument();
        if (doc == null || doc.getIndividuals().isEmpty()) {
            showError("No Genealogy Data Loaded", "Please open a GEDCOM (.ged) file or add people before ingesting into RAG.");
            return;
        }
        NadiaPluginContext ctx = GenealogyPlugin.getCurrentPluginContext();
        if (ctx == null) {
            showError("RAG Unavailable", "Nadia plugin context is unavailable.");
            return;
        }

        String label = doc.getSourcePath() != null ? doc.getSourcePath().getFileName().toString() : "Genealogy Tree";
        setLoadingState(true, "Ingesting " + label + " into RAG Vector DB...");

        Task<GedcomRagIngestionService.IngestionResult> task = new Task<>() {
            @Override
            protected GedcomRagIngestionService.IngestionResult call() {
                updateProgress(0, 1);
                return GedcomRagIngestionService.ingestDocument(doc, ctx, (pct, msg) -> {
                    updateProgress(pct, 1.0);
                    updateMessage(msg);
                });
            }
        };

        toolbarProgressBar.progressProperty().bind(task.progressProperty());
        overlayProgressBar.progressProperty().bind(task.progressProperty());
        statusLabel.textProperty().bind(task.messageProperty());
        task.messageProperty().addListener((obs, oldMsg, newMsg) -> {
            if (newMsg == null) return;
            int sep = newMsg.indexOf(" — ");
            if (sep > 0) {
                loadingDetailLabel.setText(newMsg.substring(0, sep));
                loadingCountsLabel.setText(newMsg.substring(sep + 3));
            } else {
                loadingDetailLabel.setText(newMsg);
            }
        });

        task.setOnSucceeded(ev -> {
            unbindProgress();
            setLoadingState(false, null);
            refreshFromService();
            GedcomRagIngestionService.IngestionResult res = task.getValue();
            Alert info = new Alert(res.ingestedDocuments() > 0 ? Alert.AlertType.INFORMATION : Alert.AlertType.WARNING);
            info.setTitle("Genealogy RAG Ingestion");
            info.setHeaderText(res.ingestedDocuments() > 0
                    ? "Genealogy Tree Added to RAG Vector Database"
                    : "No Active RAG Vector Store");
            info.setContentText(res.ingestedDocuments() > 0
                    ? String.format("Ingested %,d / %,d connected records (%,d people, %,d families + tree overview) with parent, grandparent, sibling, spouse, child, and grandchild links.",
                    res.ingestedDocuments(), res.totalDocuments(), res.individualsCount(), res.familiesCount())
                    : "Could not ingest records because no RAG vector store is currently active in Nadia.");
            if (getScene() != null) {
                if (getScene().getWindow() != null) info.initOwner(getScene().getWindow());
                info.getDialogPane().getStylesheets().addAll(getScene().getStylesheets());
            }
            info.showAndWait();
        });

        task.setOnFailed(ev -> {
            unbindProgress();
            setLoadingState(false, null);
            refreshFromService();
            Throwable ex = task.getException();
            showError("RAG Ingestion Failed", ex != null ? ex.getMessage() : "Unknown error");
        });

        Thread worker = new Thread(task, "gedcom-rag-ingestor");
        worker.setDaemon(true);
        worker.start();
    }

    private void handleAnalyzeTree() {
        GedcomDocument doc = gedcomService.getActiveDocument();
        if (doc == null || doc.getIndividuals().isEmpty()) {
            showError("No Genealogy Data Loaded", "Please open a GEDCOM (.ged) file before running a Genealogist analysis.");
            return;
        }
        NadiaPluginContext ctx = GenealogyPlugin.getCurrentPluginContext();
        Path projectDir = resolveReportProjectDir(doc);
        String label = doc.getSourcePath() != null ? doc.getSourcePath().getFileName().toString() : "Genealogy Tree";

        setLoadingState(true, "Genealogist Analyzing " + label + "...");

        Task<Path> task = new Task<>() {
            @Override
            protected Path call() throws Exception {
                updateProgress(0, 1);
                return GedcomAuditService.runFullAnalysisAndSave(doc, ctx, projectDir, (pct, msg) -> {
                    updateProgress(pct, 1.0);
                    updateMessage(msg);
                });
            }
        };

        toolbarProgressBar.progressProperty().bind(task.progressProperty());
        overlayProgressBar.progressProperty().bind(task.progressProperty());
        statusLabel.textProperty().bind(task.messageProperty());
        task.messageProperty().addListener((obs, oldMsg, newMsg) -> {
            if (newMsg == null) return;
            int sep = newMsg.indexOf(" — ");
            if (sep > 0) {
                loadingDetailLabel.setText(newMsg.substring(0, sep));
                loadingCountsLabel.setText(newMsg.substring(sep + 3));
            } else {
                loadingDetailLabel.setText(newMsg);
            }
        });

        task.setOnSucceeded(ev -> {
            unbindProgress();
            setLoadingState(false, null);
            refreshFromService();
            Path reportPath = task.getValue();
            if (ctx != null && reportPath != null) {
                ctx.openFile(reportPath.toFile());
            }
            Alert info = new Alert(Alert.AlertType.INFORMATION);
            info.setTitle("Genealogist Analysis Complete");
            info.setHeaderText("GEDCOM Analysis Report Generated");
            info.setContentText("Saved under project and opened:\n" + reportPath.toAbsolutePath());
            if (getScene() != null) {
                if (getScene().getWindow() != null) info.initOwner(getScene().getWindow());
                info.getDialogPane().getStylesheets().addAll(getScene().getStylesheets());
            }
            info.showAndWait();
        });

        task.setOnFailed(ev -> {
            unbindProgress();
            setLoadingState(false, null);
            refreshFromService();
            Throwable ex = task.getException();
            showError("Genealogist Analysis Failed", ex != null ? ex.getMessage() : "Unknown error");
        });

        Thread worker = new Thread(task, "gedcom-genealogist-audit");
        worker.setDaemon(true);
        worker.start();
    }

    private void loadGedcomFile(Path path) {
        setLoadingState(true, "Loading " + path.getFileName() + "...");

        Task<GedcomDocument> task = new Task<>() {
            @Override
            protected GedcomDocument call() throws Exception {
                updateProgress(-1, 1);
                updateMessage("Reading " + path.getFileName() + "...");
                return gedcomService.loadFile(path, (pct, msg) -> {
                    updateProgress(pct, 1.0);
                    updateMessage(msg);
                }, false);
            }
        };

        toolbarProgressBar.progressProperty().bind(task.progressProperty());
        overlayProgressBar.progressProperty().bind(task.progressProperty());
        statusLabel.textProperty().bind(task.messageProperty());
        task.messageProperty().addListener((obs, oldMsg, newMsg) -> {
            if (newMsg == null) return;
            int sep = newMsg.indexOf(" — ");
            if (sep > 0) {
                loadingDetailLabel.setText(newMsg.substring(0, sep));
                loadingCountsLabel.setText(newMsg.substring(sep + 3));
            } else {
                loadingDetailLabel.setText(newMsg);
            }
        });

        task.setOnSucceeded(ev -> {
            unbindProgress();
            GenealogyPlugin.ensureProjectForGedcomFile(path);
            selectedPersonId = null;
            setLoadingState(false, null);
            refreshFromService();
        });

        task.setOnFailed(ev -> {
            unbindProgress();
            setLoadingState(false, null);
            Throwable ex = task.getException();
            showError("Failed to open GEDCOM file", ex != null ? ex.getMessage() : "Unknown error");
            refreshFromService();
        });

        Thread worker = new Thread(task, "gedcom-loader");
        worker.setDaemon(true);
        worker.start();
    }

    private void unbindProgress() {
        toolbarProgressBar.progressProperty().unbind();
        overlayProgressBar.progressProperty().unbind();
        statusLabel.textProperty().unbind();
    }

    private void setLoadingState(boolean loading, String title) {
        this.loadingInProgress = loading;
        if (title != null) {
            loadingTitleLabel.setText(title);
            loadingCountsLabel.setText("People: 0 | Families: 0");
        }
        loadingOverlay.setVisible(loading);
        loadingOverlay.setManaged(loading);
        toolbarProgressBar.setVisible(loading);
        toolbarProgressBar.setManaged(loading);
        if (openBtn != null) openBtn.setDisable(loading);
        if (makeDefaultBtn != null) makeDefaultBtn.setDisable(loading);
        if (saveBtn != null) saveBtn.setDisable(loading);
        if (addPersonBtn != null) addPersonBtn.setDisable(loading);
        if (reportsBtn != null) reportsBtn.setDisable(loading);
        if (analyzeBtn != null) analyzeBtn.setDisable(loading);
        if (addToRagBtn != null) addToRagBtn.setDisable(loading);
    }

    private void saveActiveDocument(boolean saveAs) {
        GedcomDocument doc = gedcomService.getActiveDocument();
        Path target = doc.getSourcePath();
        boolean isNewPath = (target == null || saveAs);
        if (saveAs || target == null) {
            FileChooser fc = new FileChooser();
            fc.setTitle("Save GEDCOM File");
            fc.setInitialFileName(target != null ? target.getFileName().toString() : "family-tree.ged");
            fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("GEDCOM Files (*.ged)", "*.ged"));
            File chosen = fc.showSaveDialog(getScene() != null ? getScene().getWindow() : null);
            if (chosen == null) return;
            target = chosen.toPath();
        }
        try {
            gedcomService.saveFile(doc, target);
            if (isNewPath) {
                GenealogyPlugin.ensureProjectForGedcomFile(target);
            }
            refreshFromService();
        } catch (Exception ex) {
            showError("Failed to save GEDCOM file", ex.getMessage());
        }
    }

    private void showReportBuilderDialog(GedcomReportService.ReportType defaultType) {
        GedcomDocument doc = gedcomService.getActiveDocument();
        GedcomPerson subject = selectedPersonId != null ? doc.getPerson(selectedPersonId) : null;
        if (subject == null) {
            showError("No Person Selected", "Please select a person in the directory or family tree first.");
            return;
        }

        Dialog<Boolean> dialog = new Dialog<>();
        dialog.setTitle("Build Genealogy Report");
        if (getScene() != null) {
            if (getScene().getWindow() != null) dialog.initOwner(getScene().getWindow());
            dialog.getDialogPane().getStylesheets().addAll(getScene().getStylesheets());
        }

        ButtonType buildBtn = new ButtonType("Build Report", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(buildBtn, ButtonType.CANCEL);

        Label subjectLbl = new Label("Subject: " + subject.displayFullName() + " (" + subject.getId() + " — " + subject.getLifeSpanLabel() + ")");
        subjectLbl.setStyle("-fx-font-weight: bold;");

        ComboBox<GedcomReportService.ReportType> typeBox = new ComboBox<>();
        typeBox.getItems().addAll(GedcomReportService.ReportType.DESCENDANT, GedcomReportService.ReportType.ANCESTOR);
        typeBox.setValue(defaultType);
        typeBox.setMaxWidth(Double.MAX_VALUE);

        ComboBox<String> genBox = new ComboBox<>();
        genBox.getItems().addAll("5 generations", "8 generations", "12 generations", "All generations");
        genBox.setValue("8 generations");
        genBox.setMaxWidth(Double.MAX_VALUE);

        CheckBox includeNotesCheck = new CheckBox("Include biographical notes & source citations");
        includeNotesCheck.setSelected(true);

        VBox content = new VBox(10,
                subjectLbl,
                new Label("Report Type:"), typeBox,
                new Label("Maximum Generations:"), genBox,
                includeNotesCheck
        );
        content.setPadding(new Insets(12));
        content.setPrefWidth(380);
        dialog.getDialogPane().setContent(content);

        dialog.setResultConverter(btn -> btn == buildBtn);
        if (!dialog.showAndWait().orElse(false)) {
            return;
        }

        int maxGens = switch (genBox.getValue()) {
            case "5 generations" -> 5;
            case "8 generations" -> 8;
            case "12 generations" -> 12;
            default -> 0;
        };

        try {
            Path targetDir = resolveReportProjectDir(doc);
            Path reportPath = GedcomReportService.saveReportToProject(
                    doc, subject.getId(), typeBox.getValue(), maxGens, includeNotesCheck.isSelected(), targetDir);
            NadiaPluginContext ctx = GenealogyPlugin.getCurrentPluginContext();
            if (ctx != null) {
                ctx.openFile(reportPath.toFile());
            }
            Alert info = new Alert(Alert.AlertType.INFORMATION);
            info.setTitle("Report Generated");
            info.setHeaderText((typeBox.getValue() == GedcomReportService.ReportType.DESCENDANT ? "Descendant" : "Ancestor")
                    + " Report Created");
            info.setContentText("Saved to: " + reportPath.toAbsolutePath());
            if (getScene() != null) {
                if (getScene().getWindow() != null) info.initOwner(getScene().getWindow());
                info.getDialogPane().getStylesheets().addAll(getScene().getStylesheets());
            }
            info.showAndWait();
        } catch (Exception ex) {
            showError("Failed to generate report", ex.getMessage());
        }
    }

    private Path resolveReportProjectDir(GedcomDocument doc) {
        if (doc.getSourcePath() != null) {
            var proj = GenealogyPlugin.ensureProjectForGedcomFile(doc.getSourcePath());
            if (proj.isPresent()) return proj.get();
        }
        NadiaPluginContext ctx = GenealogyPlugin.getCurrentPluginContext();
        if (ctx != null && ctx.getActiveProjectDir().isPresent()) {
            return ctx.getActiveProjectDir().get();
        }
        if (doc.getSourcePath() != null && doc.getSourcePath().getParent() != null) {
            return doc.getSourcePath().getParent();
        }
        return Path.of(System.getProperty("user.home"), ".nadia", "session");
    }

    private void showAddPersonDialog() {
        Dialog<GedcomPerson> dialog = new Dialog<>();
        dialog.setTitle("Add New Person");
        if (getScene() != null) {
            if (getScene().getWindow() != null) dialog.initOwner(getScene().getWindow());
            dialog.getDialogPane().getStylesheets().addAll(getScene().getStylesheets());
        }

        ButtonType addType = new ButtonType("Add Person", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(addType, ButtonType.CANCEL);

        TextField given = new TextField();
        given.setPromptText("Given / First Name");
        TextField surname = new TextField();
        surname.setPromptText("Surname / Last Name");
        ComboBox<String> sex = new ComboBox<>();
        sex.getItems().addAll("M", "F", "X", "U");
        sex.setValue("U");
        TextField birthDate = new TextField();
        birthDate.setPromptText("e.g., 12 MAR 1910");
        TextField birthPlace = new TextField();
        birthPlace.setPromptText("City, State, Country");
        TextField deathDate = new TextField();
        deathDate.setPromptText("Optional death date");

        VBox box = new VBox(8,
                new Label("Given Name:"), given,
                new Label("Surname:"), surname,
                new Label("Sex:"), sex,
                new Label("Birth Date:"), birthDate,
                new Label("Birth Place:"), birthPlace,
                new Label("Death Date:"), deathDate
        );
        box.setPadding(new Insets(10));
        box.setPrefWidth(360);
        dialog.getDialogPane().setContent(box);

        dialog.setResultConverter(btn -> {
            if (btn != addType) return null;
            if (given.getText().isBlank() && surname.getText().isBlank()) return null;
            GedcomDocument doc = gedcomService.getActiveDocument();
            GedcomPerson p = new GedcomPerson(doc.nextIndividualId());
            p.setGivenName(given.getText());
            p.setSurname(surname.getText());
            p.setSex(sex.getValue());
            p.setBirthDate(birthDate.getText());
            p.setBirthPlace(birthPlace.getText());
            p.setDeathDate(deathDate.getText());
            return p;
        });

        Optional<GedcomPerson> result = dialog.showAndWait();
        result.ifPresent(p -> {
            gedcomService.getActiveDocument().putPerson(p);
            selectedPersonId = p.getId();
            persistAndRefresh();
            treeCanvas.selectAndCenterPerson(p.getId());
        });
    }

    private void persistAndRefresh() {
        try {
            gedcomService.saveActiveIfBacked();
        } catch (Exception ex) {
            showError("Failed to auto-save changes to GEDCOM file", ex.getMessage());
        }
        refreshFromService();
    }

    private void updateZoomLabel() {
        zoomLabel.setText(Math.round(treeCanvas.getZoomLevel() * 100) + "%");
    }

    private void showError(String header, String msg) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle("Genealogy");
        alert.setHeaderText(header);
        alert.setContentText(msg);
        if (getScene() != null) {
            if (getScene().getWindow() != null) alert.initOwner(getScene().getWindow());
            alert.getDialogPane().getStylesheets().addAll(getScene().getStylesheets());
        }
        alert.showAndWait();
    }

    /**
     * Custom {@link ListCell} displaying each individual as a themed card with
     * {@code Last Name, First Name}, birth/death years, and birthplace.
     */
    private static final class PersonDirectoryCell extends ListCell<GedcomPerson> {
        private final VBox card = new VBox(3);
        private final HBox topRow = new HBox(6);
        private final Label nameLabel = new Label();
        private final Label yearsLabel = new Label();
        private final Label placeLabel = new Label();

        PersonDirectoryCell() {
            setStyle("-fx-background-color: transparent; -fx-padding: 3 2 3 2;");
            card.setPadding(new Insets(7, 9, 7, 10));
            topRow.setAlignment(Pos.CENTER_LEFT);

            nameLabel.setStyle("-fx-font-weight: bold; -fx-font-size: 12.5px; -fx-text-fill: -text-color;");
            nameLabel.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(nameLabel, Priority.ALWAYS);

            yearsLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: -text-muted;");
            topRow.getChildren().addAll(nameLabel, yearsLabel);

            placeLabel.setStyle("-fx-font-size: 10.5px; -fx-text-fill: -text-muted;");
            placeLabel.setMaxWidth(220);

            card.getChildren().addAll(topRow, placeLabel);

            selectedProperty().addListener((obs, oldSel, newSel) -> applyCardStyle(getItem(), newSel));
        }

        @Override
        protected void updateItem(GedcomPerson p, boolean empty) {
            super.updateItem(p, empty);
            setStyle("-fx-background-color: transparent; -fx-padding: 3 2 3 2;");
            if (empty || p == null) {
                setGraphic(null);
                setText(null);
            } else {
                nameLabel.setText(p.displayLastFirst());
                yearsLabel.setText(p.getLifeSpanLabel());
                if (!p.getBirthPlace().isBlank()) {
                    placeLabel.setText("📍 " + p.getBirthPlace());
                    placeLabel.setVisible(true);
                    placeLabel.setManaged(true);
                } else {
                    placeLabel.setText("");
                    placeLabel.setVisible(false);
                    placeLabel.setManaged(false);
                }
                applyCardStyle(p, isSelected());
                setGraphic(card);
            }
        }

        private void applyCardStyle(GedcomPerson p, boolean selected) {
            if (p == null) return;
            String accent = switch (p.getSex() != null ? p.getSex().toUpperCase() : "U") {
                case "M" -> "#3b82f6";
                case "F" -> "#ec4899";
                case "X" -> "#a855f7";
                default -> "#64748b";
            };
            if (selected) {
                card.setStyle(
                        "-fx-background-color: -header-bg;"
                                + "-fx-background-radius: 7;"
                                + "-fx-border-color: -accent-color, " + accent + ";"
                                + "-fx-border-width: 1.5, 0 0 0 4;"
                                + "-fx-border-radius: 7, 7;"
                );
                nameLabel.setStyle("-fx-font-weight: bold; -fx-font-size: 12.5px; -fx-text-fill: -accent-color;");
            } else {
                card.setStyle(
                        "-fx-background-color: -input-bg;"
                                + "-fx-background-radius: 7;"
                                + "-fx-border-color: -input-border, " + accent + ";"
                                + "-fx-border-width: 1, 0 0 0 3.5;"
                                + "-fx-border-radius: 7, 7;"
                );
                nameLabel.setStyle("-fx-font-weight: bold; -fx-font-size: 12.5px; -fx-text-fill: -text-color;");
            }
        }
    }
}
