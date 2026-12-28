package com.nadia.plugin.meeting.ui;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginAmbientMeetingBridge;
import com.nadia.app.plugin.api.PluginAmbientMeetingRecord;
import com.nadia.app.plugin.api.ui.PluginMarkdownRenderer;
import com.nadia.plugin.meeting.MeetingCapturePlugin;
import com.nadia.plugin.meeting.MeetingCaptureRuntime;
import com.nadia.plugin.meeting.capture.DualAudioCaptureEngine;
import com.nadia.plugin.meeting.capture.ScreenCaptureManager;
import com.nadia.plugin.meeting.capture.ScreenCaptureManager.MonitorInfo;
import com.nadia.plugin.meeting.model.MeetingSession;
import com.nadia.plugin.meeting.service.MeetingAnalysisService;
import com.nadia.plugin.meeting.service.MeetingTranscriptionService;
import com.nadia.plugin.meeting.storage.MeetingStorageRepository;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import javax.imageio.ImageIO;
import java.awt.Desktop;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * Dedicated BentoFX dockable view ({@code 🎙️ Meeting Capture}) for multi-screen focused meeting
 * recording (microphone + system speakers), always-on-top slide snapping, transcription, and AI analysis.
 */
public class MeetingCaptureView extends BorderPane {

    private final NadiaPluginContext context;
    private final MeetingStorageRepository storage;
    private final ScreenCaptureManager screenManager;
    private final DualAudioCaptureEngine audioEngine;
    private final MeetingTranscriptionService transcriptionService;
    private final MeetingAnalysisService analysisService;
    private final FloatingSnapOverlay floatingOverlay = new FloatingSnapOverlay();

    // Capture controls
    private final TextField titleField = new TextField("Team Meeting");
    private final ComboBox<MonitorInfo> monitorCombo = new ComboBox<>();
    private final ComboBox<String> micCombo = new ComboBox<>();
    private final ComboBox<String> speakerCombo = new ComboBox<>();
    private final Button recordBtn = new Button("🔴 Start Capture");
    private final Button snapSlideBtn = new Button("📸 Snap Slide");
    private final Button floatingPillBtn = new Button("📌 Floating Pill");
    private final Label statusBadge = new Label("Idle");
    private final Label elapsedLabel = new Label("00:00");

    // Live monitoring strip
    private final ImageView screenPreview = new ImageView();
    private final ProgressBar micMeter = new ProgressBar(0.0);
    private final ProgressBar speakerMeter = new ProgressBar(0.0);

    // Archive rail
    private final TextField archiveSearchField = new TextField();
    private final ListView<MeetingSession> archiveList = new ListView<>();

    // Detail tabs
    private final TextArea transcriptArea = new TextArea();
    private final ScrollPane analysisScroll = new ScrollPane();
    private final VBox analysisMarkdownContainer = new VBox(8);
    private final FlowPane slidesGallery = new FlowPane(10, 10);
    private final VBox audioFilesBox = new VBox(8);

    // Ambient Meeting Recall controls (consolidated from Activity & Scale Center)
    private final Label ambientStatusLabel = new Label("Idle");
    private final Button ambientStartStopBtn = new Button("🎙 Start Ambient Recall");
    private final TextField ambientTitleField = new TextField("Engineering Sync");
    private final TextField ambientDenylistField = new TextField();
    private final ListView<PluginAmbientMeetingRecord> ambientHistoryList = new ListView<>();

    private volatile MeetingSession activeRecordingSession;
    private volatile MeetingSession selectedSession;
    private long recordingStartedEpochSec = 0L;
    private Timeline recordingTimer;

    public MeetingCaptureView(NadiaPluginContext context) {
        this.context = context;
        MeetingCaptureRuntime rt = MeetingCaptureRuntime.getInstance();
        this.storage = rt.getStorage();
        this.screenManager = rt.getScreenManager();
        this.audioEngine = rt.getAudioEngine();
        this.transcriptionService = rt.getTranscriptionService();
        this.analysisService = rt.getAnalysisService();

        getStyleClass().addAll("workspace-canvas", "settings-tab-content");
        setStyle("-fx-background-color: -window-bg;");
        setPadding(new Insets(12));

        setTop(buildTopCaptureBar());
        setLeft(buildArchiveRail());
        setCenter(buildMainWorkspace());

        populateDevices();
        refreshArchive("");
        refreshScreenPreviewAsync();
    }

