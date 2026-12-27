package com.nadia.plugin.diary.ui;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginChatTurn;
import com.nadia.app.plugin.api.ui.PluginMarkdownRenderer;
import com.nadia.plugin.diary.DiaryRuntime;
import com.nadia.plugin.diary.model.DiaryConversationTurn;
import com.nadia.plugin.diary.model.DiaryEntry;
import com.nadia.plugin.diary.storage.DiaryStorageRepository;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Interactive JavaFX workspace view for the per-user {@code diary} plugin.
 *
 * <p>Provides:
 * <ul>
 *   <li>Per-user daily log management synchronized with Nadia's active user profile.</li>
 *   <li>A Markdown editor with formatting helpers and live CommonMark/GFM preview via
 *       {@link PluginMarkdownRenderer}.</li>
 *   <li>A dedicated <b>Therapist Conversation Mode</b> that directs every user message to the
 *       {@code Therapist} AI Staff persona, lets the Therapist prompt the user with reflective
 *       questions, and records the entire ongoing conversation verbatim into the daily diary.</li>
 * </ul>
 * All UI updates execute on the JavaFX Application Thread; LLM chat invocations execute on
 * background virtual threads so the desktop shell remains responsive.</p>
 */
public class DiaryView extends BorderPane {

    /** Formatter displaying short local timestamps beside recorded Therapist turns. */
    private static final DateTimeFormatter SHORT_TIME_FMT = DateTimeFormatter.ofPattern("HH:mm")
            .withZone(ZoneId.systemDefault());

    /** Host plugin context for user profile resolution, i18n, and Therapist chat submission. */
    private final NadiaPluginContext context;

    /** Currently selected calendar date for the active daily log. */
    private LocalDate selectedDate = LocalDate.now();

    /** Currently active user ID loaded into the editor. */
    private String activeUserId;

    /** Currently active user display name loaded into the editor. */
    private String activeUserName;

    /** In-memory model of the currently loaded daily diary entry. */
    private DiaryEntry currentEntry;

    /** Whether Therapist Conversation Mode is currently active for the displayed day. */
    private boolean conversationModeActive = false;

    /** Guard preventing overlapping concurrent Therapist chat turns. */
    private final AtomicBoolean therapistBusy = new AtomicBoolean(false);

    /** Guard suppressing programmatic editor change events while loading a new entry. */
    private boolean suppressEditorEvents = false;

    /** Observable list backing the left-hand daily entries index. */
    private final ObservableList<DiaryEntry> entryHistory = FXCollections.observableArrayList();

    /** Label displaying the currently active user profile name. */
    private Label userBadgeLabel;

    /** DatePicker selecting the active daily log date. */
    private DatePicker datePicker;

    /** Status indicator showing save timestamps and Therapist activity. */
    private Label statusLabel;

    /** Toggle button entering or exiting Therapist Conversation Mode. */
    private ToggleButton therapistModeButton;

    /** Left-hand list of saved daily diary entries for the active user. */
    private ListView<DiaryEntry> entryListView;

    /** Markdown text editor for the user's personal daily thoughts. */
    private TextArea markdownEditor;

    /** Container holding the live rendered Markdown preview. */
    private VBox previewContainer;

    /** ScrollPane wrapping {@link #previewContainer}. */
    private ScrollPane previewScrollPane;

    /** SplitPane arranging the Markdown editor and live preview panes. */
    private SplitPane editorPreviewSplit;

    /** Main vertical SplitPane separating the Markdown workspace from the Therapist Conversation panel. */
    private SplitPane mainVerticalSplit;

    /** Container for the Therapist Conversation Mode panel. */
    private VBox therapistPanel;

    /** Status banner indicating when Conversation Mode is actively routing messages to Therapist. */
    private Label conversationModeBanner;

    /** Scrollable transcript box displaying the full recorded Therapist conversation for the day. */
    private VBox transcriptContainer;

    /** ScrollPane wrapping {@link #transcriptContainer}. */
    private ScrollPane transcriptScrollPane;

    /** Multi-line input area for sending messages to the Therapist in Conversation Mode. */
    private TextArea chatInputArea;

    /** Button sending the user's message directly to the Therapist. */
    private Button sendToTherapistButton;

    /** Button asking the Therapist to prompt the user with a reflective question. */
    private Button askPromptButton;

    /** Button exiting Therapist Conversation Mode while preserving the recorded transcript. */
    private Button endConversationButton;

    /** Editor mode toggle for Write-only view. */
    private ToggleButton writeModeBtn;

    /** Editor mode toggle for side-by-side Split view. */
    private ToggleButton splitModeBtn;

    /** Editor mode toggle for rendered Preview-only view. */
    private ToggleButton previewModeBtn;

