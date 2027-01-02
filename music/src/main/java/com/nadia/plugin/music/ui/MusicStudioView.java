package com.nadia.plugin.music.ui;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginChatTurn;
import com.nadia.app.plugin.api.ui.PluginMarkdownRenderer;
import com.nadia.plugin.music.MusicPlugin;
import com.nadia.plugin.music.model.MidiInstrument;
import com.nadia.plugin.music.service.MusicPlaybackService;
import com.nadia.plugin.music.service.MusicianPromptBuilder;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.util.Duration;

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

    /** Editable ABC notation code editor. */
    private final TextArea abcEditor = new TextArea();

    /** Live Markdown preview container rendering musical staves via {@link PluginMarkdownRenderer}. */
    private final VBox previewHost = new VBox(8);

    /** Debounce timer preventing excessive WebView re-renders while typing ABC notation. */
    private final PauseTransition previewDebounce = new PauseTransition(Duration.millis(350));

    /** Currently loaded {@code .abc} file on disk, or {@code null} for unsaved compositions. */
    private File currentFile;

    /** Active playback indicator for this view. */
    private boolean playing = false;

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
        HBox toolbar = buildPlaybackAndFileToolbar();
        SplitPane splitPane = buildEditorAndPreviewSplit();
        VBox.setVgrow(splitPane, Priority.ALWAYS);

        statusLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: -text-muted;");
        updateDefaultStatus();

        getChildren().addAll(composerCard, composingIndicatorBar, toolbar, splitPane, statusLabel);

        previewDebounce.setOnFinished(_ -> renderSheetPreview());
        abcEditor.textProperty().addListener((_, _, _) -> previewDebounce.playFromStart());

        // Keep Music Studio synchronized when Musician tools update the active score
        MusicPlugin.setActiveScoreListener(updatedAbc -> Platform.runLater(() -> {
            if (updatedAbc != null && !updatedAbc.isBlank() && !updatedAbc.equals(abcEditor.getText())) {
                abcEditor.setText(updatedAbc);
                renderSheetPreview();
            }
        }));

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
        for (MidiInstrument inst : MidiInstrument.values()) {
            addInstrumentCombo.getItems().add(inst.toDisplayLabel());
        }
        addInstrumentCombo.setValue(MidiInstrument.VIOLIN.toDisplayLabel());
        addInstrumentCombo.setPrefWidth(220);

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

        // Musical parameters + Compose action row
        HBox paramsRow = new HBox(8);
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

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        composeBtn.setStyle("-fx-background-color: -accent-color; -fx-text-fill: #ffffff; "
                + "-fx-font-size: 12px; -fx-font-weight: bold; -fx-padding: 6px 14px; -fx-background-radius: 6px; -fx-cursor: hand;");
        composeBtn.setOnAction(_ -> handleComposeWithMusician());

        paramsRow.getChildren().addAll(
                labeledControl("Style:", styleCombo),
                labeledControl("Key:", keyCombo),
                labeledControl("Meter:", meterCombo),
                labeledControl("BPM:", tempoCombo),
                spacer,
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
     * Builds the playback, instrument override, and file I/O toolbar.
     *
     * @return styled toolbar {@link HBox}
     */
    private HBox buildPlaybackAndFileToolbar() {
        HBox bar = new HBox(8);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(6, 10, 6, 10));
        bar.setStyle("-fx-background-color: -window-bg; -fx-border-color: -window-border; "
                + "-fx-border-radius: 6px; -fx-background-radius: 6px;");

        playbackInstrumentCombo.getStyleClass().add("settings-choice-box");
        playbackInstrumentCombo.getItems().add("Score Default Instrument");
        for (MidiInstrument inst : MidiInstrument.values()) {
            playbackInstrumentCombo.getItems().add(inst.toDisplayLabel());
        }
        playbackInstrumentCombo.setValue("Score Default Instrument");
        playbackInstrumentCombo.setPrefWidth(215);
        playbackInstrumentCombo.setTooltip(new Tooltip("Optional instrument override for playback & MIDI export"));

        applyPlayButtonStyle(false);
        playBtn.setOnAction(_ -> handlePlayOrStop());

        Button sampleBtn = secondaryButton("Sample Tune", _ -> {
            abcEditor.setText(SAMPLE_ABC);
            renderSheetPreview();
        });
        Button loadBtn = secondaryButton("Load .abc", _ -> handleLoadAbcFile());
        Button saveAbcBtn = secondaryButton("Save .abc", _ -> handleSaveScore(false));
        Button saveMdBtn = secondaryButton("Save .md", _ -> handleSaveScore(true));
        Button exportMidBtn = secondaryButton("Export .mid", _ -> handleExportMidi());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        bar.getChildren().addAll(
                labeledControl("Playback:", playbackInstrumentCombo),
                playBtn,
                spacer,
                sampleBtn,
                loadBtn,
                saveAbcBtn,
                saveMdBtn,
                exportMidBtn
        );
        return bar;
    }

    /**
     * Builds the editor + live sheet music preview {@link SplitPane}.
     *
     * @return configured {@link SplitPane}
     */
    private SplitPane buildEditorAndPreviewSplit() {
        VBox editorPane = new VBox(6);
        editorPane.setPadding(new Insets(8));
        editorPane.setStyle("-fx-background-color: -window-bg;");
        Label editorHeading = new Label("ABC Notation Source");
        editorHeading.setStyle("-fx-font-size: 12px; -fx-font-weight: bold; -fx-text-fill: -title-color;");
        abcEditor.getStyleClass().add("settings-input");
        abcEditor.setStyle("-fx-font-family: 'Consolas', 'Cascadia Code', 'Courier New', monospace; -fx-font-size: 12px;");
        abcEditor.setWrapText(false);
        VBox.setVgrow(abcEditor, Priority.ALWAYS);
        editorPane.getChildren().addAll(editorHeading, abcEditor);

        VBox previewWrapper = new VBox(6);
        previewWrapper.setPadding(new Insets(8));
        previewWrapper.setStyle("-fx-background-color: -window-bg;");
        Label previewHeading = new Label("Live Sheet Music Preview (Musical Staves)");
        previewHeading.setStyle("-fx-font-size: 12px; -fx-font-weight: bold; -fx-text-fill: -title-color;");

        previewHost.setFillWidth(true);
        ScrollPane previewScroll = new ScrollPane(previewHost);
        previewScroll.setFitToWidth(true);
        previewScroll.setStyle("-fx-background-color: -window-bg; -fx-background: -window-bg;");
        VBox.setVgrow(previewScroll, Priority.ALWAYS);
        previewWrapper.getChildren().addAll(previewHeading, previewScroll);

        SplitPane split = new SplitPane(editorPane, previewWrapper);
        split.getStyleClass().add("staff-config-split-pane");
        split.setDividerPositions(0.42);
        return split;
    }

    /**
     * Compiles the instrument-enriched prompt and submits it asynchronously to the {@code Musician} staff member.
     */
    private void handleComposeWithMusician() {
        if (pluginContext == null) {
            statusLabel.setText("Nadia plugin context unavailable — cannot reach Musician staff.");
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
                List<PluginChatTurn> turns = pluginContext.submitChatQuery(
                        sessionId,
                        compiledPrompt,
                        List.of(),
                        "Musician",
                        null
                );
                String combinedReply = turns.stream()
                        .map(PluginChatTurn::text)
                        .filter(r -> r != null && !r.isBlank())
                        .reduce((a, b) -> b)
                        .orElse("");

                Platform.runLater(() -> {
                    setComposingState(false, "");
                    var extracted = MusicianPromptBuilder.extractAbcFromResponse(combinedReply);
                    if (extracted.isPresent()) {
                        abcEditor.setText(extracted.get());
                        MusicPlugin.updateActiveAbcScore(extracted.get());
                        renderSheetPreview();
                        statusLabel.setText("Musician composed new ABC score! Click Play to listen.");
                    } else if (!combinedReply.isBlank()) {
                        statusLabel.setText("Musician replied, but no ```abc block was detected. Check chat logs.");
                    } else {
                        statusLabel.setText("Musician returned an empty response. Verify an AI model is configured.");
                    }
                });
            } catch (Exception e) {
                Platform.runLater(() -> {
                    setComposingState(false, "");
                    statusLabel.setText("Error contacting Musician: " + e.getMessage());
                });
            }
        });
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
     * Toggles MIDI playback of the current ABC editor text using {@code abc2midi} and {@code javax.sound.midi}.
     */
    private void handlePlayOrStop() {
        if (playing) {
            playbackService.stop();
            playing = false;
            applyPlayButtonStyle(false);
            updateDefaultStatus();
            return;
        }
        String abc = abcEditor.getText();
        if (abc == null || abc.isBlank()) {
            statusLabel.setText("Enter or compose ABC notation before playing.");
            return;
        }
        Integer programOverride = resolvePlaybackInstrumentOverride();
        playing = true;
        applyPlayButtonStyle(true);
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
                    updateDefaultStatus();
                }),
                err -> Platform.runLater(() -> {
                    playing = false;
                    applyPlayButtonStyle(false);
                    statusLabel.setText("Playback error: " + err);
                })
        );
    }

    /**
     * Renders the current ABC editor text into {@link #previewHost} using Nadia's Markdown preview engine.
     */
    private void renderSheetPreview() {
        String abc = abcEditor.getText();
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
            String abc = abcEditor.getText().trim();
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
                    abcEditor.getText(), target.toPath(), resolvePlaybackInstrumentOverride());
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
                abcEditor.setText(content);
                MusicPlugin.updateActiveAbcScore(content);
                renderSheetPreview();
                statusLabel.setText("Loaded " + file.getName());
                return;
            } catch (Exception e) {
                statusLabel.setText("Failed to load " + file.getName() + ": " + e.getMessage());
            }
        }
        String existing = MusicPlugin.getActiveAbcScore();
        abcEditor.setText(existing != null && !existing.isBlank() ? existing : SAMPLE_ABC);
        renderSheetPreview();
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