    private VBox buildTopCaptureBar() {
        titleField.getStyleClass().add("settings-input");
        titleField.setStyle(darkInputStyle());
        titleField.setPrefWidth(185);
        titleField.setPromptText("Meeting title...");

        monitorCombo.setPrefWidth(220);
        monitorCombo.getStyleClass().add("settings-input");
        monitorCombo.setStyle(darkComboStyle());
        monitorCombo.setOnAction(e -> refreshScreenPreviewAsync());

        Button identifyDisplaysBtn = new Button("🆔");
        identifyDisplaysBtn.setTooltip(new javafx.scene.control.Tooltip("Flash screen numbers on all connected monitors"));
        identifyDisplaysBtn.setStyle(actionBtnStyle("#38bdf8"));
        identifyDisplaysBtn.setOnAction(e -> {
            MonitorInfo cur = monitorCombo.getValue();
            MonitorIdentifyOverlay.showScreenNumbers(cur != null ? cur.index() : 0);
        });

        micCombo.setPrefWidth(175);
        micCombo.getStyleClass().add("settings-input");
        micCombo.setStyle(darkComboStyle());
        speakerCombo.setPrefWidth(210);
        speakerCombo.getStyleClass().add("settings-input");
        speakerCombo.setStyle(darkComboStyle());

        recordBtn.setStyle(positiveBtnStyle());
        recordBtn.setOnAction(e -> toggleRecording());

        snapSlideBtn.setStyle(actionBtnStyle("#6366f1"));
        snapSlideBtn.setDisable(true);
        snapSlideBtn.setOnAction(e -> captureSlideNow());

        floatingPillBtn.setStyle(actionBtnStyle("#a78bfa"));
        floatingPillBtn.setOnAction(e -> {
            if (floatingOverlay.isShowing()) {
                floatingOverlay.close();
            } else {
                floatingOverlay.showOnMonitor(monitorCombo.getValue(), this::captureSlideNow, this::stopAndProcessMeeting);
            }
        });

        elapsedLabel.setStyle("-fx-text-fill: -title-color; -fx-font-family: 'Consolas', monospace; -fx-font-size: 13px; -fx-font-weight: bold;");
        statusBadge.setStyle("-fx-background-color: rgba(56, 189, 248, 0.16); -fx-text-fill: #7dd3fc; "
                + "-fx-border-color: rgba(56, 189, 248, 0.40); -fx-border-radius: 12; -fx-background-radius: 12; "
                + "-fx-font-weight: bold; -fx-font-size: 11px; -fx-padding: 3 10;");

        HBox row1 = new HBox(8, labelMuted("Title:"), titleField, labelMuted("Display:"), monitorCombo,
                identifyDisplaysBtn, recordBtn, snapSlideBtn, floatingPillBtn, elapsedLabel, statusBadge);
        row1.setAlignment(Pos.CENTER_LEFT);

        // Live preview + dual audio VU strip
        screenPreview.setFitWidth(150);
        screenPreview.setFitHeight(84);
        screenPreview.setPreserveRatio(true);

        VBox previewFrame = new VBox(screenPreview);
        previewFrame.setAlignment(Pos.CENTER);
        previewFrame.setMinSize(156, 90);
        previewFrame.setStyle("-fx-background-color: -input-bg; -fx-border-color: -window-border; "
                + "-fx-border-radius: 8; -fx-background-radius: 8; -fx-padding: 3;");

        Button refreshPreviewBtn = new Button("↻ Preview");
        refreshPreviewBtn.setStyle(actionBtnStyle("#38bdf8"));
        refreshPreviewBtn.setOnAction(e -> refreshScreenPreviewAsync());

        micMeter.setPrefWidth(140);
        speakerMeter.setPrefWidth(140);
        micMeter.setStyle("-fx-accent: #10b981;");
        speakerMeter.setStyle("-fx-accent: #38bdf8;");

        HBox micRow = new HBox(8, labelMuted("🎤 Mic:"), micCombo, micMeter);
        micRow.setAlignment(Pos.CENTER_LEFT);
        HBox spkRow = new HBox(8, labelMuted("🔊 Speakers:"), speakerCombo, speakerMeter);
        spkRow.setAlignment(Pos.CENTER_LEFT);

        VBox audioControls = new VBox(6, micRow, spkRow);
        audioControls.setAlignment(Pos.CENTER_LEFT);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox row2 = new HBox(12, previewFrame, refreshPreviewBtn, audioControls, spacer);
        row2.setAlignment(Pos.CENTER_LEFT);

        VBox topCard = new VBox(10, row1, row2);
        topCard.setPadding(new Insets(12));
        topCard.setStyle(
                "-fx-background-color: -header-bg; -fx-background-radius: 10;"
                        + "-fx-border-color: -window-border; -fx-border-radius: 10; -fx-border-width: 1;");
        BorderPane.setMargin(topCard, new Insets(0, 0, 10, 0));
        return topCard;
    }

    /** Local timestamp formatter used on Meeting Archive cards. */
    private static final DateTimeFormatter ARCHIVE_DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
            .withZone(ZoneId.systemDefault());