    /**
     * Constructs the {@code DiaryView} bound to the host {@link NadiaPluginContext}.
     *
     * @param context host plugin context (may be {@code null} in isolated tests)
     */
    public DiaryView(NadiaPluginContext context) {
        this.context = context;
        this.activeUserId = DiaryRuntime.getInstance().getCurrentUserId();
        this.activeUserName = DiaryRuntime.getInstance().getCurrentUserName();

        setStyle("-fx-background-color: #0f172a;");
        setTop(buildTopBar());
        setLeft(buildHistorySidebar());
        setCenter(buildMainWorkspace());

        // Automatically reload diary when the user switches profiles in Nadia's top bar or File menu
        if (context != null) {
            context.registerUserChangeListener(() -> Platform.runLater(this::handleActiveUserChanged));
        }
        // Refresh view if an AI tool appends notes or updates entries externally
        DiaryRuntime.getInstance().addChangeListener(() -> Platform.runLater(() -> {
            if (!therapistBusy.get()) {
                refreshHistoryList();
                reloadCurrentEntryWithoutLosingFocus();
            }
        }));

        loadEntryForDate(selectedDate);
        refreshHistoryList();
    }

    /**
     * Builds the top navigation toolbar containing user profile badge, date controls,
     * Markdown view mode selector, Save button, and the Therapist Conversation Mode toggle.
     *
     * @return configured top toolbar {@link VBox}
     */
    private VBox buildTopBar() {
        Label titleLabel = new Label(tr("plugin.diary.header", "📓 Daily Diary"));
        titleLabel.setStyle("-fx-text-fill: #f8fafc; -fx-font-size: 16px; -fx-font-weight: bold;");

        userBadgeLabel = new Label("👤 " + activeUserName);
        userBadgeLabel.setStyle(
                "-fx-background-color: #1e293b; -fx-text-fill: #93c5fd; -fx-padding: 4 10 4 10; "
                        + "-fx-background-radius: 12; -fx-font-size: 12px; -fx-font-weight: bold;");

        Button prevDayBtn = new Button("◀");
        prevDayBtn.setTooltip(new Tooltip(tr("plugin.diary.prev_day", "Previous Day")));
        prevDayBtn.setOnAction(e -> switchToDate(selectedDate.minusDays(1)));

        datePicker = new DatePicker(selectedDate);
        datePicker.setPrefWidth(135);
        datePicker.setOnAction(e -> {
            LocalDate picked = datePicker.getValue();
            if (picked != null && !picked.equals(selectedDate)) {
                switchToDate(picked);
            }
        });

        Button nextDayBtn = new Button("▶");
        nextDayBtn.setTooltip(new Tooltip(tr("plugin.diary.next_day", "Next Day")));
        nextDayBtn.setOnAction(e -> switchToDate(selectedDate.plusDays(1)));

        Button todayBtn = new Button(tr("plugin.diary.today", "Today"));
        todayBtn.setOnAction(e -> switchToDate(LocalDate.now()));

        Button yesterdayBtn = new Button(tr("plugin.diary.yesterday", "Yesterday"));
        yesterdayBtn.setOnAction(e -> switchToDate(LocalDate.now().minusDays(1)));

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        therapistModeButton = new ToggleButton(tr("plugin.diary.chat_therapist", "💬 Chat with Therapist"));
        therapistModeButton.setStyle(
                "-fx-background-color: #0ea5e9; -fx-text-fill: #ffffff; -fx-font-weight: bold; "
                        + "-fx-padding: 6 14 6 14; -fx-background-radius: 6; -fx-cursor: hand;");
        therapistModeButton.setOnAction(e -> setConversationMode(therapistModeButton.isSelected()));

        Button saveBtn = new Button(tr("plugin.diary.save", "💾 Save"));
        saveBtn.setStyle(
                "-fx-background-color: #10b981; -fx-text-fill: #ffffff; -fx-font-weight: bold; "
                        + "-fx-padding: 6 12 6 12; -fx-background-radius: 6;");
        saveBtn.setOnAction(e -> saveCurrentEntry(true));

        HBox row1 = new HBox(8, titleLabel, userBadgeLabel, new Separator(Orientation.VERTICAL),
                prevDayBtn, datePicker, nextDayBtn, todayBtn, yesterdayBtn, spacer, therapistModeButton, saveBtn);
        row1.setAlignment(Pos.CENTER_LEFT);
        row1.setPadding(new Insets(10, 12, 6, 12));

        // Second row: Markdown formatting helpers + view mode switch + status label
        Button boldBtn = createFormatButton("B", tr("plugin.diary.fmt.bold", "Bold"), "**", "**");
        Button italicBtn = createFormatButton("I", tr("plugin.diary.fmt.italic", "Italic"), "*", "*");
        Button headingBtn = createFormatButton("H2", tr("plugin.diary.fmt.heading", "Heading"), "\n## ", "");
        Button listBtn = createFormatButton("• List", tr("plugin.diary.fmt.list", "Bullet List"), "\n- ", "");
        Button quoteBtn = createFormatButton("❝ Quote", tr("plugin.diary.fmt.quote", "Blockquote"), "\n> ", "");
        Button hrBtn = createFormatButton("—", tr("plugin.diary.fmt.divider", "Horizontal Divider"), "\n\n---\n\n", "");

        ToggleGroup viewModeGroup = new ToggleGroup();
        writeModeBtn = new ToggleButton(tr("plugin.diary.mode.write", "Write"));
        splitModeBtn = new ToggleButton(tr("plugin.diary.mode.split", "Split"));
        previewModeBtn = new ToggleButton(tr("plugin.diary.mode.preview", "Preview"));
        writeModeBtn.setToggleGroup(viewModeGroup);
        splitModeBtn.setToggleGroup(viewModeGroup);
        previewModeBtn.setToggleGroup(viewModeGroup);
        splitModeBtn.setSelected(true);

        writeModeBtn.setOnAction(e -> applyEditorViewMode("write"));
        splitModeBtn.setOnAction(e -> applyEditorViewMode("split"));
        previewModeBtn.setOnAction(e -> applyEditorViewMode("preview"));

        Region spacer2 = new Region();
        HBox.setHgrow(spacer2, Priority.ALWAYS);

        statusLabel = new Label("");
        statusLabel.setStyle("-fx-text-fill: #94a3b8; -fx-font-size: 11px;");

        HBox row2 = new HBox(6, boldBtn, italicBtn, headingBtn, listBtn, quoteBtn, hrBtn,
                new Separator(Orientation.VERTICAL), writeModeBtn, splitModeBtn, previewModeBtn,
                spacer2, statusLabel);
        row2.setAlignment(Pos.CENTER_LEFT);
        row2.setPadding(new Insets(4, 12, 8, 12));

        VBox topBox = new VBox(row1, row2, new Separator());
        topBox.setStyle("-fx-background-color: #1e293b;");
        return topBox;
    }

