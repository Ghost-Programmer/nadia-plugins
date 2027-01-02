package com.nadia.plugin.music.ui;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginChatTurn;
import com.nadia.app.plugin.api.ui.FxUi;
import com.nadia.app.plugin.api.ui.PluginMarkdownRenderer;
import com.nadia.plugin.music.MusicPlugin;
import com.nadia.plugin.music.model.MidiInstrument;
import com.nadia.plugin.music.service.AbcInstrumentPartExtractor;
import com.nadia.plugin.music.service.AudiverisOmrService;
import com.nadia.plugin.music.service.MusicPlaybackService;
import com.nadia.plugin.music.service.MusicSheetPrinter;
import com.nadia.plugin.music.service.MusicianPromptBuilder;
import com.nadia.plugin.music.service.SheetMusicImportService;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.util.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Interactive JavaFX Music Studio workspace for Nadia's {@code music} plugin.
 *
 * <p>Provides:
 * <ul>
 *   <li><b>Musician Prompt Composer</b>: Compose original music by sending a creative prompt
 *       to the {@code Musician} staff specialist with one or more chosen General MIDI instruments
 *       explicitly embedded into the prompt (along with optional style, key, meter, and tempo).</li>
 *   <li><b>ABC Notation Editor &amp; Live Musical Staves Preview</b>: Side-by-side split pane
 *       pairing an editable ABC Notation editor with Nadia's Markdown preview renderer
 *       ({@link PluginMarkdownRenderer}), which renders {@code ```abc} blocks as musical staves.</li>
 *   <li><b>MIDI Playback &amp; Export</b>: Play/Stop via {@code abc2midi} + {@code javax.sound.midi}
 *       with on-the-fly instrument override, plus {@code .abc}, {@code .md}, and {@code .mid} export.</li>
 * </ul>
 * </p>
 *
 * <p><b>Threading:</b> All UI updates run on the JavaFX Application Thread. LLM composition requests
 * and MIDI playback execute asynchronously on virtual threads.</p>
 */
public final class MusicStudioView extends VBox {

    /** SLF4J logger for Music Studio composition and playback diagnostics. */
    private static final Logger logger = LoggerFactory.getLogger(MusicStudioView.class);

    /** Starter sample ABC score shown when no file is open yet. */
    private static final String SAMPLE_ABC = """
            X:1
            T:Morning Breeze
            C:Musician (Nadia)
            M:4/4
            L:1/8
            Q:1/4=116
            K:G
            %%MIDI program 0
            |: G2 B2 d2 g2 | f2 e2 d4 | c2 e2 d2 B2 | A4 G4 |
               B2 d2 g2 b2 | a2 g2 f2 d2 | e2 g2 f2 a2 | g6 z2 :|
            """;

    /** Host Nadia plugin context for chat routing and file operations. */
    private final NadiaPluginContext pluginContext;

    /** Shared MIDI playback and validation service. */
    private final MusicPlaybackService playbackService;

    /** Selected instruments included in the prompt sent to the {@code Musician} staff member. */
    private final List<MidiInstrument> promptInstruments = new ArrayList<>();

    /** Text area for the user's creative composition prompt. */
    private final TextArea promptArea = new TextArea();

    /** Dropdown for picking an instrument to add to the Musician prompt. */
    private final ComboBox<String> addInstrumentCombo = new ComboBox<>();

    /** Chip container displaying the currently chosen prompt instruments with remove buttons. */
    private final FlowPane instrumentChipPane = new FlowPane(6, 6);

    /** Style/genre selector for the Musician prompt. */
    private final ComboBox<String> styleCombo = new ComboBox<>();

    /** Key signature selector for the Musician prompt. */
    private final ComboBox<String> keyCombo = new ComboBox<>();

    /** Time signature selector for the Musician prompt. */
    private final ComboBox<String> meterCombo = new ComboBox<>();

    /** Tempo BPM selector for the Musician prompt. */
    private final ComboBox<String> tempoCombo = new ComboBox<>();

    /** Button submitting the instrument-enriched prompt to the {@code Musician} staff specialist. */
    private final Button composeBtn = new Button("♪ Compose with Musician");

    /** Playback instrument override selector. */
    private final ComboBox<String> playbackInstrumentCombo = new ComboBox<>();

    /** Play/Stop toggle button. */
    private final Button playBtn = new Button("▶ Play");

    /** Status bar label showing composition, playback, and file save updates. */
    private final Label statusLabel = new Label();

    /** Visual composing banner shown while {@code @Musician} is generating ABC notation. */
    private final HBox composingIndicatorBar = new HBox(8);

    /** Live text inside {@link #composingIndicatorBar} showing instruments and elapsed seconds. */
    private final Label composingIndicatorLabel = new Label();

    /** One-second timer updating the elapsed composing duration while a request is in flight. */
    private Timeline composingElapsedTimer;

    /** Wall-clock start timestamp in milliseconds for the active composition request. */
    private long composingStartMillis;

    /** Full multi-instrument ABC notation score currently loaded in Music Studio. */
    private String currentFullAbc = "";

    /** Instrument parts extracted from {@link #currentFullAbc} for per-instrument viewing and printing. */
    private List<AbcInstrumentPartExtractor.InstrumentPart> extractedParts = List.of();

    /** Dropdown allowing users to view the Full Score or filter the live sheet music to a single instrument type/part. */
    private final ComboBox<String> viewInstrumentCombo = new ComboBox<>();

    /** Guard flag preventing re-entrant preview renders while repopulating {@link #viewInstrumentCombo}. */
    private boolean updatingPartSelector = false;

    /** Live Markdown preview container rendering musical staves via {@link PluginMarkdownRenderer}. */
    private final VBox previewHost = new VBox(8);

    /** Right-hand preview TabPane switching between Live Sheet Music Staves and Original Imported Sheet Image. */
    private final TabPane previewTabPane = new TabPane();

    /** Tab displaying the original imported PDF page or PNG/JPG image for side-by-side proofreading. */
    private Tab originalSheetTab;

    /** ImageView rendering the active imported sheet music page. */
    private final ImageView originalSheetImageView = new ImageView();

    /** Label showing the active page index inside the Original Sheet Image tab. */
    private final Label originalPageLabel = new Label("No sheet imported");

    /** Button navigating to the previous original sheet page. */
    private final Button originalPrevBtn = new Button("◀ Prev");

    /** Button navigating to the next original sheet page. */
    private final Button originalNextBtn = new Button("Next ▶");

    /** Label showing current zoom percentage of the original sheet image. */
    private final Label originalZoomLabel = new Label("100%");

    /** Button importing a sheet music PDF/PNG/JPG file. */
    private Button importSheetBtn;

    /** Sheet music rasterizer &amp; image preparation service. */
    private final SheetMusicImportService sheetImportService = new SheetMusicImportService();

    /** Active prepared sheet pages kept for side-by-side review until replaced. */
    private SheetMusicImportService.PreparedSheetPages activeImportedPages;

    /** Current 0-based page index displayed in {@link #originalSheetImageView}. */
    private int originalPageIndex = 0;

    /** Current zoom factor for {@link #originalSheetImageView}. */
    private double originalSheetZoom = 1.0;

    /** Currently loaded {@code .abc} file on disk, or {@code null} for unsaved compositions. */
    private File currentFile;

    /** Active playback indicator for this view. */
    private boolean playing = false;

    /** Playback progress banner shown while Music Studio is playing MIDI audio. */
    private final HBox playbackProgressBanner = new HBox(8);

    /** Linear MIDI playback progress bar ({@code 0.0..1.0}). */
    private final ProgressBar playbackProgressBar = new ProgressBar(0.0);

    /** Live elapsed / total playback timestamp label ({@code m:ss / m:ss}). */
    private final Label playbackTimeLabel = new Label("0:00 / 0:00");

    /** Periodic 100ms timer updating {@link #playbackProgressBar} during playback. */
    private Timeline playbackProgressTimer;

    /**
     * Constructs a new {@code MusicStudioView}.
     *
     * @param pluginContext   host {@link NadiaPluginContext}
     * @param playbackService shared {@link MusicPlaybackService}
     * @param initialFile     optional {@code .abc} file to load immediately
     */
    public MusicStudioView(NadiaPluginContext pluginContext, MusicPlaybackService playbackService, File initialFile) {
        this.pluginContext = pluginContext;
        this.playbackService = playbackService;
        this.currentFile = initialFile;

        setSpacing(10);
        setPadding(new Insets(12));
        setStyle("-fx-background-color: -window-bg;");

        // Initialize default prompt instrument from Nadia property or Acoustic Grand Piano
        MidiInstrument defaultInst = resolveDefaultInstrument();
        promptInstruments.add(defaultInst);

        VBox composerCard = buildComposerCard();
        initComposingIndicatorBar();
        FlowPane toolbar = buildPlaybackAndFileToolbar();
        initPlaybackProgressBanner();
        TabPane sheetTabs = buildSheetPreviewTabs();
        VBox.setVgrow(sheetTabs, Priority.ALWAYS);

        statusLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: -text-muted;");
        updateDefaultStatus();

        getChildren().addAll(composerCard, composingIndicatorBar, toolbar, playbackProgressBanner, sheetTabs, statusLabel);

        // Keep Music Studio synchronized when Musician tools update the active score
        MusicPlugin.setActiveScoreListener(updatedAbc -> Platform.runLater(() -> {
            if (updatedAbc != null && !updatedAbc.isBlank() && !updatedAbc.equals(currentFullAbc)) {
                setActiveScore(updatedAbc);
            }
        }));

        installDragAndDropSupport();
        loadInitialScore(initialFile);
    }

    /**
     * Builds the top card for authoring prompts and choosing instruments sent to the {@code Musician} staff member.
     *
     * @return styled composer card {@link VBox}
     */
    private VBox buildComposerCard() {
        VBox card = new VBox(8);
        card.setStyle("-fx-background-color: -window-bg; -fx-border-color: -window-border; "
                + "-fx-border-radius: 8px; -fx-background-radius: 8px; -fx-padding: 12px;");

        Label title = new Label("♪ Musician Prompt Composer");
        title.setStyle("-fx-font-size: 14px; -fx-font-weight: bold; -fx-text-fill: -title-color;");

        Label subtitle = new Label("Choose one or more instruments below — they are included directly in the prompt sent to the @Musician staff member.");
        subtitle.setWrapText(true);
        subtitle.setStyle("-fx-font-size: 11px; -fx-text-fill: -text-muted;");

        // Prompt input
        promptArea.getStyleClass().add("settings-input");
        promptArea.setPromptText("Describe the music you want Musician to compose (e.g., 'An uplifting Celtic reel in D major with an A and B section')...");
        promptArea.setPrefRowCount(2);
        promptArea.setWrapText(true);

        // Instrument selection row
        HBox instrumentRow = new HBox(8);
        instrumentRow.setAlignment(Pos.CENTER_LEFT);

        Label instLabel = new Label("Instruments for Prompt:");
        instLabel.setStyle("-fx-font-size: 12px; -fx-font-weight: bold; -fx-text-fill: -text-color;");

        addInstrumentCombo.getStyleClass().add("settings-choice-box");
        for (MidiInstrument inst : MidiInstrument.sortedByCategoryAndName()) {
            addInstrumentCombo.getItems().add(inst.toDisplayLabel());
        }
        addInstrumentCombo.setValue(MidiInstrument.VIOLIN.toDisplayLabel());
        addInstrumentCombo.setPrefWidth(270);

        Button addInstBtn = new Button("+ Add Instrument");
        addInstBtn.setStyle("-fx-background-color: -window-border; -fx-text-fill: -text-color; "
                + "-fx-font-size: 11px; -fx-padding: 4px 10px; -fx-background-radius: 4px; -fx-cursor: hand;");
        addInstBtn.setOnAction(_ -> {
            MidiInstrument.findByNameOrProgram(addInstrumentCombo.getValue()).ifPresent(inst -> {
                if (!promptInstruments.contains(inst)) {
                    promptInstruments.add(inst);
                    refreshInstrumentChips();
                }
            });
        });

        Button clearInstBtn = new Button("Clear");
        clearInstBtn.setStyle("-fx-background-color: transparent; -fx-border-color: -window-border; "
                + "-fx-text-fill: -text-muted; -fx-font-size: 11px; -fx-padding: 4px 8px; -fx-background-radius: 4px; -fx-cursor: hand;");
        clearInstBtn.setOnAction(_ -> {
            promptInstruments.clear();
            refreshInstrumentChips();
        });

        instrumentRow.getChildren().addAll(instLabel, addInstrumentCombo, addInstBtn, clearInstBtn);

        refreshInstrumentChips();

        // Musical parameters + Compose action row (wrapping FlowPane so Compose button is never clipped)
        FlowPane paramsRow = new FlowPane(10, 6);
        paramsRow.setAlignment(Pos.CENTER_LEFT);

        styleCombo.getStyleClass().add("settings-choice-box");
        styleCombo.getItems().addAll("Auto", "Classical", "Baroque", "Celtic / Folk", "Jazz", "Blues", "Cinematic", "Pop / Rock", "Waltz", "Ambient", "Chiptune");
        styleCombo.setValue("Auto");
        styleCombo.setTooltip(new Tooltip("Genre or musical style"));

        keyCombo.getStyleClass().add("settings-choice-box");
        keyCombo.getItems().addAll("Auto", "C", "G", "D", "A", "E", "F", "Bb", "Eb", "Am", "Em", "Dm", "Bm", "Gm");
        keyCombo.setValue("Auto");
        keyCombo.setTooltip(new Tooltip("Key signature"));

        meterCombo.getStyleClass().add("settings-choice-box");
        meterCombo.getItems().addAll("Auto", "4/4", "3/4", "6/8", "2/4", "9/8", "12/8");
        meterCombo.setValue("Auto");
        meterCombo.setTooltip(new Tooltip("Time signature"));

        tempoCombo.getStyleClass().add("settings-choice-box");
        tempoCombo.getItems().addAll("Auto", "72", "90", "108", "120", "136", "152", "170");
        tempoCombo.setValue("Auto");
        tempoCombo.setTooltip(new Tooltip("Tempo (BPM)"));

        composeBtn.setMinWidth(Region.USE_PREF_SIZE);
        composeBtn.setStyle("-fx-background-color: -accent-color; -fx-text-fill: #ffffff; "
                + "-fx-font-size: 12px; -fx-font-weight: bold; -fx-padding: 6px 14px; -fx-background-radius: 6px; -fx-cursor: hand;");
        composeBtn.setOnAction(_ -> handleComposeWithMusician());

        paramsRow.getChildren().addAll(
                labeledControl("Style:", styleCombo),
                labeledControl("Key:", keyCombo),
                labeledControl("Meter:", meterCombo),
                labeledControl("BPM:", tempoCombo),
                composeBtn
        );

        card.getChildren().addAll(title, subtitle, promptArea, instrumentRow, instrumentChipPane, paramsRow);
        return card;
    }

    /**
     * Rebuilds the visual instrument chip pills shown beneath the instrument selector.
     */
    private void refreshInstrumentChips() {
        instrumentChipPane.getChildren().clear();
        if (promptInstruments.isEmpty()) {
            Label empty = new Label("Composer's choice (no instruments locked)");
            empty.setStyle("-fx-font-size: 11px; -fx-text-fill: -text-muted; -fx-font-style: italic;");
            instrumentChipPane.getChildren().add(empty);
            return;
        }
        for (MidiInstrument inst : new ArrayList<>(promptInstruments)) {
            HBox chip = new HBox(6);
            chip.setAlignment(Pos.CENTER_LEFT);
            chip.setStyle("-fx-background-color: rgba(99, 102, 241, 0.18); -fx-border-color: rgba(99, 102, 241, 0.45); "
                    + "-fx-border-width: 1px; -fx-border-radius: 12px; -fx-background-radius: 12px; -fx-padding: 2px 8px;");
            Label name = new Label(inst.toDisplayLabel());
            name.setStyle("-fx-font-size: 11px; -fx-text-fill: -text-color;");
            Button removeBtn = new Button("×");
            removeBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: #f87171; -fx-font-size: 11px; "
                    + "-fx-font-weight: bold; -fx-padding: 0 2px; -fx-cursor: hand;");
            removeBtn.setOnAction(_ -> {
                promptInstruments.remove(inst);
                refreshInstrumentChips();
            });
            chip.getChildren().addAll(name, removeBtn);
            instrumentChipPane.getChildren().add(chip);
        }
    }

    /**
     * Builds the playback, per-instrument view selector, print, and file I/O toolbar.
     *
     * @return styled wrapping toolbar {@link FlowPane}
     */
    private FlowPane buildPlaybackAndFileToolbar() {
        FlowPane bar = new FlowPane(8, 6);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(6, 10, 6, 10));
        bar.setStyle("-fx-background-color: -window-bg; -fx-border-color: -window-border; "
                + "-fx-border-radius: 6px; -fx-background-radius: 6px;");

        viewInstrumentCombo.getStyleClass().add("settings-choice-box");
        viewInstrumentCombo.getItems().add("Full Score (All Instruments)");
        viewInstrumentCombo.setValue("Full Score (All Instruments)");
        viewInstrumentCombo.setPrefWidth(235);
        viewInstrumentCombo.setTooltip(new Tooltip("View the full score or isolate a single instrument part"));
        viewInstrumentCombo.setOnAction(_ -> {
            if (!updatingPartSelector) {
                renderSheetPreview();
            }
        });

        playbackInstrumentCombo.getStyleClass().add("settings-choice-box");
        playbackInstrumentCombo.getItems().add("Score Default Instrument");
        for (MidiInstrument inst : MidiInstrument.sortedByCategoryAndName()) {
            playbackInstrumentCombo.getItems().add(inst.toDisplayLabel());
        }
        playbackInstrumentCombo.setValue("Score Default Instrument");
        playbackInstrumentCombo.setPrefWidth(240);
        playbackInstrumentCombo.setTooltip(new Tooltip("Optional instrument override for playback & MIDI export"));

        applyPlayButtonStyle(false);
        playBtn.setOnAction(_ -> handlePlayOrStop());

        Button printBtn = new Button("Print");
        printBtn.setTooltip(new Tooltip("Print full score, a single instrument part, or separate sheets per instrument"));
        printBtn.setStyle("-fx-background-color: rgba(16, 185, 129, 0.18); -fx-border-color: rgba(16, 185, 129, 0.50); "
                + "-fx-border-width: 1px; -fx-text-fill: #6ee7b7; -fx-font-size: 11px; -fx-font-weight: bold; "
                + "-fx-padding: 4px 10px; -fx-background-radius: 4px; -fx-cursor: hand;");
        printBtn.setOnAction(_ -> handlePrintSheetMusic());

        Button sampleBtn = secondaryButton("Sample Tune", _ -> setActiveScore(SAMPLE_ABC));
        importSheetBtn = new Button("Import PDF / Image");
        importSheetBtn.setTooltip(new Tooltip("Import sheet music from .pdf, .png, or .jpg and transcribe to ABC Notation via @Musician"));
        importSheetBtn.setStyle("-fx-background-color: rgba(99, 102, 241, 0.22); -fx-border-color: rgba(99, 102, 241, 0.55); "
                + "-fx-border-width: 1px; -fx-text-fill: -title-color; -fx-font-size: 11px; -fx-font-weight: bold; "
                + "-fx-padding: 4px 10px; -fx-background-radius: 4px; -fx-cursor: hand;");
        importSheetBtn.setOnAction(_ -> handleImportSheetMusicPrompt(null));
        Button loadBtn = secondaryButton("Load .abc", _ -> handleLoadAbcFile());
        Button saveAbcBtn = secondaryButton("Save .abc", _ -> handleSaveScore(false));
        Button saveMdBtn = secondaryButton("Save .md", _ -> handleSaveScore(true));
        Button exportMidBtn = secondaryButton("Export .mid", _ -> handleExportMidi());

        bar.getChildren().addAll(
                labeledControl("View:", viewInstrumentCombo),
                labeledControl("Playback:", playbackInstrumentCombo),
                playBtn,
                printBtn,
                importSheetBtn,
                sampleBtn,
                loadBtn,
                saveAbcBtn,
                saveMdBtn,
                exportMidBtn
        );
        return bar;
    }

    /**
     * Builds the full-width sheet music {@link TabPane} (Live Sheet Music Staves + Original Sheet Image).
     * Raw ABC notation remains accessible via the {@code ABC Code} toggle inside the Live Sheet Music panel.
     *
     * @return configured {@link TabPane}
     */
    private TabPane buildSheetPreviewTabs() {
        VBox stavesWrapper = new VBox(6);
        stavesWrapper.setPadding(new Insets(8));
        stavesWrapper.setStyle("-fx-background-color: -window-bg;");

        previewHost.setFillWidth(true);
        ScrollPane previewScroll = new ScrollPane(previewHost);
        previewScroll.setFitToWidth(true);
        previewScroll.setStyle("-fx-background-color: -window-bg; -fx-background: -window-bg;");
        VBox.setVgrow(previewScroll, Priority.ALWAYS);
        stavesWrapper.getChildren().add(previewScroll);

        Tab stavesTab = new Tab("♪ Live Sheet Music (Staves)", stavesWrapper);
        stavesTab.setClosable(false);

        VBox originalSheetPane = buildOriginalSheetViewerPane();
        originalSheetTab = new Tab("📄 Original Sheet Image", originalSheetPane);
        originalSheetTab.setClosable(false);

        previewTabPane.getStyleClass().addAll("wave5-tab-pane", "settings-tab-pane");
        previewTabPane.getTabs().setAll(stavesTab, originalSheetTab);
        return previewTabPane;
    }

    /**
     * Updates the active full ABC score, extracts per-instrument parts into {@link #viewInstrumentCombo},
     * and refreshes the live sheet music preview.
     *
     * @param fullAbc complete ABC notation score
     */
    private void setActiveScore(String fullAbc) {
        currentFullAbc = fullAbc != null ? fullAbc.trim() : "";
        extractedParts = AbcInstrumentPartExtractor.extractParts(currentFullAbc);

        updatingPartSelector = true;
        try {
            String previousSelection = viewInstrumentCombo.getValue();
            viewInstrumentCombo.getItems().clear();
            viewInstrumentCombo.getItems().add("Full Score (All Instruments)");
            for (AbcInstrumentPartExtractor.InstrumentPart part : extractedParts) {
                viewInstrumentCombo.getItems().add(part.displayLabel());
            }
            if (previousSelection != null && viewInstrumentCombo.getItems().contains(previousSelection)) {
                viewInstrumentCombo.setValue(previousSelection);
            } else {
                viewInstrumentCombo.setValue("Full Score (All Instruments)");
            }
        } finally {
            updatingPartSelector = false;
        }
        renderSheetPreview();
    }

    /**
     * Returns the ABC score matching the active {@link #viewInstrumentCombo} selection
     * (either the full ensemble score or the isolated instrument part).
     *
     * @return ABC notation string to display or play
     */
    private String getActiveDisplayedAbc() {
        String selected = viewInstrumentCombo.getValue();
        if (selected != null && !"Full Score (All Instruments)".equals(selected)) {
            for (AbcInstrumentPartExtractor.InstrumentPart part : extractedParts) {
                if (selected.equals(part.displayLabel())) {
                    return part.abcScore();
                }
            }
        }
        return currentFullAbc;
    }

    /**
     * Opens a themed Print Sheet Music dialog allowing the user to print the full score,
     * a single instrument part, or separate sheet music pages for every instrument in the score.
     */
    private void handlePrintSheetMusic() {
        if (currentFullAbc == null || currentFullAbc.isBlank()) {
            statusLabel.setText("No sheet music loaded to print.");
            return;
        }
        Dialog<ButtonType> dialog = new Dialog<>();
        FxUi.configureDialog(
                dialog,
                getScene() != null ? getScene().getWindow() : null,
                getScene(),
                "Print Sheet Music",
                "Choose which instrument part(s) to print"
        );
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

        ComboBox<String> printScopeCombo = new ComboBox<>();
        printScopeCombo.getStyleClass().add("settings-choice-box");
        printScopeCombo.setPrefWidth(320);

        String fullOpt = "Full Score (All Instruments Together)";
        String allPartsOpt = "All Instrument Parts (Separate Pages per Instrument)";
        printScopeCombo.getItems().add(fullOpt);
        if (extractedParts.size() > 1) {
            printScopeCombo.getItems().add(allPartsOpt);
        }
        for (AbcInstrumentPartExtractor.InstrumentPart part : extractedParts) {
            printScopeCombo.getItems().add("Part: " + part.displayLabel());
        }

        // Default to currently viewed instrument part if user is viewing a single part
        String currentView = viewInstrumentCombo.getValue();
        if (currentView != null && !"Full Score (All Instruments)".equals(currentView)
                && printScopeCombo.getItems().contains("Part: " + currentView)) {
            printScopeCombo.setValue("Part: " + currentView);
        } else {
            printScopeCombo.setValue(fullOpt);
        }

        VBox content = new VBox(8);
        content.setPadding(new Insets(12));
        Label lbl = new Label("Print Scope / Instrument:");
        lbl.setStyle("-fx-text-fill: -text-color; -fx-font-weight: bold;");
        Label hint = new Label("Prints crisp vector musical staves. Selecting 'All Instrument Parts' starts each instrument on a new page.");
        hint.setWrapText(true);
        hint.setMaxWidth(340);
        hint.setStyle("-fx-font-size: 11px; -fx-text-fill: -text-muted;");
        content.getChildren().addAll(lbl, printScopeCombo, hint);

        dialog.getDialogPane().setContent(content);
        var res = dialog.showAndWait();
        if (res.isEmpty() || res.get() != ButtonType.OK) {
            return;
        }

        String choice = printScopeCombo.getValue();
        List<AbcInstrumentPartExtractor.InstrumentPart> partsToPrint;
        if (allPartsOpt.equals(choice)) {
            partsToPrint = extractedParts;
        } else if (choice != null && choice.startsWith("Part: ")) {
            String targetLabel = choice.substring("Part: ".length());
            partsToPrint = extractedParts.stream()
                    .filter(p -> targetLabel.equals(p.displayLabel()))
                    .toList();
        } else {
            partsToPrint = List.of(new AbcInstrumentPartExtractor.InstrumentPart(
                    "ALL", "Full Score (All Instruments)", "", null, currentFullAbc));
        }

        statusLabel.setText("Preparing print job (" + choice + ")...");
        MusicSheetPrinter.printParts(
                partsToPrint,
                getScene() != null ? getScene().getWindow() : null,
                msg -> Platform.runLater(() -> statusLabel.setText(msg))
        );
    }

    /**
     * Builds the Phase 2 side-by-side Original Sheet Image viewer tab for visual proofreading
     * against the ABC editor and rendered staves.
     *
     * @return configured original sheet viewer {@link VBox}
     */
    private VBox buildOriginalSheetViewerPane() {
        VBox container = new VBox(8);
        container.setPadding(new Insets(8));
        container.setStyle("-fx-background-color: -window-bg;");

        HBox navBar = new HBox(8);
        navBar.setAlignment(Pos.CENTER_LEFT);
        navBar.setPadding(new Insets(4, 8, 4, 8));
        navBar.setStyle("-fx-background-color: -window-bg; -fx-border-color: -window-border; "
                + "-fx-border-radius: 6px; -fx-background-radius: 6px;");

        originalPrevBtn.setStyle("-fx-background-color: -window-border; -fx-text-fill: -text-color; "
                + "-fx-font-size: 11px; -fx-padding: 3px 8px; -fx-background-radius: 4px; -fx-cursor: hand;");
        originalPrevBtn.setDisable(true);
        originalPrevBtn.setOnAction(_ -> showOriginalSheetPage(originalPageIndex - 1));

        originalPageLabel.setStyle("-fx-font-size: 11px; -fx-font-weight: bold; -fx-text-fill: -title-color;");

        originalNextBtn.setStyle("-fx-background-color: -window-border; -fx-text-fill: -text-color; "
                + "-fx-font-size: 11px; -fx-padding: 3px 8px; -fx-background-radius: 4px; -fx-cursor: hand;");
        originalNextBtn.setDisable(true);
        originalNextBtn.setOnAction(_ -> showOriginalSheetPage(originalPageIndex + 1));

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button zoomOutBtn = secondaryButton("-", _ -> applyOriginalSheetZoom(originalSheetZoom - 0.2));
        originalZoomLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: -text-muted;");
        Button zoomInBtn = secondaryButton("+", _ -> applyOriginalSheetZoom(originalSheetZoom + 0.2));
        Button resetZoomBtn = secondaryButton("100%", _ -> applyOriginalSheetZoom(1.0));

        navBar.getChildren().addAll(
                originalPrevBtn, originalPageLabel, originalNextBtn,
                spacer, zoomOutBtn, originalZoomLabel, zoomInBtn, resetZoomBtn
        );

        originalSheetImageView.setPreserveRatio(true);
        originalSheetImageView.setSmooth(true);
        ScrollPane imageScroll = new ScrollPane(originalSheetImageView);
        imageScroll.setPannable(true);
        imageScroll.setStyle("-fx-background-color: -window-bg; -fx-background: -window-bg;");
        VBox.setVgrow(imageScroll, Priority.ALWAYS);

        container.getChildren().addAll(navBar, imageScroll);
        return container;
    }

    /**
     * Installs drag-and-drop handlers allowing users to drop {@code .pdf}, {@code .png}, or {@code .jpg}
     * sheet music files directly onto Music Studio.
     */
    private void installDragAndDropSupport() {
        setOnDragOver(event -> {
            if (event.getDragboard().hasFiles()) {
                boolean supported = event.getDragboard().getFiles().stream()
                        .anyMatch(f -> SheetMusicImportService.isSupportedFile(f.toPath()));
                if (supported) {
                    event.acceptTransferModes(TransferMode.COPY);
                }
            }
            event.consume();
        });
        setOnDragDropped(event -> {
            boolean success = false;
            if (event.getDragboard().hasFiles()) {
                for (File f : event.getDragboard().getFiles()) {
                    if (SheetMusicImportService.isSupportedFile(f.toPath())) {
                        handleImportSheetMusicPrompt(f);
                        success = true;
                        break;
                    }
                }
            }
            event.setDropCompleted(success);
            event.consume();
        });
    }

    /**
     * Prompts the user to pick a {@code .pdf}, {@code .png}, or {@code .jpg} sheet music file (if not
     * already dropped), configure optional page range and instrument override, and transcribe it to ABC Notation.
     *
     * @param preselectedFile optional file from drag-and-drop, or {@code null} to open a {@link FileChooser}
     */
    private void handleImportSheetMusicPrompt(File preselectedFile) {
        File chosen = preselectedFile;
        if (chosen == null) {
            FileChooser chooser = new FileChooser();
            chooser.setTitle("Import Sheet Music (PDF, PNG, JPG)");
            chooser.getExtensionFilters().addAll(
                    new FileChooser.ExtensionFilter("Sheet Music Files (*.pdf, *.png, *.jpg, *.jpeg)", "*.pdf", "*.png", "*.jpg", "*.jpeg"),
                    new FileChooser.ExtensionFilter("PDF Documents (*.pdf)", "*.pdf"),
                    new FileChooser.ExtensionFilter("Images (*.png, *.jpg, *.jpeg)", "*.png", "*.jpg", "*.jpeg")
            );
            chosen = chooser.showOpenDialog(getScene() != null ? getScene().getWindow() : null);
        }
        if (chosen == null || !chosen.isFile()) {
            return;
        }
        boolean isPdf = chosen.getName().toLowerCase().endsWith(".pdf");

        NadiaPluginContext ctx = pluginContext != null ? pluginContext : MusicPlugin.getCurrentPluginContext();
        AudiverisOmrService omrProbe = new AudiverisOmrService(ctx, playbackService);
        boolean audiverisDetected = omrProbe.isAudiverisAvailable();

        Dialog<ButtonType> dialog = new Dialog<>();
        FxUi.configureDialog(
                dialog,
                getScene() != null ? getScene().getWindow() : null,
                getScene(),
                "Import Sheet Music to ABC Notation",
                "Convert " + chosen.getName() + " into playable ABC Notation"
        );
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(12));

        ComboBox<String> engineCombo = new ComboBox<>();
        engineCombo.getStyleClass().add("settings-choice-box");
        String autoLabel = audiverisDetected
                ? "Auto (Audiveris OMR detected)"
                : "Auto (Vision AI fallback — Audiveris not installed)";
        engineCombo.getItems().addAll(autoLabel, "Vision AI (@Musician)", "Audiveris OMR (MusicXML)");
        AudiverisOmrService.SheetImportEngine configuredEngine = omrProbe.resolveConfiguredEngine();
        engineCombo.setValue(switch (configuredEngine) {
            case VISION_LLM -> "Vision AI (@Musician)";
            case AUDIVERIS -> "Audiveris OMR (MusicXML)";
            case AUTO -> autoLabel;
        });
        engineCombo.setPrefWidth(290);

        TextField pageRangeField = new TextField("All");
        pageRangeField.getStyleClass().add("settings-input");
        pageRangeField.setPromptText("All or e.g. 1-3, 5");
        pageRangeField.setDisable(!isPdf);

        ComboBox<String> instCombo = new ComboBox<>();
        instCombo.getStyleClass().add("settings-choice-box");
        instCombo.getItems().add("Auto-detect from Sheet");
        for (MidiInstrument inst : MidiInstrument.sortedByCategoryAndName()) {
            instCombo.getItems().add(inst.toDisplayLabel());
        }
        instCombo.setValue("Auto-detect from Sheet");
        instCombo.setPrefWidth(290);

        Label engineLbl = new Label("OMR Engine:");
        engineLbl.setStyle("-fx-text-fill: -text-color;");
        Label pageLbl = new Label("PDF Page Range:");
        pageLbl.setStyle("-fx-text-fill: -text-color;");
        Label instLbl = new Label("Instrument:");
        instLbl.setStyle("-fx-text-fill: -text-color;");
        Label hintLbl = new Label("Auto mode uses Audiveris OMR when installed and falls back seamlessly to @Musician Vision AI. The original sheet also loads in the Original Sheet Image tab for side-by-side proofreading.");
        hintLbl.setWrapText(true);
        hintLbl.setMaxWidth(400);
        hintLbl.setStyle("-fx-font-size: 11px; -fx-text-fill: -text-muted;");

        grid.add(engineLbl, 0, 0);
        grid.add(engineCombo, 1, 0);
        grid.add(pageLbl, 0, 1);
        grid.add(pageRangeField, 1, 1);
        grid.add(instLbl, 0, 2);
        grid.add(instCombo, 1, 2);
        grid.add(hintLbl, 0, 3, 2, 1);

        dialog.getDialogPane().setContent(grid);
        var result = dialog.showAndWait();
        if (result.isEmpty() || result.get() != ButtonType.OK) {
            return;
        }

        String selectedEngineText = engineCombo.getValue();
        AudiverisOmrService.SheetImportEngine chosenEngine = selectedEngineText.startsWith("Auto")
                ? AudiverisOmrService.SheetImportEngine.AUTO
                : AudiverisOmrService.SheetImportEngine.parse(selectedEngineText);
        String pageRange = isPdf ? pageRangeField.getText().trim() : "1";
        MidiInstrument overrideInst = "Auto-detect from Sheet".equals(instCombo.getValue())
                ? null
                : MidiInstrument.findByNameOrProgram(instCombo.getValue()).orElse(null);

        startSheetMusicImport(chosen.toPath(), pageRange, overrideInst, chosenEngine);
    }

    /**
     * Runs PDF/image preparation and OMR transcription (Audiveris with automatic Vision AI fallback) on a virtual thread.
     */
    private void startSheetMusicImport(
            Path filePath,
            String pageRange,
            MidiInstrument overrideInst,
            AudiverisOmrService.SheetImportEngine engine) {
        NadiaPluginContext ctx = pluginContext != null ? pluginContext : MusicPlugin.getCurrentPluginContext();
        if (ctx == null && engine != AudiverisOmrService.SheetImportEngine.AUDIVERIS) {
            showComposeFeedbackError("Nadia plugin context unavailable — cannot reach @Musician staff.");
            return;
        }
        if (importSheetBtn != null) {
            importSheetBtn.setDisable(true);
        }
        setComposingState(true, "Sheet Import: " + filePath.getFileName());
        statusLabel.setText("Preparing sheet music pages from " + filePath.getFileName() + "...");

        Thread.ofVirtual().name("music-studio-sheet-import").start(() -> {
            try {
                SheetMusicImportService.PreparedSheetPages prepared = sheetImportService.preparePages(filePath, pageRange);
                Platform.runLater(() -> loadPreparedPagesIntoViewer(prepared));

                AudiverisOmrService omrService = new AudiverisOmrService(ctx, playbackService);
                AudiverisOmrService.SheetImportResult res = omrService.transcribeWithFallback(
                        prepared,
                        engine,
                        overrideInst,
                        (curPage, total) -> Platform.runLater(() -> {
                            String msg = "♪ Reading page " + curPage + " of " + total
                                    + " (" + filePath.getFileName() + ")...";
                            composingIndicatorLabel.setText(msg);
                            statusLabel.setText(msg);
                        })
                );

                Platform.runLater(() -> {
                    if (importSheetBtn != null) {
                        importSheetBtn.setDisable(false);
                    }
                    setComposingState(false, "");
                    setActiveScore(res.abcNotation());
                    MusicPlugin.updateActiveAbcScore(res.abcNotation());
                    statusLabel.setText("Transcribed " + res.pagesTranscribed() + " page(s) from "
                            + filePath.getFileName() + " via " + res.engineUsed()
                            + ". Compare in Original Sheet Image tab or click Play!");
                });
            } catch (Throwable t) {
                logger.error("[MusicStudioView] Sheet music import failed: {}", t.getMessage(), t);
                String msg = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
                Platform.runLater(() -> {
                    if (importSheetBtn != null) {
                        importSheetBtn.setDisable(false);
                    }
                    setComposingState(false, "");
                    showComposeFeedbackError("Sheet music import failed: " + msg);
                });
            }
        });
    }

    /**
     * Loads rasterized/prepared sheet music pages into the side-by-side Original Sheet Image tab.
     */
    private void loadPreparedPagesIntoViewer(SheetMusicImportService.PreparedSheetPages prepared) {
        if (activeImportedPages != null && activeImportedPages != prepared) {
            activeImportedPages.close();
        }
        activeImportedPages = prepared;
        originalSheetZoom = 1.0;
        originalZoomLabel.setText("100%");
        showOriginalSheetPage(0);
    }

    /**
     * Displays the specified 0-based page inside the Original Sheet Image viewer tab.
     */
    private void showOriginalSheetPage(int index) {
        if (activeImportedPages == null || activeImportedPages.pageImages().isEmpty()) {
            originalSheetImageView.setImage(null);
            originalPageLabel.setText("No sheet imported");
            originalPrevBtn.setDisable(true);
            originalNextBtn.setDisable(true);
            return;
        }
        List<Path> pages = activeImportedPages.pageImages();
        originalPageIndex = Math.max(0, Math.min(pages.size() - 1, index));
        Path imgPath = pages.get(originalPageIndex);
        Image img = new Image(imgPath.toUri().toString(), false);
        originalSheetImageView.setImage(img);
        applyOriginalSheetZoom(originalSheetZoom);
        originalPageLabel.setText("Page " + (originalPageIndex + 1) + " / " + pages.size()
                + " — " + activeImportedPages.sourceFile().getFileName());
        originalPrevBtn.setDisable(originalPageIndex <= 0);
        originalNextBtn.setDisable(originalPageIndex >= pages.size() - 1);
    }

    /**
     * Applies zoom scaling to the original sheet image viewer.
     */
    private void applyOriginalSheetZoom(double newZoom) {
        originalSheetZoom = Math.max(0.4, Math.min(3.0, newZoom));
        originalZoomLabel.setText(Math.round(originalSheetZoom * 100) + "%");
        Image img = originalSheetImageView.getImage();
        if (img != null && img.getWidth() > 0) {
            double baseWidth = Math.min(760.0, img.getWidth());
            originalSheetImageView.setFitWidth(baseWidth * originalSheetZoom);
        }
    }

    /**
     * Compiles the instrument-enriched prompt and submits it asynchronously to the {@code Musician} staff member.
     */
    private void handleComposeWithMusician() {
        NadiaPluginContext ctx = pluginContext != null ? pluginContext : MusicPlugin.getCurrentPluginContext();
        if (ctx == null) {
            showComposeFeedbackError("Nadia plugin context unavailable — cannot reach @Musician staff.");
            return;
        }
        String compiledPrompt = MusicianPromptBuilder.buildCompositionPrompt(
                promptArea.getText(),
                promptInstruments,
                styleCombo.getValue(),
                keyCombo.getValue(),
                meterCombo.getValue(),
                tempoCombo.getValue()
        );

        String instrumentSummary = promptInstruments.isEmpty()
                ? "composer's choice"
                : promptInstruments.stream().map(MidiInstrument::getDisplayName).reduce((a, b) -> a + ", " + b).orElse("");
        setComposingState(true, instrumentSummary);
        statusLabel.setText("Sending prompt to @Musician (" + instrumentSummary + ")...");

        Thread.ofVirtual().name("music-studio-compose").start(() -> {
            try {
                String sessionId = "music-studio-" + UUID.randomUUID();
                List<String> streamedReplies = new ArrayList<>();
                List<PluginChatTurn> turns = ctx.submitChatQuery(
                        sessionId,
                        compiledPrompt,
                        null,
                        "Musician",
                        (_, reply) -> {
                            if (reply != null && !reply.isBlank()) {
                                streamedReplies.add(reply);
                            }
                        }
                );

                // Collect all non-blank replies (returned turns + streamed listener callbacks) and search newest-first for ABC
                List<String> allReplies = new ArrayList<>();
                if (turns != null) {
                    for (PluginChatTurn turn : turns) {
                        if (turn != null && turn.text() != null && !turn.text().isBlank()) {
                            allReplies.add(turn.text());
                        }
                    }
                }
                if (allReplies.isEmpty()) {
                    allReplies.addAll(streamedReplies);
                }

                String extractedAbc = null;
                for (int i = allReplies.size() - 1; i >= 0; i--) {
                    var opt = MusicianPromptBuilder.extractAbcFromResponse(allReplies.get(i));
                    if (opt.isPresent()) {
                        extractedAbc = opt.get();
                        break;
                    }
                }
                final String finalAbc = extractedAbc;
                final String lastReply = allReplies.isEmpty() ? "" : allReplies.get(allReplies.size() - 1);

                Platform.runLater(() -> {
                    setComposingState(false, "");
                    if (finalAbc != null && !finalAbc.isBlank()) {
                        setActiveScore(finalAbc);
                        MusicPlugin.updateActiveAbcScore(finalAbc);
                        statusLabel.setText("Musician composed new ABC score! Click Play to listen.");
                    } else if (!lastReply.isBlank()) {
                        String snippet = lastReply.replaceAll("\\s+", " ");
                        if (snippet.length() > 140) {
                            snippet = snippet.substring(0, 140) + "...";
                        }
                        showComposeFeedbackError("Musician replied without an ABC block: " + snippet);
                    } else {
                        showComposeFeedbackError("Musician returned an empty response. Verify an AI model is configured in Settings.");
                    }
                });
            } catch (Throwable t) {
                logger.error("[MusicStudioView] Failed to compose with Musician: {}", t.getMessage(), t);
                String msg = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
                Platform.runLater(() -> {
                    setComposingState(false, "");
                    showComposeFeedbackError("Error contacting @Musician: " + msg);
                });
            }
        });
    }

    /**
     * Displays a visible error message in both the status bar and the composing banner so failures
     * are never silently hidden.
     *
     * @param message human-readable error message
     */
    private void showComposeFeedbackError(String message) {
        statusLabel.setText(message);
        composingIndicatorLabel.setText("⚠ " + message);
        composingIndicatorLabel.setStyle("-fx-font-size: 12px; -fx-font-weight: bold; -fx-text-fill: #f87171;");
        composingIndicatorBar.setStyle("-fx-background-color: rgba(239, 68, 68, 0.14); "
                + "-fx-border-color: rgba(239, 68, 68, 0.5); -fx-border-width: 1px; "
                + "-fx-border-radius: 6px; -fx-background-radius: 6px;");
        composingIndicatorBar.getChildren().setAll(composingIndicatorLabel);
        composingIndicatorBar.setVisible(true);
        composingIndicatorBar.setManaged(true);
    }

    /**
     * Initializes the hidden composing progress banner displayed while {@code @Musician} is generating music.
     */
    private void initComposingIndicatorBar() {
        ProgressIndicator spinner = new ProgressIndicator(ProgressIndicator.INDETERMINATE_PROGRESS);
        spinner.setPrefSize(16, 16);
        spinner.setMinSize(16, 16);
        spinner.setMaxSize(16, 16);
        spinner.setStyle("-fx-progress-color: -accent-color;");

        composingIndicatorLabel.setStyle("-fx-font-size: 12px; -fx-font-weight: bold; -fx-text-fill: -title-color;");
        composingIndicatorBar.setAlignment(Pos.CENTER_LEFT);
        composingIndicatorBar.setPadding(new Insets(7, 12, 7, 12));
        composingIndicatorBar.setStyle("-fx-background-color: rgba(99, 102, 241, 0.14); "
                + "-fx-border-color: rgba(99, 102, 241, 0.45); -fx-border-width: 1px; "
                + "-fx-border-radius: 6px; -fx-background-radius: 6px;");
        composingIndicatorBar.getChildren().setAll(spinner, composingIndicatorLabel);
        composingIndicatorBar.setVisible(false);
        composingIndicatorBar.setManaged(false);
    }

    /**
     * Toggles the live composing indicator banner, button label, and elapsed-time ticker.
     *
     * @param composing         {@code true} while a composition request is in progress
     * @param instrumentSummary human-readable summary of the instruments included in the prompt
     */
    private void setComposingState(boolean composing, String instrumentSummary) {
        if (composingElapsedTimer != null) {
            composingElapsedTimer.stop();
            composingElapsedTimer = null;
        }
        composeBtn.setDisable(composing);
        composeBtn.setText(composing ? "Composing..." : "♪ Compose with Musician");
        composingIndicatorBar.setVisible(composing);
        composingIndicatorBar.setManaged(composing);

        if (composing) {
            // Restore spinner & accent styling in case a previous error message was shown
            initComposingIndicatorBar();
            composingIndicatorBar.setVisible(true);
            composingIndicatorBar.setManaged(true);
            composingStartMillis = System.currentTimeMillis();
            String instPart = (instrumentSummary != null && !instrumentSummary.isBlank())
                    ? " for " + instrumentSummary
                    : "";
            composingIndicatorLabel.setText("♪ Musician is composing" + instPart + "... (0s)");
            composingElapsedTimer = new Timeline(new KeyFrame(Duration.seconds(1), _ -> {
                long elapsedSec = Math.max(0L, (System.currentTimeMillis() - composingStartMillis) / 1000L);
                composingIndicatorLabel.setText("♪ Musician is composing" + instPart + "... (" + elapsedSec + "s)");
            }));
            composingElapsedTimer.setCycleCount(Animation.INDEFINITE);
            composingElapsedTimer.play();
        }
    }

    /**
     * Initializes the hidden playback progress strip shown beneath the toolbar while MIDI playback is active.
     */
    private void initPlaybackProgressBanner() {
        Label icon = new Label("♪ Playing");
        icon.setStyle("-fx-font-size: 11px; -fx-font-weight: bold; -fx-text-fill: #6ee7b7;");

        playbackProgressBar.setMaxWidth(Double.MAX_VALUE);
        playbackProgressBar.setPrefHeight(9);
        playbackProgressBar.setStyle("-fx-accent: #10b981;");
        HBox.setHgrow(playbackProgressBar, Priority.ALWAYS);

        playbackTimeLabel.setStyle("-fx-font-family: 'Consolas', 'Courier New', monospace; "
                + "-fx-font-size: 11px; -fx-font-weight: bold; -fx-text-fill: #6ee7b7;");

        playbackProgressBanner.setAlignment(Pos.CENTER_LEFT);
        playbackProgressBanner.setPadding(new Insets(5, 12, 5, 12));
        playbackProgressBanner.setStyle("-fx-background-color: rgba(16, 185, 129, 0.12); "
                + "-fx-border-color: rgba(16, 185, 129, 0.45); -fx-border-width: 1px; "
                + "-fx-border-radius: 6px; -fx-background-radius: 6px;");
        playbackProgressBanner.getChildren().setAll(icon, playbackProgressBar, playbackTimeLabel);
        playbackProgressBanner.setVisible(false);
        playbackProgressBanner.setManaged(false);
    }

    /**
     * Shows or hides the playback progress banner and manages its 100ms position polling timer.
     *
     * @param active {@code true} while playback is running
     */
    private void setPlaybackProgressActive(boolean active) {
        if (playbackProgressTimer != null) {
            playbackProgressTimer.stop();
            playbackProgressTimer = null;
        }
        playbackProgressBanner.setVisible(active);
        playbackProgressBanner.setManaged(active);
        if (!active) {
            playbackProgressBar.setProgress(0.0);
            playbackTimeLabel.setText("0:00 / 0:00");
            return;
        }
        playbackProgressBar.setProgress(ProgressBar.INDETERMINATE_PROGRESS);
        playbackTimeLabel.setText("0:00 / 0:00");
        playbackProgressTimer = new Timeline(new KeyFrame(Duration.millis(100), _ -> {
            long len = playbackService.getMicrosecondLength();
            long pos = playbackService.getMicrosecondPosition();
            if (len > 0L) {
                double ratio = Math.max(0.0, Math.min(1.0, (double) pos / (double) len));
                playbackProgressBar.setProgress(ratio);
                playbackTimeLabel.setText(MusicPlaybackService.formatMicroseconds(pos)
                        + " / " + MusicPlaybackService.formatMicroseconds(len));
            }
        }));
        playbackProgressTimer.setCycleCount(Animation.INDEFINITE);
        playbackProgressTimer.play();
    }

    /**
     * Toggles MIDI playback of the current ABC editor text using {@code abc2midi} and {@code javax.sound.midi}.
     */
    private void handlePlayOrStop() {
        if (playing) {
            playbackService.stop();
            playing = false;
            applyPlayButtonStyle(false);
            setPlaybackProgressActive(false);
            updateDefaultStatus();
            return;
        }
        String abc = getActiveDisplayedAbc();
        if (abc == null || abc.isBlank()) {
            statusLabel.setText("Compose or import ABC notation before playing.");
            return;
        }
        Integer programOverride = resolvePlaybackInstrumentOverride();
        playing = true;
        applyPlayButtonStyle(true);
        setPlaybackProgressActive(true);
        statusLabel.setText("Converting ABC to MIDI...");

        playbackService.playAsync(
                abc,
                programOverride,
                engine -> Platform.runLater(() -> {
                    if (playing) {
                        statusLabel.setText("Playing via " + engine);
                    }
                }),
                () -> Platform.runLater(() -> {
                    playing = false;
                    applyPlayButtonStyle(false);
                    setPlaybackProgressActive(false);
                    updateDefaultStatus();
                }),
                err -> Platform.runLater(() -> {
                    playing = false;
                    applyPlayButtonStyle(false);
                    setPlaybackProgressActive(false);
                    statusLabel.setText("Playback error: " + err);
                })
        );
    }

    /**
     * Renders the current ABC editor text into {@link #previewHost} using Nadia's Markdown preview engine.
     */
    private void renderSheetPreview() {
        String abc = getActiveDisplayedAbc();
        if (abc == null || abc.isBlank()) {
            previewHost.getChildren().clear();
            return;
        }
        String md = "```abc\n" + abc.trim() + "\n```";
        VBox rendered = PluginMarkdownRenderer.render(md, null);
        previewHost.getChildren().setAll(rendered);
    }

    /** Loads an {@code .abc} file from disk into the editor. */
    private void handleLoadAbcFile() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Open ABC Music Score");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("ABC Music Files (*.abc)", "*.abc"));
        File chosen = chooser.showOpenDialog(getScene() != null ? getScene().getWindow() : null);
        if (chosen != null) {
            loadInitialScore(chosen);
        }
    }

    /** Saves the current ABC score as {@code .abc} or {@code .md}. */
    private void handleSaveScore(boolean asMarkdown) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(asMarkdown ? "Save Sheet Music as Markdown" : "Save ABC Score");
        chooser.getExtensionFilters().add(asMarkdown
                ? new FileChooser.ExtensionFilter("Markdown Files (*.md)", "*.md")
                : new FileChooser.ExtensionFilter("ABC Music Files (*.abc)", "*.abc"));
        chooser.setInitialFileName(asMarkdown ? "composition.md" : "composition.abc");
        File target = chooser.showSaveDialog(getScene() != null ? getScene().getWindow() : null);
        if (target == null) {
            return;
        }
        try {
            String abc = getActiveDisplayedAbc().trim();
            String content = asMarkdown ? "# Composition\n\n```abc\n" + abc + "\n```\n" : abc + "\n";
            Files.writeString(target.toPath(), content, StandardCharsets.UTF_8);
            if (!asMarkdown) {
                currentFile = target;
            }
            statusLabel.setText("Saved: " + target.getAbsolutePath());
        } catch (Exception e) {
            statusLabel.setText("Save failed: " + e.getMessage());
        }
    }

    /** Exports the current ABC score to a {@code .mid} Standard MIDI File. */
    private void handleExportMidi() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Export Standard MIDI File");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("MIDI Files (*.mid)", "*.mid"));
        chooser.setInitialFileName("composition.mid");
        File target = chooser.showSaveDialog(getScene() != null ? getScene().getWindow() : null);
        if (target == null) {
            return;
        }
        try {
            MusicPlaybackService.MidiConversionResult res = playbackService.exportToMidiFile(
                    getActiveDisplayedAbc(), target.toPath(), resolvePlaybackInstrumentOverride());
            statusLabel.setText("Exported MIDI to " + target.getName() + " (" + res.engineSummary() + ")");
        } catch (Exception e) {
            statusLabel.setText("MIDI export failed: " + e.getMessage());
        }
    }

    /** Loads the initial file, active score, or sample tune into the editor and renders staves. */
    private void loadInitialScore(File file) {
        if (file != null && file.isFile()) {
            try {
                String content = Files.readString(file.toPath(), StandardCharsets.UTF_8);
                currentFile = file;
                setActiveScore(content);
                MusicPlugin.updateActiveAbcScore(content);
                statusLabel.setText("Loaded " + file.getName());
                return;
            } catch (Exception e) {
                statusLabel.setText("Failed to load " + file.getName() + ": " + e.getMessage());
            }
        }
        String existing = MusicPlugin.getActiveAbcScore();
        setActiveScore(existing != null && !existing.isBlank() ? existing : SAMPLE_ABC);
    }

    /** Resolves the configured default prompt instrument from Nadia properties. */
    private MidiInstrument resolveDefaultInstrument() {
        if (pluginContext != null) {
            String configured = pluginContext.getProperty(MusicPlugin.PROP_DEFAULT_INSTRUMENT, "");
            var match = MidiInstrument.findByNameOrProgram(configured);
            if (match.isPresent()) {
                return match.get();
            }
        }
        return MidiInstrument.ACOUSTIC_GRAND_PIANO;
    }

    /** Resolves the optional playback instrument override from {@link #playbackInstrumentCombo}. */
    private Integer resolvePlaybackInstrumentOverride() {
        String val = playbackInstrumentCombo.getValue();
        if (val == null || "Score Default Instrument".equals(val)) {
            return null;
        }
        return MidiInstrument.findByNameOrProgram(val).map(MidiInstrument::getProgramNumber).orElse(null);
    }

    /** Applies themed Play/Stop button styles. */
    private void applyPlayButtonStyle(boolean isPlaying) {
        if (isPlaying) {
            playBtn.setText("⏹ Stop");
            playBtn.setStyle("-fx-background-color: rgba(239, 68, 68, 0.22); -fx-border-color: rgba(239, 68, 68, 0.55); "
                    + "-fx-border-width: 1px; -fx-text-fill: #f87171; -fx-font-size: 12px; -fx-font-weight: bold; "
                    + "-fx-padding: 5px 12px; -fx-background-radius: 5px; -fx-cursor: hand;");
        } else {
            playBtn.setText("▶ Play");
            playBtn.setStyle("-fx-background-color: rgba(16, 185, 129, 0.22); -fx-border-color: rgba(16, 185, 129, 0.55); "
                    + "-fx-border-width: 1px; -fx-text-fill: #6ee7b7; -fx-font-size: 12px; -fx-font-weight: bold; "
                    + "-fx-padding: 5px 12px; -fx-background-radius: 5px; -fx-cursor: hand;");
        }
    }

    /** Updates the default idle status message showing {@code abc2midi} detection state. */
    private void updateDefaultStatus() {
        String engine = playbackService.resolveAbc2MidiPath()
                .map(Path::toString)
                .map(p -> "Engine: abc2midi (" + p + ") + javax.sound.midi")
                .orElse("Engine: Built-in javax.sound.midi fallback (install abc2midi for full ornaments)");
        statusLabel.setText(engine);
    }

    /** Helper creating a compact label + control pair. */
    private static HBox labeledControl(String text, javafx.scene.Node control) {
        Label lbl = new Label(text);
        lbl.setStyle("-fx-font-size: 11px; -fx-text-fill: -text-color;");
        HBox box = new HBox(4, lbl, control);
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }

    /** Helper creating a themed secondary action button. */
    private static Button secondaryButton(String label, javafx.event.EventHandler<javafx.event.ActionEvent> action) {
        Button btn = new Button(label);
        btn.setStyle("-fx-background-color: -window-border; -fx-text-fill: -text-color; "
                + "-fx-font-size: 11px; -fx-padding: 4px 10px; -fx-background-radius: 4px; -fx-cursor: hand;");
        btn.setOnAction(action);
        return btn;
    }
}