    /**
     * Builds the left-hand Meeting Archive rail displaying each archived {@link MeetingSession}
     * as its own styled card with title, timestamp, duration/slide pills, optional summary snippet,
     * and an inline delete icon button.
     *
     * @return configured Meeting Archive rail {@link VBox}
     */
    private VBox buildArchiveRail() {
        Label heading = new Label("Meeting Archive");
        heading.setStyle("-fx-text-fill: -title-color; -fx-font-weight: bold; -fx-font-size: 13px;");

        archiveSearchField.setPromptText("Search meetings...");
        archiveSearchField.getStyleClass().add("settings-input");
        archiveSearchField.setStyle(darkInputStyle());
        archiveSearchField.textProperty().addListener((obs, o, n) -> refreshArchive(n));

        archiveList.setStyle(
                "-fx-background-color: transparent; -fx-control-inner-background: -header-bg; "
                        + "-fx-background-insets: 0; -fx-padding: 2;");
        archiveList.setCellFactory(lv -> new ListCell<>() {
            private VBox cardBox;

            {
                // Keep card border and highlight synchronized immediately when selection changes
                selectedProperty().addListener((obs, wasSelected, isNowSelected) -> {
                    if (cardBox != null) {
                        applyMeetingCardStyle(cardBox, isNowSelected);
                    }
                });
            }

            @Override
            protected void updateItem(MeetingSession item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    cardBox = null;
                    setGraphic(null);
                    setText(null);
                    setStyle("-fx-background-color: transparent; -fx-padding: 0;");
                    return;
                }

                Label badge = new Label("🎙");
                badge.setMinSize(22, 22);
                badge.setMaxSize(22, 22);
                badge.setAlignment(Pos.CENTER);
                badge.setStyle(
                        "-fx-background-color: rgba(99, 102, 241, 0.25); -fx-text-fill: #a5b4fc;"
                                + "-fx-font-size: 11px; -fx-background-radius: 11;");

                Label titleLbl = new Label(item.title != null && !item.title.isBlank() ? item.title : "Untitled Meeting");
                titleLbl.setStyle("-fx-text-fill: -title-color; -fx-font-weight: bold; -fx-font-size: 12.5px;");
                titleLbl.setMaxWidth(155);

                Region headerSpacer = new Region();
                HBox.setHgrow(headerSpacer, Priority.ALWAYS);

                Button cardDeleteBtn = new Button("🗑");
                cardDeleteBtn.setTooltip(new javafx.scene.control.Tooltip("Delete archived meeting"));
                cardDeleteBtn.setFocusTraversable(false);
                cardDeleteBtn.setStyle(
                        "-fx-background-color: rgba(239, 68, 68, 0.14); -fx-text-fill: #fca5a5; "
                                + "-fx-border-color: rgba(239, 68, 68, 0.40); -fx-border-radius: 6; "
                                + "-fx-font-size: 11px; -fx-padding: 2 6; -fx-background-radius: 6; -fx-cursor: hand;");
                cardDeleteBtn.setOnAction(e -> {
                    e.consume();
                    if (storage.deleteSession(item.id)) {
                        refreshArchive(archiveSearchField.getText());
                    }
                });

                HBox headerRow = new HBox(7, badge, titleLbl, headerSpacer, cardDeleteBtn);
                headerRow.setAlignment(Pos.CENTER_LEFT);

                Label dateLbl = new Label(formatMeetingTimestamp(item.startedAtIso));
                dateLbl.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 10.5px;");

                int slideCount = item.slidePaths != null ? item.slidePaths.size() : 0;
                Label durationPill = new Label("⏱ " + formatDurationShort(item.durationSeconds));
                durationPill.setStyle(
                        "-fx-background-color: rgba(56, 189, 248, 0.16); -fx-text-fill: #7dd3fc; "
                                + "-fx-font-size: 10px; -fx-font-weight: bold; -fx-padding: 2 6 2 6; -fx-background-radius: 8;");

                Label slidesPill = new Label("📷 " + slideCount + (slideCount == 1 ? " slide" : " slides"));
                slidesPill.setStyle(
                        "-fx-background-color: rgba(167, 139, 250, 0.18); -fx-text-fill: #c4b5fd; "
                                + "-fx-font-size: 10px; -fx-font-weight: bold; -fx-padding: 2 6 2 6; -fx-background-radius: 8;");

                HBox pillsRow = new HBox(6, durationPill, slidesPill);
                pillsRow.setAlignment(Pos.CENTER_LEFT);

                cardBox = new VBox(5, headerRow, dateLbl, pillsRow);

                // Include a compact summary preview when AI analysis has already been generated
                if (item.summaryMarkdown != null && !item.summaryMarkdown.isBlank()) {
                    String collapsed = item.summaryMarkdown.replaceAll("[#>*_`\\r\\n]+", " ").replaceAll("\\s+", " ").trim();
                    if (collapsed.length() > 70) {
                        collapsed = collapsed.substring(0, 67) + "...";
                    }
                    Label summaryLbl = new Label(collapsed);
                    summaryLbl.setWrapText(true);
                    summaryLbl.setMaxWidth(215);
                    summaryLbl.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 10.5px;");
                    cardBox.getChildren().add(summaryLbl);
                }

                cardBox.setPadding(new Insets(8, 10, 8, 10));
                applyMeetingCardStyle(cardBox, isSelected());

                setText(null);
                setGraphic(cardBox);
                // Transparent cell chrome with vertical padding so every meeting renders as a distinct card
                setStyle("-fx-background-color: transparent; -fx-padding: 4 2 4 2;");
            }
        });
        archiveList.getSelectionModel().selectedItemProperty().addListener((obs, o, n) -> {
            if (n != null) displaySession(n);
        });
        VBox.setVgrow(archiveList, Priority.ALWAYS);

        Button deleteBtn = new Button("✕ Delete Selected");
        deleteBtn.setStyle(actionBtnStyle("#ef4444"));
        deleteBtn.setMaxWidth(Double.MAX_VALUE);
        deleteBtn.setOnAction(e -> {
            MeetingSession sel = archiveList.getSelectionModel().getSelectedItem();
            if (sel != null && storage.deleteSession(sel.id)) {
                refreshArchive(archiveSearchField.getText());
            }
        });