    /**
     * Builds the left sidebar listing saved daily log dates for the active user.
     *
     * @return sidebar {@link VBox}
     */
    private VBox buildHistorySidebar() {
        Label heading = new Label(tr("plugin.diary.entries_heading", "Daily Entries"));
        heading.setStyle("-fx-text-fill: #e2e8f0; -fx-font-size: 13px; -fx-font-weight: bold;");

        entryListView = new ListView<>(entryHistory);
        entryListView.setPrefWidth(185);
        entryListView.setStyle("-fx-background-color: #111827; -fx-control-inner-background: #111827;");
        entryListView.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(DiaryEntry item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                } else {
                    int turns = item.conversationTurns != null ? item.conversationTurns.size() : 0;
                    boolean hasNotes = item.personalMarkdown != null && !item.personalMarkdown.isBlank();
                    StringBuilder label = new StringBuilder(item.date);
                    if (hasNotes) {
                        label.append("  📝");
                    }
                    if (turns > 0) {
                        label.append("  💬").append(turns);
                    }
                    setText(label.toString());
                    setStyle("-fx-text-fill: #e2e8f0; -fx-font-size: 12px; -fx-padding: 6 8 6 8;");
                }
            }
        });
        entryListView.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null && newVal.date != null) {
                LocalDate parsed = LocalDate.parse(newVal.date);
                if (!parsed.equals(selectedDate)) {
                    switchToDate(parsed);
                }
            }
        });
        VBox.setVgrow(entryListView, Priority.ALWAYS);

        VBox sidebar = new VBox(8, heading, entryListView);
        sidebar.setPadding(new Insets(10));
        sidebar.setStyle("-fx-background-color: #111827; -fx-border-color: #1e293b; -fx-border-width: 0 1 0 0;");
        return sidebar;
    }

    /**
     * Builds the main workspace containing the Markdown editor/preview split and the collapsible
     * Therapist Conversation Mode panel.
     *
     * @return configured vertical {@link SplitPane}
     */
    private SplitPane buildMainWorkspace() {
        // Markdown Editor pane
        Label editorHeading = new Label(tr("plugin.diary.editor_label", "Personal Thoughts (Markdown)"));
        editorHeading.setStyle("-fx-text-fill: #cbd5e1; -fx-font-size: 12px; -fx-font-weight: bold;");

        markdownEditor = new TextArea();
        markdownEditor.setWrapText(true);
        markdownEditor.setPromptText(tr("plugin.diary.editor_prompt",
                "Write your thoughts for today in Markdown..."));
        markdownEditor.setStyle(
                "-fx-control-inner-background: #0f172a; -fx-text-fill: #f1f5f9; "
                        + "-fx-font-family: 'Consolas', 'Monospaced', monospace; -fx-font-size: 13px;");
        markdownEditor.textProperty().addListener((obs, oldText, newText) -> {
            if (!suppressEditorEvents && currentEntry != null) {
                currentEntry.personalMarkdown = newText != null ? newText : "";
                renderMarkdownPreview();
            }
        });
        VBox.setVgrow(markdownEditor, Priority.ALWAYS);

        VBox editorPane = new VBox(6, editorHeading, markdownEditor);
        editorPane.setPadding(new Insets(10));
        editorPane.setStyle("-fx-background-color: #0f172a;");

        // Rendered Markdown Preview pane
        Label previewHeading = new Label(tr("plugin.diary.preview_label", "Daily Log Preview (Thoughts + Therapist Transcript)"));
        previewHeading.setStyle("-fx-text-fill: #cbd5e1; -fx-font-size: 12px; -fx-font-weight: bold;");

        previewContainer = new VBox(8);
        previewContainer.setPadding(new Insets(12));
        previewContainer.setFillWidth(true);
        previewContainer.setStyle("-fx-background-color: #111827;");

        previewScrollPane = new ScrollPane(previewContainer);
        previewScrollPane.setFitToWidth(true);
        previewScrollPane.setStyle("-fx-background: #111827; -fx-background-color: #111827;");
        VBox.setVgrow(previewScrollPane, Priority.ALWAYS);

        VBox previewPane = new VBox(6, previewHeading, previewScrollPane);
        previewPane.setPadding(new Insets(10));
        previewPane.setStyle("-fx-background-color: #0f172a;");

        editorPreviewSplit = new SplitPane(editorPane, previewPane);
        editorPreviewSplit.setDividerPositions(0.5);

        therapistPanel = buildTherapistConversationPanel();

        mainVerticalSplit = new SplitPane(editorPreviewSplit);
        mainVerticalSplit.setOrientation(Orientation.VERTICAL);
        return mainVerticalSplit;
    }

    /**
     * Builds the Therapist Conversation Mode panel featuring the mandatory AI Staff & crisis
     * hotline banner, scrollable recorded transcript, prompt request button, and message composer.
     *
     * @return configured Therapist conversation {@link VBox}
     */
    private VBox buildTherapistConversationPanel() {
        conversationModeBanner = new Label(tr("plugin.diary.conversation_active",
                "🟢 Conversation Mode with Therapist — Every message is directed to Therapist and recorded in this diary"));
        conversationModeBanner.setWrapText(true);
        conversationModeBanner.setStyle(
                "-fx-background-color: #064e3b; -fx-text-fill: #a7f3d0; -fx-padding: 6 10 6 10; "
                        + "-fx-background-radius: 6; -fx-font-size: 12px; -fx-font-weight: bold;");
        conversationModeBanner.setMaxWidth(Double.MAX_VALUE);

        Label disclaimerBanner = new Label(tr("plugin.diary.therapist_disclaimer",
                "ℹ️ Reminder: Therapist is an AI Staff member, not a licensed professional therapist. Seek professional help if needed. Crisis support (US/Canada): Call or text 988 | Text HOME to 741741 | Emergency: 911."));
        disclaimerBanner.setWrapText(true);
        disclaimerBanner.setStyle(
                "-fx-background-color: #1e293b; -fx-text-fill: #fde68a; -fx-padding: 6 10 6 10; "
                        + "-fx-background-radius: 6; -fx-font-size: 11px;");
        disclaimerBanner.setMaxWidth(Double.MAX_VALUE);

        transcriptContainer = new VBox(10);
        transcriptContainer.setPadding(new Insets(10));
        transcriptContainer.setFillWidth(true);
        transcriptContainer.setStyle("-fx-background-color: #0b1120;");

        transcriptScrollPane = new ScrollPane(transcriptContainer);
        transcriptScrollPane.setFitToWidth(true);
        transcriptScrollPane.setPrefHeight(220);
        transcriptScrollPane.setStyle("-fx-background: #0b1120; -fx-background-color: #0b1120;");
        VBox.setVgrow(transcriptScrollPane, Priority.ALWAYS);

        chatInputArea = new TextArea();
        chatInputArea.setPrefRowCount(2);
        chatInputArea.setWrapText(true);
        chatInputArea.setPromptText(tr("plugin.diary.chat_prompt",
                "Share what is on your mind with Therapist... (Enter to send, Shift+Enter for newline)"));
        chatInputArea.setStyle(
                "-fx-control-inner-background: #1e293b; -fx-text-fill: #f8fafc; -fx-font-size: 13px;");
        chatInputArea.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER && !event.isShiftDown()) {
                event.consume();
                sendMessageToTherapist();
            }
        });
        HBox.setHgrow(chatInputArea, Priority.ALWAYS);

        sendToTherapistButton = new Button(tr("plugin.diary.send", "Send"));
        sendToTherapistButton.setStyle(
                "-fx-background-color: #0ea5e9; -fx-text-fill: #ffffff; -fx-font-weight: bold; "
                        + "-fx-padding: 8 16 8 16; -fx-background-radius: 6;");
        sendToTherapistButton.setOnAction(e -> sendMessageToTherapist());

        askPromptButton = new Button(tr("plugin.diary.ask_prompt", "✨ Prompt Me"));
        askPromptButton.setTooltip(new Tooltip(tr("plugin.diary.ask_prompt_tooltip",
                "Ask Therapist to prompt you with a reflective question")));
        askPromptButton.setStyle(
                "-fx-background-color: #6366f1; -fx-text-fill: #ffffff; -fx-font-weight: bold; "
                        + "-fx-padding: 8 12 8 12; -fx-background-radius: 6;");
        askPromptButton.setOnAction(e -> requestTherapistPrompt());

        endConversationButton = new Button(tr("plugin.diary.end_chat", "End Conversation"));
        endConversationButton.setStyle(
                "-fx-background-color: #475569; -fx-text-fill: #f8fafc; "
                        + "-fx-padding: 8 12 8 12; -fx-background-radius: 6;");
        endConversationButton.setOnAction(e -> setConversationMode(false));

        VBox buttonColumn = new VBox(6, sendToTherapistButton, askPromptButton, endConversationButton);
        buttonColumn.setAlignment(Pos.CENTER_RIGHT);

        HBox composerRow = new HBox(8, chatInputArea, buttonColumn);
        composerRow.setAlignment(Pos.CENTER_LEFT);

        VBox panel = new VBox(8, conversationModeBanner, disclaimerBanner, transcriptScrollPane, composerRow);
        panel.setPadding(new Insets(10));
        panel.setStyle("-fx-background-color: #111827; -fx-border-color: #0ea5e9; -fx-border-width: 2 0 0 0;");
        return panel;
    }

    /**
     * Toggles Therapist Conversation Mode on or off. When activated, displays the Therapist chat
     * panel, routes all messages entered there directly to {@code Therapist}, records every turn
     * into the current day's diary entry, and invites Therapist to open the dialogue if no turns
     * exist yet for this date.
     *
     * @param active {@code true} to enter Conversation Mode, {@code false} to close the chat panel
     */
    private void setConversationMode(boolean active) {
        this.conversationModeActive = active;
        if (therapistModeButton != null && therapistModeButton.isSelected() != active) {
            therapistModeButton.setSelected(active);
        }
        if (active) {
            saveCurrentEntry(false);
            if (!mainVerticalSplit.getItems().contains(therapistPanel)) {
                mainVerticalSplit.getItems().add(therapistPanel);
                mainVerticalSplit.setDividerPositions(0.48);
            }
            renderTherapistTranscript();
            chatInputArea.requestFocus();
            // If this day has no recorded conversation yet, automatically invite Therapist to open with a reflective question
            if (currentEntry != null
                    && (currentEntry.conversationTurns == null || currentEntry.conversationTurns.isEmpty())
                    && context != null) {
                requestTherapistPrompt();
            }
        } else {
            mainVerticalSplit.getItems().remove(therapistPanel);
            statusLabel.setText(tr("plugin.diary.conversation_ended",
                    "Therapist conversation saved to diary."));
        }
    }

    /**
     * Directs the user's message in Conversation Mode directly to the {@code Therapist} AI Staff
     * member and records both the user message and Therapist's complete reply into today's diary.
     */
    private void sendMessageToTherapist() {
        if (!conversationModeActive || therapistBusy.get()) {
            return;
        }
        String userText = chatInputArea.getText() != null ? chatInputArea.getText().trim() : "";
        if (userText.isEmpty()) {
            return;
        }
        chatInputArea.clear();
        saveCurrentEntry(false);

        String targetUserId = this.activeUserId;
        String targetUserName = this.activeUserName;
        String targetDate = selectedDate.toString();
        String sessionId = DiaryRuntime.buildTherapistSessionId(targetUserId, targetDate);

        // Immediately record the user's message into the diary so the entire conversation is captured
        DiaryEntry updated = DiaryRuntime.getInstance().getStorage()
                .appendConversationTurn(targetUserId, targetUserName, targetDate, targetUserName, userText, sessionId);
        this.currentEntry = updated;
        renderTherapistTranscript();
        renderMarkdownPreview();
        refreshHistoryList();

        // Build contextual prompt for Therapist while preserving the user's exact message
        StringBuilder compiled = new StringBuilder();
        compiled.append("[Diary Conversation Mode — Date: ").append(targetDate)
                .append(", User: ").append(targetUserName).append("]\n");
        if (updated.personalMarkdown != null && !updated.personalMarkdown.isBlank()) {
            compiled.append("User's diary notes for today:\n")
                    .append(updated.personalMarkdown.trim()).append("\n\n");
        }
        compiled.append("User says: ").append(userText);

        invokeTherapistAsync(targetUserId, targetUserName, targetDate, sessionId, compiled.toString());
    }

    /**
     * Requests the {@code Therapist} AI Staff member to prompt the user with a supportive,
     * open-ended reflective question based on today's diary notes and conversation history.
     */
    private void requestTherapistPrompt() {
        if (therapistBusy.get()) {
            return;
        }
        saveCurrentEntry(false);

        String targetUserId = this.activeUserId;
        String targetUserName = this.activeUserName;
        String targetDate = selectedDate.toString();
        String sessionId = DiaryRuntime.buildTherapistSessionId(targetUserId, targetDate);

        StringBuilder prompt = new StringBuilder();
        prompt.append("[Diary Conversation Mode — Date: ").append(targetDate)
                .append(", User: ").append(targetUserName).append("]\n");
        if (currentEntry != null && currentEntry.personalMarkdown != null && !currentEntry.personalMarkdown.isBlank()) {
            prompt.append("The user wrote these diary notes today:\n")
                    .append(currentEntry.personalMarkdown.trim()).append("\n\n")
                    .append("Greet them warmly in your medical psychologist manner, include your mandatory AI Staff disclaimer, and prompt them with 1-2 thoughtful, open-ended reflective questions based on what they wrote.");
        } else {
            prompt.append("The user has opened a diary conversation with you for today (")
                    .append(targetDate)
                    .append("). Greet them warmly in your medical psychologist manner, include your mandatory AI Staff disclaimer, and prompt them with a gentle, open-ended question to help them check in on their thoughts and feelings today.");
        }

        invokeTherapistAsync(targetUserId, targetUserName, targetDate, sessionId, prompt.toString());
    }

    /**
     * Submits a prompt directly to the {@code Therapist} staff persona on a background virtual
     * thread and persists every returned turn into the user's daily diary entry.
     *
     * @param targetUserId   owning user ID
     * @param targetUserName owning user display name
     * @param targetDate     daily log date ({@code YYYY-MM-DD})
     * @param sessionId      Therapist chat session identifier
     * @param compiledPrompt prompt text sent to the orchestrator
     */
    private void invokeTherapistAsync(
            String targetUserId,
            String targetUserName,
            String targetDate,
            String sessionId,
            String compiledPrompt) {
        if (context == null) {
            statusLabel.setText(tr("plugin.diary.no_host", "Host orchestrator unavailable."));
            return;
        }
        if (!therapistBusy.compareAndSet(false, true)) {
            return;
        }
        setTherapistControlsDisabled(true);
        statusLabel.setText(tr("plugin.diary.therapist_thinking", "🧠 Therapist is responding..."));

        Thread.ofVirtual().name("diary-therapist-chat").start(() -> {
            try {
                List<PluginChatTurn> turns = context.submitChatQuery(
                        sessionId,
                        compiledPrompt,
                        null,
                        DiaryRuntime.THERAPIST_STAFF_NAME,
                        null
                );
                DiaryEntry latest = null;
                if (turns != null && !turns.isEmpty()) {
                    for (PluginChatTurn turn : turns) {
                        if (turn != null && turn.text() != null && !turn.text().isBlank()) {
                            String speaker = (turn.staffName() != null && !turn.staffName().isBlank())
                                    ? turn.staffName()
                                    : DiaryRuntime.THERAPIST_STAFF_NAME;
                            latest = DiaryRuntime.getInstance().getStorage().appendConversationTurn(
                                    targetUserId, targetUserName, targetDate, speaker, turn.text(), sessionId);
                        }
                    }
                }
                DiaryEntry finalEntry = latest;
                Platform.runLater(() -> {
                    therapistBusy.set(false);
                    setTherapistControlsDisabled(false);
                    if (finalEntry != null && targetUserId.equals(activeUserId)
                            && targetDate.equals(selectedDate.toString())) {
                        currentEntry = finalEntry;
                        renderTherapistTranscript();
                        renderMarkdownPreview();
                    }
                    refreshHistoryList();
                    statusLabel.setText(tr("plugin.diary.recorded", "Recorded in diary."));
                    chatInputArea.requestFocus();
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    therapistBusy.set(false);
                    setTherapistControlsDisabled(false);
                    statusLabel.setText(tr("plugin.diary.error", "Error contacting Therapist: {0}", ex.getMessage()));
                });
            }
        });
    }

    /**
     * Enables or disables Therapist chat composer buttons while a response is in flight.
     *
     * @param disabled {@code true} while waiting for Therapist's reply
     */
    private void setTherapistControlsDisabled(boolean disabled) {
        sendToTherapistButton.setDisable(disabled);
        askPromptButton.setDisable(disabled);
        chatInputArea.setDisable(disabled);
    }

    /**
     * Handles active user profile switches from Nadia's top bar or File menu by saving pending
     * edits for the previous user, closing active Conversation Mode, and loading the new user's diary.
     */
    private void handleActiveUserChanged() {
        String newUserId = DiaryRuntime.getInstance().getCurrentUserId();
        String newUserName = DiaryRuntime.getInstance().getCurrentUserName();
        if (newUserId.equals(this.activeUserId) && newUserName.equals(this.activeUserName)) {
            return;
        }
        saveCurrentEntry(false);
        if (conversationModeActive) {
            setConversationMode(false);
        }
        this.activeUserId = newUserId;
        this.activeUserName = newUserName;
        userBadgeLabel.setText("👤 " + activeUserName);
        loadEntryForDate(selectedDate);
        refreshHistoryList();
    }

    /**
     * Switches the active daily log to {@code targetDate}, saving any current edits first.
     *
     * @param targetDate destination calendar date
     */
    private void switchToDate(LocalDate targetDate) {
        if (targetDate == null) {
            return;
        }
        saveCurrentEntry(false);
        this.selectedDate = targetDate;
        if (datePicker != null && !targetDate.equals(datePicker.getValue())) {
            datePicker.setValue(targetDate);
        }
        loadEntryForDate(targetDate);
    }

    /**
     * Loads the active user's diary entry for {@code date} into the editor, preview, and transcript.
     *
     * @param date calendar date to load
     */
    private void loadEntryForDate(LocalDate date) {
        DiaryEntry loaded = DiaryRuntime.getInstance().getStorage()
                .loadOrCreateEntry(activeUserId, activeUserName, date.toString());
        this.currentEntry = loaded;
        suppressEditorEvents = true;
        try {
            markdownEditor.setText(loaded.personalMarkdown != null ? loaded.personalMarkdown : "");
        } finally {
            suppressEditorEvents = false;
        }
        renderMarkdownPreview();
        renderTherapistTranscript();
    }

    /**
     * Reloads the current entry from disk when modified externally (e.g., via AI tools) without
     * clobbering active typing if the personal text is unchanged.
     */
    private void reloadCurrentEntryWithoutLosingFocus() {
        DiaryEntry fromDisk = DiaryRuntime.getInstance().getStorage()
                .loadEntry(activeUserId, selectedDate.toString());
        if (fromDisk == null) {
            return;
        }
        this.currentEntry = fromDisk;
        if (!markdownEditor.isFocused()) {
            suppressEditorEvents = true;
            try {
                markdownEditor.setText(fromDisk.personalMarkdown != null ? fromDisk.personalMarkdown : "");
            } finally {
                suppressEditorEvents = false;
            }
        }
        renderMarkdownPreview();
        renderTherapistTranscript();
    }

    /**
     * Persists the currently edited daily diary entry to per-user storage if it has content.
     *
     * @param showConfirmation {@code true} to update the status bar with a save confirmation
     */
    private void saveCurrentEntry(boolean showConfirmation) {
        if (currentEntry == null) {
            return;
        }
        currentEntry.personalMarkdown = markdownEditor.getText() != null ? markdownEditor.getText() : "";
        currentEntry.userId = activeUserId;
        currentEntry.userName = activeUserName;
        // Avoid writing empty placeholder files when the user merely browses past dates
        if (!currentEntry.hasContent()) {
            return;
        }
        currentEntry = DiaryRuntime.getInstance().getStorage().saveEntry(currentEntry);
        refreshHistoryList();
        renderMarkdownPreview();
        if (showConfirmation) {
            statusLabel.setText(tr("plugin.diary.saved", "✅ Saved ({0})", currentEntry.date));
        }
    }

    /**
     * Reloads the left-hand sidebar list of saved daily diary entries for the active user.
     */
    private void refreshHistoryList() {
        List<DiaryEntry> entries = DiaryRuntime.getInstance().getStorage()
                .listEntries(activeUserId, null, null, 90);
        entryHistory.setAll(entries);
    }

    /**
     * Renders the unified daily log Markdown (personal thoughts + Therapist transcript) into
     * {@link #previewContainer} using Nadia's shared {@link PluginMarkdownRenderer}.
     */
    private void renderMarkdownPreview() {
        previewContainer.getChildren().clear();
        if (currentEntry == null) {
            return;
        }
        VBox rendered = PluginMarkdownRenderer.render(currentEntry.toCombinedMarkdown(), null);
        previewContainer.getChildren().add(rendered);
    }

    /**
     * Renders all recorded conversation turns for the active day inside the Therapist Conversation panel.
     */
    private void renderTherapistTranscript() {
        transcriptContainer.getChildren().clear();
        if (currentEntry == null || currentEntry.conversationTurns == null || currentEntry.conversationTurns.isEmpty()) {
            Label empty = new Label(tr("plugin.diary.no_conversation",
                    "No conversation turns recorded for this day yet. Type a message below or click 'Prompt Me' to start."));
            empty.setWrapText(true);
            empty.setStyle("-fx-text-fill: #94a3b8; -fx-font-style: italic; -fx-font-size: 12px;");
            transcriptContainer.getChildren().add(empty);
            return;
        }

        for (DiaryConversationTurn turn : currentEntry.conversationTurns) {
            if (turn == null) {
                continue;
            }
            boolean isTherapist = DiaryRuntime.THERAPIST_STAFF_NAME.equalsIgnoreCase(turn.speaker);
            String timeText = "";
            if (turn.timestampIso != null && !turn.timestampIso.isBlank()) {
                try {
                    timeText = " • " + SHORT_TIME_FMT.format(java.time.Instant.parse(turn.timestampIso));
                } catch (Exception ignored) {
                    timeText = "";
                }
            }
            Label header = new Label((isTherapist ? "🧠 " : "👤 ") + turn.speaker + timeText);
            header.setStyle("-fx-font-size: 11px; -fx-font-weight: bold; -fx-text-fill: "
                    + (isTherapist ? "#7dd3fc" : "#a7f3d0") + ";");

            VBox body = PluginMarkdownRenderer.render(turn.message, null);
            VBox bubble = new VBox(4, header, body);
            bubble.setPadding(new Insets(8, 12, 8, 12));
            bubble.setStyle("-fx-background-radius: 8; -fx-background-color: "
                    + (isTherapist ? "#1e293b" : "#064e3b") + ";");
            transcriptContainer.getChildren().add(bubble);
        }

        // Scroll transcript to the newest message after layout completes
        Platform.runLater(() -> transcriptScrollPane.setVvalue(1.0));
    }

    /**
     * Switches the editor/preview layout between {@code "write"}, {@code "split"}, and {@code "preview"}.
     *
     * @param mode target layout mode
     */
    private void applyEditorViewMode(String mode) {
        if ("write".equals(mode)) {
            editorPreviewSplit.setDividerPositions(1.0);
        } else if ("preview".equals(mode)) {
            editorPreviewSplit.setDividerPositions(0.0);
        } else {
            editorPreviewSplit.setDividerPositions(0.5);
        }
    }

    /**
     * Creates a Markdown toolbar formatting button that wraps the selected text (or inserts at caret).
     *
     * @param label   short button label
     * @param tooltip hover tooltip text
     * @param prefix  Markdown prefix inserted before selection
     * @param suffix  Markdown suffix inserted after selection
     * @return configured formatting {@link Button}
     */
    private Button createFormatButton(String label, String tooltip, String prefix, String suffix) {
        Button btn = new Button(label);
        btn.setTooltip(new Tooltip(tooltip));
        btn.setStyle("-fx-background-color: #334155; -fx-text-fill: #f8fafc; -fx-font-size: 11px; -fx-padding: 3 8 3 8;");
        btn.setOnAction(e -> {
            int start = markdownEditor.getSelection().getStart();
            int end = markdownEditor.getSelection().getEnd();
            String selected = markdownEditor.getSelectedText();
            String replacement = prefix + (selected != null ? selected : "") + suffix;
            markdownEditor.replaceText(start, end, replacement);
            markdownEditor.requestFocus();
        });
        return btn;
    }

    /**
     * Convenience wrapper delegating localized string resolution to {@link DiaryUiExtension#tr}.
     *
     * @param key      i18n message key
     * @param fallback default English string
     * @param args     optional format arguments
     * @return localized string or fallback
     */
    private String tr(String key, String fallback, Object... args) {
        return DiaryUiExtension.tr(context, key, fallback, args);
    }
}