        VBox rail = new VBox(8, heading, archiveSearchField, archiveList, deleteBtn);
        rail.setPrefWidth(264);
        rail.setPadding(new Insets(10));
        rail.setStyle(
                "-fx-background-color: -header-bg; -fx-background-radius: 10;"
                        + "-fx-border-color: -window-border; -fx-border-radius: 10; -fx-border-width: 1;");
        BorderPane.setMargin(rail, new Insets(0, 10, 0, 0));
        return rail;
    }

    /**
     * Applies normal or selected card styling to a Meeting Archive card container.
     *
     * @param card     the card {@link VBox}
     * @param selected {@code true} if the card's cell is currently selected
     */
    private static void applyMeetingCardStyle(VBox card, boolean selected) {
        if (selected) {
            card.setStyle(
                    "-fx-background-color: rgba(56, 189, 248, 0.14); -fx-background-radius: 10; "
                            + "-fx-border-color: -accent-color; -fx-border-radius: 10; -fx-border-width: 1.2;");
        } else {
            card.setStyle(
                    "-fx-background-color: -input-bg; -fx-background-radius: 10; "
                            + "-fx-border-color: -window-border; -fx-border-radius: 10; -fx-border-width: 1;");
        }
    }

    /**
     * Formats an ISO-8601 meeting start timestamp into a readable local date/time label.
     *
     * @param startedAtIso ISO-8601 timestamp string (may be {@code null} or blank)
     * @return formatted local date/time string, or {@code "Recorded meeting"} if unavailable
     */
    private static String formatMeetingTimestamp(String startedAtIso) {
        if (startedAtIso == null || startedAtIso.isBlank()) {
            return "Recorded meeting";
        }
        try {
            return ARCHIVE_DATE_FMT.format(Instant.parse(startedAtIso));
        } catch (Exception e) {
            return startedAtIso;
        }
    }

    /**
     * Formats a duration in seconds as a concise human-readable label (e.g., {@code "45s"} or {@code "12m 05s"}).
     *
     * @param durationSeconds total duration in seconds
     * @return concise duration string
     */
    private static String formatDurationShort(long durationSeconds) {
        if (durationSeconds < 60) {
            return durationSeconds + "s";
        }
        long mins = durationSeconds / 60;
        long secs = durationSeconds % 60;
        return String.format(Locale.ROOT, "%dm %02ds", mins, secs);
    }

    private TabPane buildMainWorkspace() {
        TabPane tabs = new TabPane();
        tabs.getStyleClass().addAll("settings-tab-pane", "wave5-tab-pane");
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);

        // Tab 1: Transcript
        transcriptArea.setEditable(false);
        transcriptArea.setWrapText(true);
        transcriptArea.getStyleClass().add("settings-input");
        transcriptArea.setStyle(
                "-fx-control-inner-background: -input-bg; -fx-text-fill: -text-color; "
                        + "-fx-border-color: -window-border; -fx-border-radius: 8; -fx-background-radius: 8; "
                        + "-fx-font-family: 'Consolas', monospace; -fx-font-size: 12.5px;");
        Button retranscribeBtn = new Button("🔄 Re-Transcribe Audio");
        retranscribeBtn.setStyle(actionBtnStyle("#38bdf8"));
        retranscribeBtn.setOnAction(e -> reprocessSelected(true, false));
        VBox.setVgrow(transcriptArea, Priority.ALWAYS);
        VBox transcriptTab = new VBox(8, new HBox(8, retranscribeBtn), transcriptArea);
        transcriptTab.setPadding(new Insets(10, 0, 0, 0));

        // Tab 2: Summary & Analysis (Rendered Markdown)
        analysisMarkdownContainer.setPadding(new Insets(14));
        analysisMarkdownContainer.setFillWidth(true);
        analysisMarkdownContainer.setStyle("-fx-background-color: -input-bg;");
        analysisScroll.setContent(analysisMarkdownContainer);
        analysisScroll.setFitToWidth(true);
        analysisScroll.setStyle(
                "-fx-background: -input-bg; -fx-background-color: -input-bg; "
                        + "-fx-border-color: -window-border; -fx-border-radius: 8; -fx-background-radius: 8;");
        Button reanalyzeBtn = new Button("✨ Re-Analyze with Nadia");
        reanalyzeBtn.setStyle(actionBtnStyle("#8b5cf6"));
        reanalyzeBtn.setOnAction(e -> reprocessSelected(false, true));
        Button saveMemBtn = new Button("🧠 Save to Nadia Memory");
        saveMemBtn.setStyle(actionBtnStyle("#10b981"));
        saveMemBtn.setOnAction(e -> saveSelectedToMemory());
        Button briefBtn = new Button("📋 Store Executive Brief");
        briefBtn.setStyle(actionBtnStyle("#f59e0b"));
        briefBtn.setOnAction(e -> storeSelectedAsBrief());
        VBox.setVgrow(analysisScroll, Priority.ALWAYS);
        VBox analysisTab = new VBox(8, new HBox(8, reanalyzeBtn, saveMemBtn, briefBtn), analysisScroll);
        analysisTab.setPadding(new Insets(10, 0, 0, 0));

        // Tab 3: Captured Slides
        slidesGallery.setPadding(new Insets(12));
        slidesGallery.setStyle("-fx-background-color: -input-bg;");
        ScrollPane slidesScroll = new ScrollPane(slidesGallery);
        slidesScroll.setFitToWidth(true);
        slidesScroll.setStyle(
                "-fx-background: -input-bg; -fx-background-color: -input-bg; "
                        + "-fx-border-color: -window-border; -fx-border-radius: 8; -fx-background-radius: 8;");
        VBox slidesTab = new VBox(slidesScroll);
        VBox.setVgrow(slidesScroll, Priority.ALWAYS);
        slidesTab.setPadding(new Insets(10, 0, 0, 0));

        // Tab 4: Audio & Files
        audioFilesBox.setPadding(new Insets(12));
        audioFilesBox.setStyle(
                "-fx-background-color: -input-bg; -fx-border-color: -window-border; "
                        + "-fx-border-radius: 8; -fx-background-radius: 8;");
        VBox audioTab = new VBox(audioFilesBox);
        VBox.setVgrow(audioFilesBox, Priority.ALWAYS);
        audioTab.setPadding(new Insets(10, 0, 0, 0));

        tabs.getTabs().addAll(
                new Tab("📝 Transcript", transcriptTab),
                new Tab("✨ Summary & Analysis", analysisTab),
                new Tab("📷 Captured Slides", slidesTab),
                new Tab("🎧 Audio & Files", audioTab),
                new Tab("🧠 Ambient Recall", buildAmbientRecallTab())
        );
        return tabs;
    }

    /**
     * Builds the consolidated **Ambient Recall** tab (moved from {@code ActivityAndScaleCenterView})
     * backed by Nadia's {@link PluginAmbientMeetingBridge} for opt-in ambient capture, secret-redacted
     * live notes, privacy denylist management, and card-based action-item recall history.
     *
     * @return configured Ambient Recall tab {@link VBox}
     */
    private VBox buildAmbientRecallTab() {
        PluginAmbientMeetingBridge bridge = context != null
                ? context.getAmbientMeetingBridge().orElse(null)
                : null;

        if (bridge == null) {
            Label unavailable = new Label("Ambient Meeting Recall host service is unavailable in this environment.");
            unavailable.setWrapText(true);
            unavailable.setStyle("-fx-text-fill: #94a3b8; -fx-font-size: 12px;");
            VBox fallback = new VBox(unavailable);
            fallback.setPadding(new Insets(14));
            return fallback;
        }

        ambientTitleField.getStyleClass().add("settings-input");
        ambientTitleField.setStyle(darkInputStyle());
        ambientTitleField.setPrefWidth(230);

        ambientStartStopBtn.setStyle(positiveBtnStyle());
        ambientStartStopBtn.setOnAction(e -> {
            if (bridge.isRecording()) {
                bridge.stopAndSummarizeSession();
            } else {
                bridge.startMeetingSession(ambientTitleField.getText());
            }
            refreshAmbientRecall(bridge);
        });

        ambientStatusLabel.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 12px; -fx-font-weight: bold;");

        HBox controls = new HBox(10, labelMuted("Meeting:"), ambientTitleField, ambientStartStopBtn, ambientStatusLabel);
        controls.setAlignment(Pos.CENTER_LEFT);

        // Live manual note / transcript augmentation with automatic secret redaction
        TextField noteSpeakerField = new TextField("Me");
        noteSpeakerField.getStyleClass().add("settings-input");
        noteSpeakerField.setStyle(darkInputStyle());
        noteSpeakerField.setPrefWidth(100);

        TextField noteTextField = new TextField();
        noteTextField.setPromptText("Add live meeting note or 'Action: follow up with design team'...");
        noteTextField.getStyleClass().add("settings-input");
        noteTextField.setStyle(darkInputStyle());
        HBox.setHgrow(noteTextField, Priority.ALWAYS);

        Button addNoteBtn = new Button("+ Add Segment");
        addNoteBtn.setStyle(actionBtnStyle("#6366f1"));
        addNoteBtn.setOnAction(e -> {
            if (!noteTextField.getText().isBlank()) {
                bridge.appendTranscriptSegment(noteSpeakerField.getText(), noteTextField.getText());
                noteTextField.clear();
                refreshAmbientRecall(bridge);
            }
        });
        HBox noteRow = new HBox(8, noteSpeakerField, noteTextField, addNoteBtn);
        noteRow.setAlignment(Pos.CENTER_LEFT);

        // Privacy denylist editor
        ambientDenylistField.getStyleClass().add("settings-input");
        ambientDenylistField.setStyle(darkInputStyle());
        ambientDenylistField.setText(String.join(", ", bridge.getPrivacyDenylist()));
        HBox.setHgrow(ambientDenylistField, Priority.ALWAYS);

        Button saveDenyBtn = new Button("Save Denylist");
        saveDenyBtn.setStyle(actionBtnStyle("#f59e0b"));
        saveDenyBtn.setOnAction(e -> bridge.setPrivacyDenylistFromCsv(ambientDenylistField.getText()));

        HBox denyRow = new HBox(8, labelMuted("🔒 Privacy Denylist:"), ambientDenylistField, saveDenyBtn);
        denyRow.setAlignment(Pos.CENTER_LEFT);

        // Card-based Ambient Recall history list
        ambientHistoryList.setStyle(
                "-fx-background-color: transparent; -fx-control-inner-background: -window-bg; "
                        + "-fx-border-color: -window-border; -fx-border-radius: 8; -fx-background-insets: 0; -fx-padding: 4;");
        ambientHistoryList.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(PluginAmbientMeetingRecord item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                    setText(null);
                    setStyle("-fx-background-color: transparent; -fx-padding: 0;");
                    return;
                }
                Label titleLbl = new Label("🎙 " + item.title());
                titleLbl.setStyle("-fx-text-fill: -title-color; -fx-font-weight: bold; -fx-font-size: 12.5px;");
                Label summaryLbl = new Label(item.summary());
                summaryLbl.setWrapText(true);
                summaryLbl.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 11px;");

                VBox card = new VBox(4, titleLbl, summaryLbl);
                if (item.extractedActionItems() != null && !item.extractedActionItems().isEmpty()) {
                    Label acts = new Label("✅ Actions: " + String.join("  |  ", item.extractedActionItems()));
                    acts.setWrapText(true);
                    acts.setStyle("-fx-text-fill: #6ee7b7; -fx-font-size: 11px;");
                    card.getChildren().add(acts);
                }
                card.setPadding(new Insets(8, 10, 8, 10));
                card.setStyle(
                        "-fx-background-color: -input-bg; -fx-background-radius: 10; "
                                + "-fx-border-color: -window-border; -fx-border-radius: 10; -fx-border-width: 1;");
                setGraphic(card);
                setStyle("-fx-background-color: transparent; -fx-padding: 4 2 4 2;");
            }
        });
        VBox.setVgrow(ambientHistoryList, Priority.ALWAYS);

        refreshAmbientRecall(bridge);

        VBox box = new VBox(10, controls, noteRow, denyRow, ambientHistoryList);
        box.setPadding(new Insets(10, 0, 0, 0));
        return box;
    }

    /**
     * Synchronizes the Ambient Recall recording controls, status badge, and archived recall cards
     * with the host {@link PluginAmbientMeetingBridge}.
     *
     * @param bridge host ambient meeting recall bridge
     */
    private void refreshAmbientRecall(PluginAmbientMeetingBridge bridge) {
        if (bridge == null) {
            return;
        }
        if (bridge.isRecording()) {
            ambientStartStopBtn.setText("⏹ Stop & Summarize");
            ambientStartStopBtn.setStyle(dangerBtnStyle());
            ambientStatusLabel.setText("🔴 Recording: " + bridge.getActiveMeetingTitle()
                    + " (" + bridge.getActiveSegmentCount() + " segments)");
        } else {
            ambientStartStopBtn.setText("🎙 Start Ambient Recall");
            ambientStartStopBtn.setStyle(positiveBtnStyle());
            ambientStatusLabel.setText("Idle — " + bridge.getHistory().size() + " archived session(s)");
        }
        ambientHistoryList.getItems().setAll(bridge.getHistory());
    }

    private void populateDevices() {
        List<MonitorInfo> monitors = screenManager.listMonitors();
        monitorCombo.getItems().setAll(monitors);
        if (!monitors.isEmpty()) monitorCombo.getSelectionModel().selectFirst();

        List<String> mics = audioEngine.listMicrophoneDevices();
        micCombo.getItems().setAll(mics);
        if (!mics.isEmpty()) micCombo.getSelectionModel().selectFirst();

        List<String> speakers = audioEngine.listSpeakerLoopbackOptions();
        speakerCombo.getItems().setAll(speakers);
        if (!speakers.isEmpty()) speakerCombo.getSelectionModel().selectFirst();
    }

    private void refreshScreenPreviewAsync() {
        MonitorInfo sel = monitorCombo.getValue();
        if (sel == null) return;
        Thread.ofVirtual().name("nadia-mtg-preview").start(() -> {
            BufferedImage img = screenManager.captureMonitorImage(sel);
            if (img != null) {
                try {
                    ByteArrayOutputStream baos = new ByteArrayOutputStream();
                    ImageIO.write(img, "png", baos);
                    Image fxImg = new Image(new ByteArrayInputStream(baos.toByteArray()), 180, 100, true, true);
                    Platform.runLater(() -> screenPreview.setImage(fxImg));
                } catch (Exception ignored) {}
            }
        });
    }

    private void toggleRecording() {
        if (audioEngine.isRecording()) {
            stopAndProcessMeeting();
        } else {
            startMeetingCapture();
        }
    }

    private void startMeetingCapture() {
        MonitorInfo monitor = monitorCombo.getValue();
        MeetingSession session = storage.createSession(titleField.getText(),
                monitor != null ? monitor.label() : "Primary Display");
        String ffmpegPath = context != null ? context.getProperty(MeetingCapturePlugin.PROP_FFMPEG_PATH, "") : "";

        boolean started = audioEngine.startCapture(
                micCombo.getValue(),
                speakerCombo.getValue(),
                ffmpegPath,
                new File(session.micAudioPath),
                new File(session.speakerAudioPath),
                new File(session.mixedAudioPath),
                lvl -> Platform.runLater(() -> micMeter.setProgress(lvl)),
                lvl -> Platform.runLater(() -> speakerMeter.setProgress(lvl))
        );
        if (!started) {
            statusBadge.setText("⚠ No audio device available");
            return;
        }
        activeRecordingSession = session;
        selectedSession = session;
        recordingStartedEpochSec = Instant.now().getEpochSecond();

        recordBtn.setText("⏹ Stop & Process");
        recordBtn.setStyle(dangerBtnStyle());
        snapSlideBtn.setDisable(false);
        statusBadge.setText("🔴 Recording");

        // Show always-on-top floating Snap Slide pill directly on the focused target monitor
        floatingOverlay.showOnMonitor(monitor, this::captureSlideNow, this::stopAndProcessMeeting);

        recordingTimer = new Timeline(new KeyFrame(Duration.seconds(1), e -> {
            long secs = Math.max(0L, Instant.now().getEpochSecond() - recordingStartedEpochSec);
            elapsedLabel.setText(String.format(Locale.ROOT, "%02d:%02d", secs / 60, secs % 60));
            floatingOverlay.updateElapsed(secs);
        }));
        recordingTimer.setCycleCount(Timeline.INDEFINITE);
        recordingTimer.play();
    }

    private void captureSlideNow() {
        MeetingSession session = activeRecordingSession != null ? activeRecordingSession : selectedSession;
        MonitorInfo monitor = monitorCombo.getValue();
        if (monitor == null) return;
        if (session == null) {
            session = storage.createSession(titleField.getText(), monitor.label());
            selectedSession = session;
        }
        final MeetingSession targetSession = session;
        int nextNum = targetSession.slidePaths.size() + 1;
        Path outPath = storage.getSessionDir(targetSession.id)
                .resolve("slides")
                .resolve(String.format(Locale.ROOT, "slide-%03d.png", nextNum));
        Thread.ofVirtual().name("nadia-mtg-snap").start(() -> {
            File saved = screenManager.captureMonitorToFile(monitor, outPath);
            if (saved != null) {
                targetSession.slidePaths.add(saved.getAbsolutePath());
                storage.saveSession(targetSession);
                Platform.runLater(() -> {
                    statusBadge.setText("📸 Captured slide #" + nextNum);
                    refreshArchive(archiveSearchField.getText());
                    displaySession(targetSession);
                });
            }
        });
    }

    private void stopAndProcessMeeting() {
        if (recordingTimer != null) {
            recordingTimer.stop();
        }
        floatingOverlay.close();
        MeetingSession session = activeRecordingSession;
        activeRecordingSession = null;

        recordBtn.setText("🔴 Start Capture");
        recordBtn.setStyle(positiveBtnStyle());
        snapSlideBtn.setDisable(true);
        micMeter.setProgress(0.0);
        speakerMeter.setProgress(0.0);

        if (session == null) return;
        session.endedAtIso = Instant.now().toString();
        session.durationSeconds = Math.max(1L, Instant.now().getEpochSecond() - recordingStartedEpochSec);
        statusBadge.setText("⏳ Mixing & Transcribing...");

        Thread.ofVirtual().name("nadia-mtg-process").start(() -> {
            audioEngine.stopCapture();
            session.transcript = transcriptionService.transcribeSession(session, context);
            storage.saveSession(session);
            Platform.runLater(() -> {
                statusBadge.setText("✨ Summarizing & Analyzing...");
                displaySession(session);
            });

            MeetingAnalysisService.AnalysisResult analysis = analysisService.summarizeAndAnalyze(session, context);
            session.summaryMarkdown = analysis.summaryMarkdown();
            session.analysisMarkdown = analysis.analysisMarkdown();
            session.actionItems = analysis.actionItems();
            storage.saveSession(session);

            if (context != null) {
                context.publishEvent("meeting-capture", "MEETING_PROCESSED", session.title,
                        "Transcribed & analyzed (" + session.durationSeconds + "s, "
                                + session.slidePaths.size() + " slides)");
            }
            Platform.runLater(() -> {
                statusBadge.setText("✅ Complete");
                refreshArchive(archiveSearchField.getText());
                displaySession(session);
            });
        });
    }

    private void reprocessSelected(boolean runTranscribe, boolean runAnalyze) {
        MeetingSession session = selectedSession;
        if (session == null) return;
        statusBadge.setText(runTranscribe ? "⏳ Re-Transcribing..." : "✨ Re-Analyzing...");
        Thread.ofVirtual().name("nadia-mtg-reprocess").start(() -> {
            if (runTranscribe) {
                session.transcript = transcriptionService.transcribeSession(session, context);
            }
            if (runAnalyze) {
                MeetingAnalysisService.AnalysisResult res = analysisService.summarizeAndAnalyze(session, context);
                session.summaryMarkdown = res.summaryMarkdown();
                session.analysisMarkdown = res.analysisMarkdown();
                session.actionItems = res.actionItems();
            }
            storage.saveSession(session);
            Platform.runLater(() -> {
                statusBadge.setText("✅ Updated");
                displaySession(session);
            });
        });
    }

    private void saveSelectedToMemory() {
        if (selectedSession == null || context == null) return;
        context.saveMemory("Meeting '" + selectedSession.title + "': " + selectedSession.summaryMarkdown,
                "meeting", "meeting-capture," + selectedSession.id);
        statusBadge.setText("🧠 Saved to Nadia Memory");
    }

    private void storeSelectedAsBrief() {
        if (selectedSession == null || context == null) return;
        context.storeBrief("meeting", "Meeting Capture", "mtg-" + selectedSession.id,
                selectedSession.analysisMarkdown != null && !selectedSession.analysisMarkdown.isBlank()
                        ? selectedSession.analysisMarkdown : selectedSession.summaryMarkdown);
        statusBadge.setText("📋 Stored in Executive Brief");
    }

    private void refreshArchive(String query) {
        List<MeetingSession> sessions = storage.searchSessions(query);
        archiveList.getItems().setAll(sessions);
    }

    private void displaySession(MeetingSession s) {
        selectedSession = s;
        transcriptArea.setText(s.fullTranscriptText());
        String md = (s.analysisMarkdown != null && !s.analysisMarkdown.isBlank())
                ? s.analysisMarkdown
                : (s.summaryMarkdown != null && !s.summaryMarkdown.isBlank()
                        ? s.summaryMarkdown
                        : "*No summary or analysis generated yet. Click **✨ Re-Analyze with Nadia** to generate one.*");
        VBox rendered = PluginMarkdownRenderer.render(md, url -> {
            try {
                if (Desktop.isDesktopSupported() && url != null && !url.isBlank()) {
                    Desktop.getDesktop().browse(java.net.URI.create(url));
                }
            } catch (Exception ignored) {}
        });
        rendered.setMaxWidth(Double.MAX_VALUE);
        VBox.setVgrow(rendered, Priority.ALWAYS);
        analysisMarkdownContainer.getChildren().setAll(rendered);

        slidesGallery.getChildren().clear();
        if (s.slidePaths != null) {
            for (String p : s.slidePaths) {
                File f = new File(p);
                if (!f.exists()) continue;
                ImageView iv = new ImageView(new Image(f.toURI().toString(), 220, 130, true, true));
                Label lbl = new Label(f.getName());
                lbl.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 11px;");
                VBox card = new VBox(4, iv, lbl);
                card.setPadding(new Insets(6));
                card.setStyle("-fx-background-color: -header-bg; -fx-background-radius: 8; -fx-border-color: -window-border; -fx-border-radius: 8; -fx-cursor: hand;");
                card.setOnMouseClicked(e -> {
                    if (context != null) context.openFile(f);
                });
                slidesGallery.getChildren().add(card);
            }
        }

        audioFilesBox.getChildren().clear();
        addFileOpenRow("🎧 Mixed Audio (Mic + Speakers)", s.mixedAudioPath);
        addFileOpenRow("🎤 Microphone Track", s.micAudioPath);
        addFileOpenRow("🔊 Speakers Loopback Track", s.speakerAudioPath);
        addFileOpenRow("📄 Markdown Report", storage.getSessionDir(s.id).resolve("report.md").toString());
        addFileOpenRow("📂 Open Session Folder", storage.getSessionDir(s.id).toString());
    }

    private void addFileOpenRow(String label, String pathStr) {
        if (pathStr == null) return;
        File f = new File(pathStr);
        Label l = new Label(label + "  (" + (f.exists() ? f.getName() : "not recorded") + ")");
        l.setStyle("-fx-text-fill: " + (f.exists() ? "-text-color" : "-text-muted") + "; -fx-font-size: 12px;");
        Button openBtn = new Button("Open");
        openBtn.setStyle(actionBtnStyle("#38bdf8"));
        openBtn.setDisable(!f.exists());
        openBtn.setOnAction(e -> {
            try {
                if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(f);
            } catch (Exception ignored) {}
        });
        HBox row = new HBox(10, openBtn, l);
        row.setAlignment(Pos.CENTER_LEFT);
        audioFilesBox.getChildren().add(row);
    }

    private static Label labelMuted(String text) {
        Label l = new Label(text);
        l.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 11.5px; -fx-font-weight: bold;");
        return l;
    }

    private static String darkInputStyle() {
        return "-fx-background-color: -input-bg; -fx-text-fill: -text-color; -fx-prompt-text-fill: -text-muted;"
                + "-fx-border-color: -input-border; -fx-border-radius: 6; -fx-background-radius: 6; -fx-padding: 5 9;";
    }

    private static String darkComboStyle() {
        return "-fx-background-color: -input-bg; -fx-border-color: -input-border; "
                + "-fx-border-radius: 6; -fx-background-radius: 6;";
    }

    private static String positiveBtnStyle() {
        return "-fx-background-color: rgba(16, 185, 129, 0.22); -fx-text-fill: #6ee7b7; "
                + "-fx-border-color: rgba(16, 185, 129, 0.55); -fx-border-radius: 8; -fx-background-radius: 8; "
                + "-fx-font-weight: bold; -fx-font-size: 11.5px; -fx-padding: 6 14; -fx-cursor: hand;";
    }

    private static String dangerBtnStyle() {
        return "-fx-background-color: rgba(239, 68, 68, 0.24); -fx-text-fill: #fca5a5; "
                + "-fx-border-color: rgba(239, 68, 68, 0.60); -fx-border-radius: 8; -fx-background-radius: 8; "
                + "-fx-font-weight: bold; -fx-font-size: 11.5px; -fx-padding: 6 14; -fx-cursor: hand;";
    }

    private static String actionBtnStyle(String colorHex) {
        return "-fx-background-color: " + colorHex + "28; -fx-text-fill: -text-color; -fx-font-weight: bold;"
                + "-fx-border-color: " + colorHex + "77; -fx-border-radius: 6; -fx-background-radius: 6;"
                + "-fx-padding: 5 11; -fx-font-size: 11.5px; -fx-cursor: hand;";
    }
}
