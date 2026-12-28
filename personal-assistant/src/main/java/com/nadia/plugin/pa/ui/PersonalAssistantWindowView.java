package com.nadia.plugin.pa.ui;

import com.nadia.plugin.pa.service.PersonalAssistantService;
import com.nadia.plugin.pa.service.PersonalAssistantService.*;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Desktop;
import java.net.URI;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Primary JavaFX desktop view representing the Personal Assistant Operations Center in Nadia.
 * <p>
 * Integrates:
 * <ul>
 *   <li>Color-coordinated Google Calendar month and daily agenda views with CRUD actions and direct browser links.</li>
 *   <li>Priority and Draft email manager with autonomous AI response drafting via the Personal Assistant persona.</li>
 *   <li>Google Tasks management with multi-list switching, task creation, editing, and checkbox completion toggling.</li>
 *   <li>Tracked tech blog article intelligence feed with live RSS/JSON discovery.</li>
 *   <li>Real-time weather conditions and hourly forecast for the remainder of today.</li>
 *   <li>Draggable, reorderable card layout with persistent state saved via {@link PersonalAssistantService}.</li>
 * </ul>
 * <p>
 * Threading &amp; lifecycle: all UI construction and DOM mutations occur on the JavaFX Application Thread,
 * while network/service I/O is dispatched onto virtual threads and marshaled back via {@link Platform#runLater(Runnable)}.
 */
public class PersonalAssistantWindowView extends BorderPane {

    /** Logger for Personal Assistant UI synchronization and dialog parsing diagnostics. */
    private static final Logger logger = LoggerFactory.getLogger(PersonalAssistantWindowView.class);

    /** Formatter for the month/year header label in monthly calendar mode (e.g., {@code "December 2026"}). */
    private static final DateTimeFormatter MONTH_YEAR_FMT = DateTimeFormatter.ofPattern("MMMM yyyy");

    /** Formatter for compact date labels used in empty-state messages (e.g., {@code "Wed, Dec 16"}). */
    private static final DateTimeFormatter DATE_CHIP_FMT = DateTimeFormatter.ofPattern("EEE, MMM d");

    /** Settings key storing the persisted comma-separated order of dashboard card IDs. */
    public static final String SETTING_CARD_ORDER = "personal_assistant.card_order";

    /** Settings key storing the active calendar view mode ({@code "MONTH"} or {@code "DAY"}). */
    public static final String SETTING_CALENDAR_MODE = "personal_assistant.calendar_view_mode";

    /** Backend service providing Google Calendar, Gmail, Tasks, blog feed, weather, and settings persistence. */
    private final PersonalAssistantService paService;



    // State
    /** Currently displayed month in the monthly calendar grid. */
    private YearMonth currentMonth = YearMonth.now();

    /** Currently selected calendar date, also driving the daily agenda view. */
    private LocalDate selectedDate = LocalDate.now();

    /** Active calendar presentation mode: {@code "MONTH"} or {@code "DAY"}. */
    private String calendarViewMode = "MONTH"; // "MONTH" or "DAY"

    /** Whether the email card displays all emails from today ({@code true}) or only important/draft messages ({@code false}). */
    private boolean showAllEmails = false;

    /** Identifier of the active Google Tasks list, defaulting to {@code "@default"}. */
    private String selectedTaskListId = "@default";

    /** Cached list of subscribed Google Calendars used for legend rendering and event creation. */
    private List<CalendarInfo> calendarList = new ArrayList<>();

    /** Cached calendar events fetched for the visible month window (plus spillover buffer). */
    private List<CalendarEventItem> calendarEvents = new ArrayList<>();

    /** Cached Gmail messages and drafts matching the current email filter mode. */
    private List<EmailItem> emailsList = new ArrayList<>();

    /** Cached Google Task lists available for selection. */
    private List<TaskGroupItem> taskLists = new ArrayList<>();

    /** Cached tasks belonging to {@link #selectedTaskListId}. */
    private List<TaskItem> tasksList = new ArrayList<>();

    /** Cached articles fetched from tracked technology blogs. */
    private List<BlogArticleItem> blogArticles = new ArrayList<>();

    /** Cached staff brief entries inserted by Nadia and specialist staff personas. */
    private List<StaffBriefItem> staffBriefs = new ArrayList<>();

    /** Subscription handle for live brief store change notifications. */
    private AutoCloseable briefChangeSubscription;

    /** Latest weather conditions and hourly forecast snapshot, or {@code null} prior to first load. */
    private WeatherForecastData weatherData;

    // UI Root Components
    /** Top header bar holding the view title and quick-action buttons. */
    private final VBox headerContainer = new VBox(8);

    /** Root split pane dividing the primary calendar pane (left) from secondary cards (right). */
    private final SplitPane mainSplitPane = new SplitPane();

    /** Left split-pane container hosting the primary Google Calendar card and Staff Briefs &amp; Updates below it. */
    private final VBox calendarCardContainer = new VBox();

    /** Vertical split pane stacking Google Calendar (top) above Staff Briefs &amp; Updates (bottom). */
    private final SplitPane leftSplitPane = new SplitPane();

    /** Right split-pane vertical stack holding reorderable secondary cards. */
    private final VBox sideCardsContainer = new VBox(14);

    /** Scroll wrapper for {@link #sideCardsContainer}. */
    private final ScrollPane sideScrollPane = new ScrollPane();

    // Card Containers
    /** Registry mapping stable card IDs (e.g., {@code "card-email"}) to their wrapped card nodes. */
    private final Map<String, Node> cardNodes = new LinkedHashMap<>();

    /** Default ordered list of blocks in the left column. */
    private static final List<String> DEFAULT_LEFT_ORDER = List.of("card-calendar", "card-briefs");

    /** Default ordered list of blocks in the right column. */
    private static final List<String> DEFAULT_RIGHT_ORDER = List.of("card-email", "card-tasks", "card-blogs", "card-weather");

    /** Ordered list of card IDs currently placed in the left column. */
    private List<String> leftColumnOrder = new ArrayList<>(DEFAULT_LEFT_ORDER);

    /** Ordered list of card IDs currently placed in the right column. */
    private List<String> rightColumnOrder = new ArrayList<>(DEFAULT_RIGHT_ORDER);

    /** Baseline card CSS style restored after drag-over highlights clear. */
    private static final String CARD_BASE_STYLE =
            "-fx-background-color: -window-bg; -fx-background-radius: 8px; "
                    + "-fx-border-color: -window-border; -fx-border-radius: 8px; -fx-border-width: 1px; -fx-padding: 12px;";

    /** Drop-target highlight CSS applied while another block is dragged over a card. */
    private static final String CARD_DROP_HIGHLIGHT_STYLE =
            "-fx-background-color: -window-bg; -fx-background-radius: 8px; "
                    + "-fx-border-color: -accent-color; -fx-border-radius: 8px; -fx-border-width: 2px; -fx-padding: 11px;";

    // Calendar Specific UI
    /** Header label displaying the active month/year or full selected date. */
    private final Label monthYearLabel = new Label();

    /** Toggle button switching the calendar card to monthly grid mode. */
    private final Button monthViewBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.month_grid", "📅 Month Grid"));

    /** Toggle button switching the calendar card to daily agenda mode. */
    private final Button dayViewBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.day_agenda", "📋 Day Agenda"));

    /** Seven-column grid rendering day cells and event chips in {@code "MONTH"} mode. */
    private final GridPane monthGrid = new GridPane();

    /** Vertical list rendering detailed event cards in {@code "DAY"} mode. */
    private final VBox dayAgendaContainer = new VBox(10);

    /** Flow bar displaying color-coded badges for each calendar in {@link #calendarList}. */
    private final FlowPane calendarLegendPane = new FlowPane(8, 8);

    /** Scrollable viewport holding either {@link #monthGrid} or {@link #dayAgendaContainer}. */
    private final ScrollPane calendarBodyScrollPane = new ScrollPane();

    // Email Specific UI
    /** Vertical list container rendering email and draft cards. */
    private final VBox emailListContainer = new VBox(8);

    /** Toggle button switching between important/draft emails and all emails from today. */
    private final ToggleButton emailFilterToggle = new ToggleButton(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.important_drafts", "⭐ Important & Drafts"));

    // Tasks Specific UI
    /** Selector allowing the user to switch between Google Task lists. */
    private final ComboBox<TaskGroupItem> taskListComboBox = new ComboBox<>();

    /** Vertical list container rendering tasks for the active task list. */
    private final VBox taskListContainer = new VBox(6);

    // Staff Briefs Specific UI
    /** Container holding either the empty-state label or the per-staff {@link #briefStaffTabPane}. */
    private final VBox briefListContainer = new VBox(8);

    /** Themed {@link TabPane} creating one tab per staff member with their brief reports underneath. */
    private final TabPane briefStaffTabPane = new TabPane();

    /** Tracks the last selected staff tab key so live brief refreshes keep the user's active tab. */
    private String selectedBriefStaffKey = null;

    /** Badge displaying the count of open staff brief entries in the card header. */
    private final Label briefCountBadge = new Label("0");

    /** Button closing out all active staff brief entries at once. */
    private final Button clearAllBriefsBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.clear_all", "Clear All"));

    // Blogs Specific UI
    /** Vertical list container rendering tracked blog articles. */
    private final VBox blogListContainer = new VBox(8);

    // Weather Specific UI
    /** Content container holding current weather hero stats and hourly forecast pills. */
    private final VBox weatherCardContent = new VBox(10);

    /**
     * Constructs a new {@code PersonalAssistantWindowView}, restores persisted layout preferences,
     * builds all dashboard cards, and triggers an initial asynchronous refresh of all data feeds.
     *
     * @param paService the Personal Assistant business service
     * @param canvas    the parent workspace canvas
     */
    public PersonalAssistantWindowView(PersonalAssistantService paService) {
        this.paService = paService;

        getStyleClass().add("personal-assistant-window-view");
        setPadding(new Insets(12));

        // 1. Restore Persisted Settings
        loadPersistedSettings();

        // 2. Build Top Header
        buildHeader();
        setTop(headerContainer);
        BorderPane.setMargin(headerContainer, new Insets(0, 0, 12, 0));

        // 3. Build Individual Cards
        buildCalendarCard();
        buildBriefsCard();
        buildEmailCard();
        buildTasksCard();
        buildBlogsCard();
        buildWeatherCard();

        // 4. Assemble Draggable Layout
        assembleLayout();
        setCenter(mainSplitPane);

        // 5. Subscribe to live brief updates from other staff personas
        if (paService != null) {
            this.briefChangeSubscription = paService.onBriefsChanged(this::refreshBriefsData);
        }

        // 6. Initial Asynchronous Data Fetch
        refreshAllData();
    }

    /**
     * Restores the saved calendar view mode and side-card order from {@link #paService}.
     * Falls back to defaults if the service is unavailable or the stored order is incomplete.
     */
    private void loadPersistedSettings() {
        if (paService != null) {
            String savedMode = paService.getSavedSetting(SETTING_CALENDAR_MODE, "MONTH");
            if ("DAY".equalsIgnoreCase(savedMode) || "MONTH".equalsIgnoreCase(savedMode)) {
                this.calendarViewMode = savedMode.toUpperCase();
            }

            String savedOrder = paService.getSavedSetting(SETTING_CARD_ORDER, null);
            if (savedOrder != null && !savedOrder.isBlank()) {
                Set<String> allKnown = new LinkedHashSet<>();
                allKnown.addAll(DEFAULT_LEFT_ORDER);
                allKnown.addAll(DEFAULT_RIGHT_ORDER);

                if (savedOrder.contains("LEFT:") && savedOrder.contains("|RIGHT:")) {
                    String[] cols = savedOrder.split("\\|RIGHT:", 2);
                    String leftStr = cols[0].replace("LEFT:", "").trim();
                    String rightStr = cols.length > 1 ? cols[1].trim() : "";
                    List<String> loadedLeft = parseValidIds(leftStr, allKnown);
                    List<String> loadedRight = parseValidIds(rightStr, allKnown);
                    // Ensure no duplicate IDs across columns and append any missing cards to right column
                    Set<String> seen = new LinkedHashSet<>(loadedLeft);
                    loadedRight.removeIf(seen::contains);
                    seen.addAll(loadedRight);
                    for (String id : allKnown) {
                        if (!seen.contains(id)) {
                            loadedRight.add(id);
                        }
                    }
                    if (!loadedLeft.isEmpty() || !loadedRight.isEmpty()) {
                        this.leftColumnOrder = loadedLeft;
                        this.rightColumnOrder = loadedRight;
                    }
                } else {
                    // Legacy single-list format: keep calendar & briefs on left, restore saved order on right
                    List<String> legacy = parseValidIds(savedOrder, allKnown);
                    legacy.removeAll(DEFAULT_LEFT_ORDER);
                    for (String id : DEFAULT_RIGHT_ORDER) {
                        if (!legacy.contains(id)) legacy.add(id);
                    }
                    this.leftColumnOrder = new ArrayList<>(DEFAULT_LEFT_ORDER);
                    this.rightColumnOrder = legacy;
                }
            }
        }
    }

    /**
     * Parses a comma-separated list of persisted card IDs, keeping only valid known IDs without duplicates.
     *
     * @param csv      comma-separated card ID string
     * @param allKnown set of recognized dashboard card IDs
     * @return ordered mutable list of valid card IDs
     */
    private static List<String> parseValidIds(String csv, Set<String> allKnown) {
        List<String> result = new ArrayList<>();
        if (csv == null || csv.isBlank()) return result;
        for (String p : csv.split(",")) {
            String trimmed = p.trim();
            if (!trimmed.isEmpty() && allKnown.contains(trimmed) && !result.contains(trimmed)) {
                result.add(trimmed);
            }
        }
        return result;
    }

    /**
     * Persists the current calendar view mode and two-column block arrangement via {@link #paService}.
     */
    private void savePersistedSettings() {
        if (paService != null) {
            paService.saveSetting(SETTING_CALENDAR_MODE, calendarViewMode);
            String encoded = "LEFT:" + String.join(",", leftColumnOrder)
                    + "|RIGHT:" + String.join(",", rightColumnOrder);
            paService.saveSetting(SETTING_CARD_ORDER, encoded);
        }
    }

    // =========================================================================
    // HEADER BAR
    // =========================================================================

    /**
     * Builds the top operations header containing the title banner and quick-action buttons
     * for refreshing all feeds, creating events, composing emails, and adding tasks.
     */
    private void buildHeader() {
        headerContainer.getChildren().clear();

        HBox topRow = new HBox(12);
        topRow.setAlignment(Pos.CENTER_LEFT);

        Label titleEmoji = new Label("👤");
        titleEmoji.setStyle("-fx-font-size: 24px;");

        VBox titleBox = new VBox(2);
        Label titleLabel = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.personal_assistant_operations_center", "Personal Assistant Operations Center"));
        titleLabel.setStyle("-fx-font-size: 18px; -fx-font-weight: bold; -fx-text-fill: -title-color;");

        Label subLabel = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.staff_briefs_multi_calendar_sync_communications", "Staff Briefs, Multi-Calendar Sync, Communications, Google Tasks, Tech Blogs & Weather"));
        subLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: -text-muted;");
        titleBox.getChildren().addAll(titleLabel, subLabel);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button refreshBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.refresh_all", "🔄 Refresh All"));
        refreshBtn.getStyleClass().add("action-button");
        refreshBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.tooltip.refresh_briefs_calendar_emails_tasks_blogs", "Refresh briefs, calendar, emails, tasks, blogs, and weather")));
        refreshBtn.setOnAction(e -> refreshAllData());

        Button newEventBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.event", "➕ Event"));
        newEventBtn.setStyle("-fx-background-color: #4f46e5; -fx-text-fill: #ffffff; -fx-font-weight: bold;");
        newEventBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.tooltip.create_a_new_google_calendar_event", "Create a new Google Calendar event")));
        newEventBtn.setOnAction(e -> showCreateEventDialog());

        Button composeEmailBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.compose", "✉️ Compose"));
        composeEmailBtn.setStyle("-fx-background-color: #2563eb; -fx-text-fill: #ffffff; -fx-font-weight: bold;");
        composeEmailBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.tooltip.compose_a_new_email_or_gmail", "Compose a new email or Gmail draft")));
        composeEmailBtn.setOnAction(e -> showComposeEmailDialog(null, null, null));

        Button addTaskBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.task", "✅ Task"));
        addTaskBtn.setStyle("-fx-background-color: #059669; -fx-text-fill: #ffffff; -fx-font-weight: bold;");
        addTaskBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.tooltip.add_a_new_google_task", "Add a new Google Task")));
        addTaskBtn.setOnAction(e -> showCreateTaskDialog());

        topRow.getChildren().addAll(titleEmoji, titleBox, spacer, refreshBtn, newEventBtn, composeEmailBtn, addTaskBtn);
        headerContainer.getChildren().add(topRow);
    }

    // =========================================================================
    // LAYOUT & DRAGGABLE CONTAINER
    // =========================================================================

    /**
     * Assembles the two-column {@link #mainSplitPane}, populating the left column from
     * {@link #leftColumnOrder} and the scrollable right column from {@link #rightColumnOrder}.
     * Every block can be dragged and dropped to reorder within either column or move across columns.
     */
    private void assembleLayout() {
        double prevMainDiv = mainSplitPane.getDividerPositions().length > 0
                ? mainSplitPane.getDividerPositions()[0] : 0.62;

        mainSplitPane.getItems().clear();
        mainSplitPane.getStyleClass().add("staff-config-split-pane");

        calendarCardContainer.getChildren().clear();
        calendarCardContainer.setFillWidth(true);
        VBox.setVgrow(calendarCardContainer, Priority.ALWAYS);

        leftSplitPane.getItems().clear();
        leftSplitPane.setOrientation(Orientation.VERTICAL);
        leftSplitPane.getStyleClass().add("staff-config-split-pane");
        leftSplitPane.setStyle("-fx-background-color: transparent;");
        VBox.setVgrow(leftSplitPane, Priority.ALWAYS);

        sideCardsContainer.getChildren().clear();
        sideCardsContainer.setFillWidth(true);
        sideCardsContainer.setPadding(new Insets(0, 6, 20, 4));

        sideScrollPane.setContent(sideCardsContainer);
        sideScrollPane.setFitToWidth(true);
        sideScrollPane.setStyle("-fx-background-color: transparent; -fx-background: transparent;");

        // Populate left column in persisted order
        if (leftColumnOrder.size() <= 2) {
            for (String cardId : leftColumnOrder) {
                Node node = cardNodes.get(cardId);
                if (node != null) {
                    leftSplitPane.getItems().add(node);
                }
            }
            if (leftSplitPane.getItems().size() == 2) {
                leftSplitPane.setDividerPositions(0.60);
            }
            calendarCardContainer.getChildren().add(leftSplitPane);
        } else {
            VBox leftStack = new VBox(14);
            leftStack.setFillWidth(true);
            leftStack.setPadding(new Insets(0, 4, 20, 0));
            for (String cardId : leftColumnOrder) {
                Node node = cardNodes.get(cardId);
                if (node != null) {
                    leftStack.getChildren().add(node);
                }
            }
            ScrollPane leftScroll = new ScrollPane(leftStack);
            leftScroll.setFitToWidth(true);
            leftScroll.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
            VBox.setVgrow(leftScroll, Priority.ALWAYS);
            calendarCardContainer.getChildren().add(leftScroll);
        }

        // Populate right column in persisted order
        for (String cardId : rightColumnOrder) {
            Node node = cardNodes.get(cardId);
            if (node != null) {
                sideCardsContainer.getChildren().add(node);
            }
        }

        // Allow dropping blocks onto empty column containers as well
        attachColumnDropTarget(calendarCardContainer, true);
        attachColumnDropTarget(sideCardsContainer, false);

        mainSplitPane.getItems().addAll(calendarCardContainer, sideScrollPane);
        mainSplitPane.setDividerPositions(prevMainDiv);
    }

    /**
     * Allows dropping a dragged block onto a column container (appending it to that column when
     * dropped outside a specific card).
     *
     * @param container  target column pane
     * @param isLeftCol  {@code true} for the left column, {@code false} for the right column
     */
    private void attachColumnDropTarget(Pane container, boolean isLeftCol) {
        container.setOnDragOver(event -> {
            if (event.getDragboard().hasString()) {
                event.acceptTransferModes(TransferMode.MOVE);
            }
            event.consume();
        });
        container.setOnDragDropped(event -> {
            Dragboard db = event.getDragboard();
            boolean success = false;
            if (db.hasString()) {
                String sourceId = db.getString();
                if (cardNodes.containsKey(sourceId)) {
                    moveCardToColumnEnd(sourceId, isLeftCol);
                    success = true;
                }
            }
            event.setDropCompleted(success);
            event.consume();
        });
    }

    /**
     * Wraps a widget's content in a styled, draggable dashboard card with a title bar, drag handle
     * ({@code ⠿}), optional header controls, drop-target highlight feedback, and cross-column
     * drag-and-drop reordering support.
     *
     * @param cardId         unique card identifier used in layout persistence and drag payloads
     * @param title          display title shown in the card header
     * @param emoji          leading emoji icon shown in the card header
     * @param headerControls optional control node placed on the right side of the header, or {@code null}
     * @param content        main body node of the card
     * @return the assembled card container node
     */
    private Node wrapInDraggableCard(String cardId, String title, String emoji, Node headerControls, Node content) {
        VBox card = new VBox(8);
        card.getStyleClass().add("pa-card-container");
        card.setStyle(CARD_BASE_STYLE);

        // Drag Handle & Header Bar (all blocks are draggable to rearrange)
        HBox header = new HBox(8);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setCursor(Cursor.MOVE);
        header.setStyle("-fx-padding: 0 0 8px 0; -fx-border-color: -window-border; -fx-border-width: 0 0 1px 0;");

        Label dragHandle = new Label("⠿");
        dragHandle.setTooltip(new Tooltip("Drag to rearrange this block"));
        dragHandle.setStyle("-fx-font-size: 16px; -fx-text-fill: -text-muted; -fx-cursor: move;");

        Label iconLbl = new Label(emoji);
        iconLbl.setStyle("-fx-font-size: 16px;");

        Label titleLbl = new Label(title);
        titleLbl.setStyle("-fx-font-size: 14px; -fx-font-weight: bold; -fx-text-fill: -title-color;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        header.getChildren().addAll(dragHandle, iconLbl, titleLbl, spacer);
        if (headerControls != null) {
            header.getChildren().add(headerControls);
        }

        // Drag from the card header to rearrange within or across columns
        header.setOnDragDetected(event -> {
            Dragboard db = card.startDragAndDrop(TransferMode.MOVE);
            ClipboardContent contentMap = new ClipboardContent();
            contentMap.putString(cardId);
            db.setContent(contentMap);
            db.setDragView(card.snapshot(null, null));
            card.setOpacity(0.55);
            event.consume();
        });

        card.setOnDragOver(event -> {
            if (event.getGestureSource() != card && event.getDragboard().hasString()
                    && cardNodes.containsKey(event.getDragboard().getString())) {
                event.acceptTransferModes(TransferMode.MOVE);
            }
            event.consume();
        });

        card.setOnDragEntered(event -> {
            if (event.getGestureSource() != card && event.getDragboard().hasString()
                    && cardNodes.containsKey(event.getDragboard().getString())) {
                card.setStyle(CARD_DROP_HIGHLIGHT_STYLE);
            }
            event.consume();
        });

        card.setOnDragExited(event -> {
            card.setStyle(CARD_BASE_STYLE);
            event.consume();
        });

        card.setOnDragDropped(event -> {
            card.setStyle(CARD_BASE_STYLE);
            Dragboard db = event.getDragboard();
            boolean success = false;
            if (db.hasString()) {
                String sourceId = db.getString();
                if (cardNodes.containsKey(sourceId)) {
                    reorderCards(sourceId, cardId);
                    success = true;
                }
            }
            event.setDropCompleted(success);
            event.consume();
        });

        // Attach onDragDone to card (the gesture source) so opacity always restores cleanly
        card.setOnDragDone(event -> {
            card.setOpacity(1.0);
            card.setStyle(CARD_BASE_STYLE);
            event.consume();
        });

        VBox.setVgrow(content, Priority.ALWAYS);
        card.getChildren().addAll(header, content);
        return card;
    }

    /**
     * Moves {@code sourceCardId} to the column and position occupied by {@code targetCardId},
     * reassembles the layout, and persists the updated arrangement.
     *
     * @param sourceCardId identifier of the dragged card
     * @param targetCardId identifier of the drop-target card
     */
    private void reorderCards(String sourceCardId, String targetCardId) {
        if (sourceCardId.equals(targetCardId)) return;

        boolean targetInLeft = leftColumnOrder.contains(targetCardId);
        List<String> targetList = targetInLeft ? leftColumnOrder : rightColumnOrder;

        leftColumnOrder.remove(sourceCardId);
        rightColumnOrder.remove(sourceCardId);

        int tgtIdx = targetList.indexOf(targetCardId);
        if (tgtIdx >= 0) {
            targetList.add(tgtIdx, sourceCardId);
        } else {
            targetList.add(sourceCardId);
        }

        assembleLayout();
        savePersistedSettings();
    }

    /**
     * Appends {@code sourceCardId} to the end of the left or right column and persists the layout.
     *
     * @param sourceCardId identifier of the dragged card
     * @param toLeftColumn {@code true} to move into the left column, {@code false} for the right column
     */
    private void moveCardToColumnEnd(String sourceCardId, boolean toLeftColumn) {
        leftColumnOrder.remove(sourceCardId);
        rightColumnOrder.remove(sourceCardId);
        if (toLeftColumn) {
            leftColumnOrder.add(sourceCardId);
        } else {
            rightColumnOrder.add(sourceCardId);
        }
        assembleLayout();
        savePersistedSettings();
    }

    // =========================================================================
    // 1. CALENDAR CARD (DOMINANT VIEW)
    // =========================================================================

    /**
     * Constructs the primary Google Calendar card with navigation controls, month/day mode toggles,
     * a browser shortcut, a calendar color legend, and the scrollable body container.
     */
    private void buildCalendarCard() {
        VBox content = new VBox(8);
        VBox.setVgrow(content, Priority.ALWAYS);

        // Header controls for Calendar: Legend + Mode Switch + Nav
        HBox controls = new HBox(8);
        controls.setAlignment(Pos.CENTER_RIGHT);

        Button prevBtn = new Button("◀");
        prevBtn.getStyleClass().add("action-button");
        prevBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.tooltip.previous_month_or_day", "Previous month or day")));
        prevBtn.setOnAction(e -> {
            // Step by one day in agenda mode or one month in grid mode, keeping currentMonth aligned
            if ("DAY".equalsIgnoreCase(calendarViewMode)) {
                selectedDate = selectedDate.minusDays(1);
                currentMonth = YearMonth.from(selectedDate);
            } else {
                currentMonth = currentMonth.minusMonths(1);
            }
            refreshCalendarData();
        });

        monthYearLabel.setStyle("-fx-font-weight: bold; -fx-font-size: 13px; -fx-text-fill: -text-color;");

        Button nextBtn = new Button("▶");
        nextBtn.getStyleClass().add("action-button");
        nextBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.tooltip.next_month_or_day", "Next month or day")));
        nextBtn.setOnAction(e -> {
            if ("DAY".equalsIgnoreCase(calendarViewMode)) {
                selectedDate = selectedDate.plusDays(1);
                currentMonth = YearMonth.from(selectedDate);
            } else {
                currentMonth = currentMonth.plusMonths(1);
            }
            refreshCalendarData();
        });

        Button todayBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.today", "Today"));
        todayBtn.getStyleClass().add("action-button");
        todayBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.tooltip.jump_to_today_s_date", "Jump to today's date")));
        todayBtn.setOnAction(e -> {
            selectedDate = LocalDate.now();
            currentMonth = YearMonth.now();
            refreshCalendarData();
        });

        // Mode switch buttons
        monthViewBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.tooltip.switch_calendar_to_monthly_grid_view", "Switch calendar to monthly grid view")));
        dayViewBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.tooltip.switch_calendar_to_daily_agenda_view", "Switch calendar to daily agenda view")));
        monthViewBtn.setStyle(calendarViewMode.equals("MONTH") ? "-fx-background-color: -accent-color; -fx-text-fill: #ffffff;" : "");
        dayViewBtn.setStyle(calendarViewMode.equals("DAY") ? "-fx-background-color: -accent-color; -fx-text-fill: #ffffff;" : "");

        monthViewBtn.setOnAction(e -> {
            calendarViewMode = "MONTH";
            monthViewBtn.setStyle("-fx-background-color: -accent-color; -fx-text-fill: #ffffff;");
            dayViewBtn.setStyle("");
            savePersistedSettings();
            refreshCalendarData();
        });

        dayViewBtn.setOnAction(e -> {
            calendarViewMode = "DAY";
            dayViewBtn.setStyle("-fx-background-color: -accent-color; -fx-text-fill: #ffffff;");
            monthViewBtn.setStyle("");
            savePersistedSettings();
            refreshCalendarData();
        });

        Button openBrowserCalBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.google", "🌐 Google"));
        openBrowserCalBtn.getStyleClass().add("action-button");
        openBrowserCalBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.tooltip.open_in_google_calendar_web", "Open in Google Calendar web")));
        openBrowserCalBtn.setOnAction(e -> openUrlInBrowser("https://calendar.google.com/calendar/r"));

        controls.getChildren().addAll(prevBtn, monthYearLabel, nextBtn, todayBtn, new Separator(javafx.geometry.Orientation.VERTICAL), monthViewBtn, dayViewBtn, openBrowserCalBtn);

        // Calendar Legend Bar
        calendarLegendPane.setStyle("-fx-padding: 4px 0;");

        // Body container (switchable between month grid and day agenda)
        calendarBodyScrollPane.setFitToWidth(true);
        calendarBodyScrollPane.setFitToHeight(true);
        calendarBodyScrollPane.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
        VBox.setVgrow(calendarBodyScrollPane, Priority.ALWAYS);

        monthGrid.setHgap(4);
        monthGrid.setVgap(4);
        monthGrid.setStyle("-fx-background-color: transparent;");

        dayAgendaContainer.setPadding(new Insets(8));
        dayAgendaContainer.setFillWidth(true);

        content.getChildren().addAll(calendarLegendPane, calendarBodyScrollPane);

        Node wrapped = wrapInDraggableCard("card-calendar", "Google Calendar", "📅", controls, content);
        cardNodes.put("card-calendar", wrapped);
    }

    /**
     * Refreshes the calendar legend, header label, and active body view ({@link #monthGrid} or
     * {@link #dayAgendaContainer}) based on {@link #calendarViewMode}. Must run on the FX thread.
     */
    private void updateCalendarDisplay() {
        renderCalendarLegend();

        if ("DAY".equalsIgnoreCase(calendarViewMode)) {
            monthYearLabel.setText(selectedDate.format(DateTimeFormatter.ofPattern("EEE, MMM d, yyyy")));
            renderDayAgendaView();
            calendarBodyScrollPane.setContent(dayAgendaContainer);
        } else {
            monthYearLabel.setText(currentMonth.format(MONTH_YEAR_FMT));
            renderMonthGridView();
            calendarBodyScrollPane.setContent(monthGrid);
        }
    }

    /**
     * Populates {@link #calendarLegendPane} with colored circle indicators and names for every
     * calendar in {@link #calendarList}.
     */
    private void renderCalendarLegend() {
        calendarLegendPane.getChildren().clear();
        for (CalendarInfo cal : calendarList) {
            HBox item = new HBox(5);
            item.setAlignment(Pos.CENTER_LEFT);

            Circle dot = new Circle(5);
            try {
                dot.setFill(Color.web(cal.backgroundColor()));
            } catch (Exception e) {
                // Fall back to default indigo if the calendar color string is missing or invalid
                dot.setFill(Color.web("#6366f1"));
            }

            Label lbl = new Label(cal.summary());
            lbl.setStyle("-fx-font-size: 11px; -fx-text-fill: -text-color;");

            item.getChildren().addAll(dot, lbl);
            calendarLegendPane.getChildren().add(item);
        }
    }

    /**
     * Renders the seven-column monthly calendar grid for {@link #currentMonth}, highlighting today
     * and {@link #selectedDate}, displaying up to 10 color-coded event chips per day, and wiring
     * single-click selection and double-click/chip drill-down into daily agenda mode.
     */
    private void renderMonthGridView() {
        monthGrid.getChildren().clear();
        monthGrid.getColumnConstraints().clear();
        monthGrid.getRowConstraints().clear();

        // Distribute 7 weekday columns evenly across the grid width
        for (int i = 0; i < 7; i++) {
            ColumnConstraints col = new ColumnConstraints();
            col.setPercentWidth(100.0 / 7.0);
            monthGrid.getColumnConstraints().add(col);
        }

        // Days of week header
        String[] dayNames = {"Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"};
        for (int i = 0; i < 7; i++) {
            Label dayHeader = new Label(dayNames[i]);
            dayHeader.setAlignment(Pos.CENTER);
            dayHeader.setMaxWidth(Double.MAX_VALUE);
            dayHeader.setStyle("-fx-font-weight: bold; -fx-font-size: 11px; -fx-text-fill: -text-muted; -fx-padding: 4px;");
            monthGrid.add(dayHeader, i, 0);
        }

        LocalDate firstDay = currentMonth.atDay(1);
        // Convert ISO DayOfWeek (Mon=1..Sun=7) to 0-based Sunday-first column index
        int dayOfWeekOffset = firstDay.getDayOfWeek().getValue() % 7; // 0 for Sunday
        int lengthOfMonth = currentMonth.lengthOfMonth();

        int row = 1;
        int col = dayOfWeekOffset;

        LocalDate today = LocalDate.now();

        for (int day = 1; day <= lengthOfMonth; day++) {
            LocalDate date = currentMonth.atDay(day);
            VBox dayCell = new VBox(2);
            dayCell.setMinHeight(85);
            dayCell.setPadding(new Insets(4));

            boolean isToday = date.equals(today);
            boolean isSelected = date.equals(selectedDate);

            // Selection border takes precedence over today's highlight border
            String baseStyle = "-fx-background-color: " + (isToday ? "rgba(99, 102, 241, 0.18);" : "rgba(255, 255, 255, 0.04);") +
                    "-fx-background-radius: 6px; -fx-border-radius: 6px; -fx-border-width: 1px; -fx-border-color: " +
                    (isSelected ? "-accent-color;" : (isToday ? "rgba(99, 102, 241, 0.6);" : "rgba(255, 255, 255, 0.08);"));

            dayCell.setStyle(baseStyle);

            HBox dayNumBox = new HBox();
            dayNumBox.setAlignment(Pos.CENTER_LEFT);
            Label dayNum = new Label(String.valueOf(day));
            dayNum.setStyle("-fx-font-weight: " + (isToday ? "bold;" : "normal;") + " -fx-font-size: 11px; -fx-text-fill: " + (isToday ? "-accent-color;" : "-text-color;"));
            dayNumBox.getChildren().add(dayNum);
            dayCell.getChildren().add(dayNumBox);

            // Filter events for this day using matchesDate helper
            List<CalendarEventItem> dayEvents = calendarEvents.stream()
                    .filter(ev -> ev.matchesDate(date))
                    .toList();

            int maxVisibleChips = 10;
            int chipCount = 0;
            for (CalendarEventItem ev : dayEvents) {
                if (chipCount < maxVisibleChips) {
                    Label chip = new Label(ev.summary());
                    chip.setMaxWidth(Double.MAX_VALUE);
                    chip.setEllipsisString("…");
                    chip.setTooltip(new Tooltip(ev.summary() + " (" + ev.displayTimeRange() + ")\n" + ev.calendarName() + (ev.location().isBlank() ? "" : "\n📍 " + ev.location())));

                    String bg = (ev.calendarColor() != null && ev.calendarColor().startsWith("#")) ? ev.calendarColor() : "#6366f1";
                    chip.setStyle("-fx-background-color: " + bg + "; -fx-text-fill: #ffffff; -fx-background-radius: 4px; -fx-font-size: 9px; -fx-padding: 2px 4px; -fx-font-weight: 600; -fx-cursor: hand;");
                    final LocalDate targetDate = date;
                    chip.setOnMouseClicked(e -> {
                        // Clicking an event chip jumps directly to that day's agenda and consumes the event so the cell handler does not run twice
                        selectedDate = targetDate;
                        calendarViewMode = "DAY";
                        dayViewBtn.setStyle("-fx-background-color: -accent-color; -fx-text-fill: #ffffff;");
                        monthViewBtn.setStyle("");
                        savePersistedSettings();
                        updateCalendarDisplay();
                        e.consume();
                    });
                    dayCell.getChildren().add(chip);
                    chipCount++;
                }
            }

            // Show overflow indicator if more than maxVisibleChips events exist on this date
            if (dayEvents.size() > maxVisibleChips) {
                int hiddenCount = dayEvents.size() - maxVisibleChips;
                Label moreChip = new Label("+" + hiddenCount + " more…");
                moreChip.setMaxWidth(Double.MAX_VALUE);
                moreChip.setStyle("-fx-background-color: rgba(99, 102, 241, 0.25); -fx-text-fill: -accent-color; -fx-background-radius: 4px; -fx-font-size: 9px; -fx-padding: 1px 4px; -fx-font-weight: bold; -fx-cursor: hand;");
                final LocalDate targetDate = date;
                moreChip.setOnMouseClicked(e -> {
                    selectedDate = targetDate;
                    calendarViewMode = "DAY";
                    dayViewBtn.setStyle("-fx-background-color: -accent-color; -fx-text-fill: #ffffff;");
                    monthViewBtn.setStyle("");
                    savePersistedSettings();
                    updateCalendarDisplay();
                    e.consume();
                });
                dayCell.getChildren().add(moreChip);
            }

            final LocalDate clickedDate = date;
            dayCell.setCursor(Cursor.HAND);
            dayCell.setOnMouseClicked(e -> {
                selectedDate = clickedDate;
                // Double-clicking a cell drills into the day agenda; single-click updates selection styling
                if (e.getClickCount() == 2) {
                    calendarViewMode = "DAY";
                    dayViewBtn.setStyle("-fx-background-color: -accent-color; -fx-text-fill: #ffffff;");
                    monthViewBtn.setStyle("");
                    savePersistedSettings();
                    updateCalendarDisplay();
                } else {
                    updateCalendarDisplay();
                }
            });

            monthGrid.add(dayCell, col, row);

            col++;
            if (col > 6) {
                col = 0;
                row++;
            }
        }
    }

    /**
     * Renders the chronological daily agenda list for {@link #selectedDate}, showing an empty-state
     * prompt when no events match or detailed rows with edit, delete, and Google Calendar web actions.
     */
    private void renderDayAgendaView() {
        dayAgendaContainer.getChildren().clear();

        List<CalendarEventItem> dayEvents = calendarEvents.stream()
                .filter(ev -> ev.matchesDate(selectedDate))
                .sorted(Comparator.comparing(CalendarEventItem::startDateTime))
                .toList();

        HBox dayHeader = new HBox(12);
        dayHeader.setAlignment(Pos.CENTER_LEFT);
        dayHeader.setStyle("-fx-padding: 8px 12px; -fx-background-color: rgba(255, 255, 255, 0.03); -fx-background-radius: 8px; -fx-border-color: -window-border; -fx-border-width: 1px; -fx-border-radius: 8px;");

        Button prevDayBtn = new Button("◀");
        prevDayBtn.getStyleClass().add("action-button");
        prevDayBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.tooltip.previous_day", "Previous day")));
        prevDayBtn.setOnAction(e -> {
            selectedDate = selectedDate.minusDays(1);
            currentMonth = YearMonth.from(selectedDate);
            refreshCalendarData();
        });

        Label dayTitle = new Label(selectedDate.format(DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy")));
        dayTitle.setStyle("-fx-font-size: 15px; -fx-font-weight: bold; -fx-text-fill: -title-color;");

        Label countBadge = new Label(dayEvents.size() + " Event" + (dayEvents.size() == 1 ? "" : "s"));
        countBadge.setStyle("-fx-background-color: rgba(99, 102, 241, 0.25); -fx-text-fill: -accent-color; -fx-font-size: 11px; -fx-font-weight: bold; -fx-padding: 3px 8px; -fx-background-radius: 12px;");

        Button nextDayBtn = new Button("▶");
        nextDayBtn.getStyleClass().add("action-button");
        nextDayBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.tooltip.next_day", "Next day")));
        nextDayBtn.setOnAction(e -> {
            selectedDate = selectedDate.plusDays(1);
            currentMonth = YearMonth.from(selectedDate);
            refreshCalendarData();
        });

        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);

        Button addEventBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.add_event_on_this_day", "➕ Add Event on This Day"));
        addEventBtn.setStyle("-fx-background-color: #4f46e5; -fx-text-fill: #ffffff; -fx-font-weight: bold;");
        addEventBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.tooltip.create_a_new_event_on_the", "Create a new event on the selected day")));
        addEventBtn.setOnAction(e -> showCreateEventDialog());

        dayHeader.getChildren().addAll(prevDayBtn, dayTitle, countBadge, nextDayBtn, sp, addEventBtn);
        dayAgendaContainer.getChildren().add(dayHeader);

        // Early exit with an empty-state call-to-action when no events fall on selectedDate
        if (dayEvents.isEmpty()) {
            VBox emptyBox = new VBox(10);
            emptyBox.setAlignment(Pos.CENTER);
            emptyBox.setPadding(new Insets(50, 20, 50, 20));
            emptyBox.setStyle("-fx-background-color: rgba(255, 255, 255, 0.02); -fx-background-radius: 8px; -fx-border-color: rgba(255, 255, 255, 0.05); -fx-border-style: dashed; -fx-border-radius: 8px;");

            Label emptyIcon = new Label("📅");
            emptyIcon.setStyle("-fx-font-size: 32px;");

            Label emptyLbl = new Label("No scheduled calendar events for " + selectedDate.format(DATE_CHIP_FMT));
            emptyLbl.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 13px; -fx-font-weight: 500;");

            Button quickAddBtn = new Button("➕ Create Event for " + selectedDate.format(DATE_CHIP_FMT));
            quickAddBtn.setStyle("-fx-background-color: #4f46e5; -fx-text-fill: #ffffff;");
            quickAddBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t(
                    "plugin.pa.tooltip.create_event_for_date",
                    "Create a new event for {0}", selectedDate.format(DATE_CHIP_FMT))));
            quickAddBtn.setOnAction(e -> showCreateEventDialog());

            emptyBox.getChildren().addAll(emptyIcon, emptyLbl, quickAddBtn);
            dayAgendaContainer.getChildren().add(emptyBox);
            return;
        }

        for (CalendarEventItem ev : dayEvents) {
            HBox row = new HBox(12);
            row.setAlignment(Pos.CENTER_LEFT);
            String borderColor = (ev.calendarColor() != null && ev.calendarColor().startsWith("#")) ? ev.calendarColor() : "#6366f1";
            row.setStyle("-fx-background-color: rgba(255, 255, 255, 0.04); -fx-background-radius: 6px; -fx-padding: 10px 14px; -fx-border-color: " + borderColor + "; -fx-border-width: 0 0 0 4px;");

            VBox timeBox = new VBox(3);
            timeBox.setMinWidth(110);
            Label timeLbl = new Label(ev.displayTimeRange());
            timeLbl.setStyle("-fx-font-weight: bold; -fx-font-size: 12px; -fx-text-fill: -accent-color;");

            Label calBadge = new Label(ev.calendarName());
            calBadge.setStyle("-fx-background-color: " + borderColor + "; -fx-text-fill: #ffffff; -fx-font-size: 9px; -fx-font-weight: bold; -fx-padding: 2px 6px; -fx-background-radius: 4px;");
            timeBox.getChildren().addAll(timeLbl, calBadge);

            VBox infoBox = new VBox(3);
            HBox.setHgrow(infoBox, Priority.ALWAYS);
            Label summaryLbl = new Label(ev.summary());
            summaryLbl.setStyle("-fx-font-size: 13px; -fx-font-weight: bold; -fx-text-fill: -text-color;");
            infoBox.getChildren().add(summaryLbl);

            if (!ev.location().isBlank()) {
                Label locLbl = new Label("📍 " + ev.location());
                locLbl.setStyle("-fx-font-size: 11px; -fx-text-fill: -text-muted;");
                infoBox.getChildren().add(locLbl);
            }

            if (!ev.description().isBlank()) {
                Label descLbl = new Label(ev.description());
                descLbl.setStyle("-fx-font-size: 11px; -fx-text-fill: -text-muted;");
                descLbl.setWrapText(true);
                infoBox.getChildren().add(descLbl);
            }

            HBox actions = new HBox(6);
            actions.setAlignment(Pos.CENTER_RIGHT);

            Button editBtn = new Button();
            editBtn.setGraphic(UiIcons.edit(13, "-text-color"));
            editBtn.getStyleClass().add("action-button");
            editBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.tooltip.edit_event", "Edit event")));
            editBtn.setOnAction(e -> showEditEventDialog(ev));

            Button delBtn = new Button();
            delBtn.setGraphic(UiIcons.trash(13));
            delBtn.getStyleClass().addAll("settings-btn", "settings-remove-btn");
            delBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.tooltip.delete_event", "Delete event")));
            delBtn.setOnAction(e -> confirmDeleteEvent(ev));

            Button linkBtn = new Button("🌐");
            linkBtn.getStyleClass().add("action-button");
            linkBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.tooltip.open_in_google_calendar", "Open in Google Calendar")));
            linkBtn.setOnAction(e -> openUrlInBrowser(ev.htmlLink()));

            actions.getChildren().addAll(editBtn, delBtn, linkBtn);
            row.getChildren().addAll(timeBox, infoBox, actions);
            dayAgendaContainer.getChildren().add(row);
        }
    }

    // =========================================================================
    // 1b. STAFF BRIEFS & UPDATES CARD
    // =========================================================================

    /**
     * Constructs the Staff Briefs &amp; Updates side card displaying brief entries inserted by
     * Nadia and specialist staff personas, with per-item click-off checkboxes and close buttons.
     */
    private void buildBriefsCard() {
        VBox content = new VBox(8);
        VBox.setVgrow(content, Priority.ALWAYS);

        HBox controls = new HBox(6);
        controls.setAlignment(Pos.CENTER_RIGHT);

        briefCountBadge.setStyle("-fx-background-color: #6366f1; -fx-text-fill: #ffffff; -fx-font-size: 10px; -fx-font-weight: bold; -fx-padding: 2px 7px; -fx-background-radius: 10px;");
        briefCountBadge.setVisible(false);
        briefCountBadge.setManaged(false);

        Button refreshBriefsBtn = new Button("🔄");
        refreshBriefsBtn.getStyleClass().add("action-button");
        refreshBriefsBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.tooltip.refresh_staff_briefs", "Refresh staff briefs")));
        refreshBriefsBtn.setOnAction(e -> refreshBriefsData());

        clearAllBriefsBtn.getStyleClass().add("action-button");
        clearAllBriefsBtn.setStyle("-fx-font-size: 11px;");
        clearAllBriefsBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.tooltip.close_and_dismiss_all_brief_entries", "Close and dismiss all brief entries")));
        clearAllBriefsBtn.setDisable(true);
        clearAllBriefsBtn.setOnAction(e -> clearAllBriefEntries());

        controls.getChildren().addAll(briefCountBadge, refreshBriefsBtn, clearAllBriefsBtn);

        briefListContainer.setFillWidth(true);
        VBox.setVgrow(briefListContainer, Priority.ALWAYS);
        briefListContainer.setPrefHeight(260);

        briefStaffTabPane.getStyleClass().addAll("settings-tab-pane", "wave5-tab-pane");
        briefStaffTabPane.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        VBox.setVgrow(briefStaffTabPane, Priority.ALWAYS);
        briefStaffTabPane.getSelectionModel().selectedItemProperty().addListener((obs, oldTab, newTab) -> {
            if (newTab != null && newTab.getUserData() instanceof String staffKey) {
                selectedBriefStaffKey = staffKey;
            }
        });

        content.getChildren().add(briefListContainer);

        Node wrapped = wrapInDraggableCard("card-briefs", "Staff Briefs & Updates", "📋", controls, content);
        cardNodes.put("card-briefs", wrapped);
    }

    /**
     * Renders {@link #staffBriefs} grouped into one tab per staff member inside
     * {@link #briefStaffTabPane}. Each report entry includes a click-off {@link CheckBox} and
     * close ({@code ✕}) button allowing the user to dismiss and remove it from the brief store.
     */
    private void renderStaffBriefs() {
        briefListContainer.getChildren().clear();
        briefStaffTabPane.getTabs().clear();

        int count = staffBriefs != null ? staffBriefs.size() : 0;
        briefCountBadge.setText(String.valueOf(count));
        briefCountBadge.setVisible(count > 0);
        briefCountBadge.setManaged(count > 0);
        clearAllBriefsBtn.setDisable(count == 0);

        if (count == 0) {
            Label empty = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.all_caught_up_no_pending_staff", "All caught up — no pending staff brief entries."));
            empty.setStyle("-fx-text-fill: -text-muted; -fx-padding: 15px;");
            briefListContainer.getChildren().add(empty);
            return;
        }

        // Group briefs by staff persona name (alphabetical tab order)
        Map<String, List<StaffBriefItem>> byStaff = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (StaffBriefItem item : staffBriefs) {
            String staffName = (item.staffName() != null && !item.staffName().isBlank())
                    ? item.staffName().trim() : "Staff";
            byStaff.computeIfAbsent(staffName, k -> new ArrayList<>()).add(item);
        }

        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("MMM d, h:mm a");
        Tab tabToSelect = null;

        for (Map.Entry<String, List<StaffBriefItem>> entry : byStaff.entrySet()) {
            String staffName = entry.getKey();
            List<StaffBriefItem> items = entry.getValue();

            VBox staffReportsBox = new VBox(8);
            staffReportsBox.setFillWidth(true);
            staffReportsBox.setPadding(new Insets(10, 8, 10, 8));
            staffReportsBox.setStyle("-fx-background-color: transparent;");

            for (StaffBriefItem item : items) {
                staffReportsBox.getChildren().add(buildBriefReportRow(item, fmt));
            }

            ScrollPane staffScroll = new ScrollPane(staffReportsBox);
            staffScroll.setFitToWidth(true);
            staffScroll.setStyle("-fx-background-color: transparent; -fx-background: transparent;");

            Tab staffTab = new Tab("👤 " + staffName + " (" + items.size() + ")", staffScroll);
            staffTab.setClosable(false);
            staffTab.setUserData(staffName);
            briefStaffTabPane.getTabs().add(staffTab);

            if (staffName.equalsIgnoreCase(selectedBriefStaffKey)) {
                tabToSelect = staffTab;
            }
        }

        if (tabToSelect != null) {
            briefStaffTabPane.getSelectionModel().select(tabToSelect);
        } else if (!briefStaffTabPane.getTabs().isEmpty()) {
            briefStaffTabPane.getSelectionModel().select(0);
        }

        briefListContainer.getChildren().add(briefStaffTabPane);
    }

    /**
     * Builds a single dismissible staff brief report card row with click-off checkbox, category
     * badge, timestamp, close button, and rendered Markdown body.
     *
     * @param item staff brief record
     * @param fmt  timestamp formatter
     * @return styled {@link VBox} report card
     */
    private VBox buildBriefReportRow(StaffBriefItem item, DateTimeFormatter fmt) {
        VBox row = new VBox(6);
        row.getStyleClass().add("pa-brief-row");
        row.setStyle("-fx-background-color: rgba(255, 255, 255, 0.04); -fx-background-radius: 6px; -fx-padding: 8px 10px; -fx-border-color: rgba(99, 102, 241, 0.25); -fx-border-width: 1px; -fx-border-radius: 6px;");

        HBox top = new HBox(6);
        top.setAlignment(Pos.CENTER_LEFT);

        CheckBox checkOff = new CheckBox();
        checkOff.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.tooltip.check_off_to_close_this_brief", "Check off to close this brief entry")));
        checkOff.setCursor(Cursor.HAND);
        checkOff.setOnAction(e -> {
            if (checkOff.isSelected()) {
                dismissBriefEntry(item);
            }
        });

        String catText = (item.category() != null && !item.category().isBlank()) ? item.category().toUpperCase(Locale.ROOT) : "BRIEF";
        Label categoryBadge = new Label(catText);
        categoryBadge.setStyle("-fx-background-color: rgba(14, 165, 233, 0.22); -fx-text-fill: #38bdf8; -fx-font-size: 9px; -fx-font-weight: bold; -fx-padding: 2px 6px; -fx-background-radius: 4px;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Label timeLbl = new Label(item.dateTime() != null ? item.dateTime().format(fmt) : "Recent");
        timeLbl.setStyle("-fx-font-size: 10px; -fx-text-fill: -text-muted;");

        Button closeBtn = new Button("✕");
        closeBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.tooltip.close_and_dismiss_brief_entry", "Close and dismiss brief entry")));
        closeBtn.setCursor(Cursor.HAND);
        closeBtn.setStyle("-fx-font-size: 11px; -fx-font-weight: bold; -fx-padding: 2px 6px;");
        closeBtn.setOnAction(e -> dismissBriefEntry(item));

        top.getChildren().addAll(checkOff, categoryBadge, spacer, timeLbl, closeBtn);

        VBox bodyMarkdown = com.nadia.app.plugin.api.ui.PluginMarkdownRenderer.render(
                item.text() != null ? item.text().trim() : "",
                this::openUrlInBrowser);
        bodyMarkdown.setPadding(new Insets(2, 0, 0, 24));

        row.getChildren().addAll(top, bodyMarkdown);
        return row;
    }

    /**
     * Dismisses a single brief entry: removes it immediately from the visible list for responsive UI
     * feedback and deletes it asynchronously from the host brief store via {@link #paService}.
     *
     * @param item the brief entry to check off and close
     */
    private void dismissBriefEntry(StaffBriefItem item) {
        if (item == null) {
            return;
        }
        // Optimistically remove from UI list so the card updates immediately on click
        this.staffBriefs = this.staffBriefs.stream()
                .filter(b -> b.id() != item.id())
                .toList();
        renderStaffBriefs();

        if (paService != null) {
            Thread.ofVirtual().name("pa-brief-dismiss").start(() -> {
                try {
                    paService.dismissBriefEntry(item.id());
                } catch (Exception e) {
                    logger.warn("[PersonalAssistantView] Failed to dismiss brief {}: {}", item.id(), e.getMessage());
                    refreshBriefsData();
                }
            });
        }
    }

    /**
     * Clears and closes out all visible staff brief entries both in the UI and the persistent host store.
     */
    private void clearAllBriefEntries() {
        this.staffBriefs = new ArrayList<>();
        renderStaffBriefs();
        if (paService != null) {
            Thread.ofVirtual().name("pa-brief-clear").start(() -> {
                try {
                    paService.clearAllBriefEntries();
                } catch (Exception e) {
                    logger.warn("[PersonalAssistantView] Failed to clear brief entries: {}", e.getMessage());
                    refreshBriefsData();
                }
            });
        }
    }

    /**
     * Fetches all active staff brief entries on a virtual thread and re-renders {@link #briefListContainer}
     * on the JavaFX Application Thread.
     */
    public void refreshBriefsData() {
        if (paService == null) {
            return;
        }
        Thread.ofVirtual().name("pa-briefs-sync").start(() -> {
            try {
                List<StaffBriefItem> fetched = paService.getStaffBriefEntries();
                this.staffBriefs = fetched != null ? new ArrayList<>(fetched) : new ArrayList<>();
                Platform.runLater(this::renderStaffBriefs);
            } catch (Exception e) {
                logger.warn("[PersonalAssistantView] Briefs fetch error: {}", e.getMessage());
            }
        });
    }

    // =========================================================================
    // 2. EMAIL & DRAFTS CARD
    // =========================================================================

    /**
     * Constructs the Gmail &amp; Personal Assistant Drafts side card with an importance/all-today
     * filter toggle, a compose button, and a scrollable email list.
     */
    private void buildEmailCard() {
        VBox content = new VBox(8);
        VBox.setVgrow(content, Priority.ALWAYS);

        HBox controls = new HBox(8);
        controls.setAlignment(Pos.CENTER_RIGHT);

        emailFilterToggle.setSelected(!showAllEmails);
        emailFilterToggle.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.tooltip.toggle_between_important_drafts_and_all", "Toggle between Important/Drafts and all emails from today")));
        emailFilterToggle.setOnAction(e -> {
            // Selected toggle corresponds to important/drafts mode; unselected shows all today's emails
            showAllEmails = !emailFilterToggle.isSelected();
            emailFilterToggle.setText(showAllEmails ? "📬 All Today's Emails" : "⭐ Important & Drafts");
            refreshEmailData();
        });

        Button composeBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.compose_2", "➕ Compose"));
        composeBtn.getStyleClass().add("action-button");
        composeBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.tooltip.compose_a_new_email_or_draft", "Compose a new email or draft")));
        composeBtn.setOnAction(e -> showComposeEmailDialog(null, null, null));

        controls.getChildren().addAll(emailFilterToggle, composeBtn);

        emailListContainer.setFillWidth(true);
        VBox.setVgrow(emailListContainer, Priority.ALWAYS);

        ScrollPane sp = new ScrollPane(emailListContainer);
        sp.setFitToWidth(true);
        sp.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
        sp.setPrefHeight(230);
        VBox.setVgrow(sp, Priority.ALWAYS);

        content.getChildren().add(sp);

        Node wrapped = wrapInDraggableCard("card-email", "Gmail & Personal Assistant Drafts", "✉️", controls, content);
        cardNodes.put("card-email", wrapped);
    }

    /**
     * Renders {@link #emailsList} into {@link #emailListContainer}, displaying status badges
     * ({@code DRAFT}, {@code AI DRAFT}, {@code IMPORTANT}, {@code UNREAD}) and context-specific
     * action toolbars for drafts versus received emails.
     */
    private void renderEmailList() {
        emailListContainer.getChildren().clear();

        if (emailsList.isEmpty()) {
            Label empty = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.no_emails_found", "No emails found."));
            empty.setStyle("-fx-text-fill: -text-muted; -fx-padding: 20px;");
            emailListContainer.getChildren().add(empty);
            return;
        }

        for (EmailItem email : emailsList) {
            VBox row = new VBox(4);
            row.setStyle("-fx-background-color: rgba(255, 255, 255, 0.04); -fx-background-radius: 6px; -fx-padding: 8px; -fx-border-color: rgba(255, 255, 255, 0.08); -fx-border-width: 1px; -fx-border-radius: 6px;");

            HBox top = new HBox(6);
            top.setAlignment(Pos.CENTER_LEFT);

            if (email.isDraft()) {
                Label draftBadge = new Label("DRAFT");
                draftBadge.setStyle("-fx-background-color: #ec4899; -fx-text-fill: #ffffff; -fx-font-size: 9px; -fx-font-weight: bold; -fx-padding: 2px 6px; -fx-background-radius: 4px;");
                top.getChildren().add(draftBadge);
            }
            if (email.isAiDraft()) {
                Label aiBadge = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.ai_draft", "🤖 AI DRAFT"));
                aiBadge.setStyle("-fx-background-color: #8b5cf6; -fx-text-fill: #ffffff; -fx-font-size: 9px; -fx-font-weight: bold; -fx-padding: 2px 6px; -fx-background-radius: 4px;");
                top.getChildren().add(aiBadge);
            }
            if (email.isImportant()) {
                Label impBadge = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.important", "⭐ IMPORTANT"));
                impBadge.setStyle("-fx-background-color: #f59e0b; -fx-text-fill: #000000; -fx-font-size: 9px; -fx-font-weight: bold; -fx-padding: 2px 6px; -fx-background-radius: 4px;");
                top.getChildren().add(impBadge);
            }
            if (email.isUnread()) {
                Label unreadBadge = new Label("UNREAD");
                unreadBadge.setStyle("-fx-background-color: #3b82f6; -fx-text-fill: #ffffff; -fx-font-size: 9px; -fx-font-weight: bold; -fx-padding: 2px 6px; -fx-background-radius: 4px;");
                top.getChildren().add(unreadBadge);
            }

            // Drafts display the intended recipient; incoming messages display the sender
            String partyText;
            if (email.isDraft()) {
                partyText = (email.to() != null && !email.to().isBlank()) ? "To: " + email.to() : "To: (Draft)";
            } else {
                partyText = (email.from() != null && !email.from().isBlank()) ? email.from() : "Unknown Sender";
            }
            Label partyLbl = new Label(partyText);
            partyLbl.setStyle("-fx-font-weight: " + (email.isUnread() ? "bold;" : "normal;") + " -fx-font-size: 11px; -fx-text-fill: -text-color;");

            Region sp = new Region();
            HBox.setHgrow(sp, Priority.ALWAYS);

            Label dateLbl = new Label(email.dateStr());
            dateLbl.setStyle("-fx-font-size: 10px; -fx-text-fill: -text-muted;");

            top.getChildren().addAll(partyLbl, sp, dateLbl);

            Label subjLbl = new Label(email.subject());
            subjLbl.setStyle("-fx-font-weight: bold; -fx-font-size: 12px; -fx-text-fill: " + (email.isDraft() ? "#f472b6;" : "-title-color;"));

            Label snipLbl = new Label(email.snippet());
            snipLbl.setStyle("-fx-font-size: 11px; -fx-text-fill: -text-muted;");
            snipLbl.setWrapText(true);

            // Action toolbar for this email
            HBox actions = new HBox(6);
            actions.setAlignment(Pos.CENTER_RIGHT);
            actions.setStyle("-fx-padding: 4px 0 0 0;");

            // Branch available actions based on whether the item is a mutable draft or a received message
            if (email.isDraft()) {
                Button viewBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.view", "👁️ View"));
                viewBtn.setStyle("-fx-font-size: 10px;");
                viewBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.tooltip.view_full_draft_email", "View full draft email")));
                viewBtn.setOnAction(e -> showViewEmailDialog(email));

                Button editBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.edit_draft", "Edit Draft"));
                editBtn.setGraphic(UiIcons.edit(11, "-title-color"));
                editBtn.setGraphicTextGap(5);
                editBtn.setStyle("-fx-font-size: 10px; -fx-background-color: rgba(99, 102, 241, 0.25); -fx-text-fill: -title-color; -fx-font-weight: bold;");
                editBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.tooltip.edit_this_gmail_draft", "Edit this Gmail draft")));
                // Prefer Gmail's draftId when available, falling back to message id
                editBtn.setOnAction(e -> showComposeEmailDialog(email.draftId() != null ? email.draftId() : email.id(), email.to(), email.subject(), email.snippet()));

                Button sendBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.send_now", "📤 Send Now"));
                sendBtn.setStyle("-fx-font-size: 10px; -fx-background-color: rgba(34, 197, 94, 0.25); -fx-text-fill: #4ade80; -fx-font-weight: bold;");
                sendBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.tooltip.send_this_draft_email_immediately", "Send this draft email immediately")));
                sendBtn.setOnAction(e -> handleSendDraft(email));

                Button discardBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.discard", "Discard"));
                discardBtn.setGraphic(UiIcons.trash(11));
                discardBtn.setGraphicTextGap(5);
                discardBtn.getStyleClass().addAll("settings-btn", "settings-remove-btn");
                discardBtn.setStyle("-fx-font-size: 10px; -fx-text-fill: #ffffff;");
                discardBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.tooltip.delete_and_discard_this_draft", "Delete and discard this draft")));
                discardBtn.setOnAction(e -> handleDeleteDraft(email));

                actions.getChildren().addAll(viewBtn, editBtn, sendBtn, discardBtn);
            } else {
                Button viewBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.view", "👁️ View"));
                viewBtn.setStyle("-fx-font-size: 10px;");
                viewBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.tooltip.view_full_email_message", "View full email message")));
                viewBtn.setOnAction(e -> showViewEmailDialog(email));

                Button draftBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.draft_reply_personal_assistant", "✨ Draft Reply (@Personal Assistant)"));
                draftBtn.setStyle("-fx-font-size: 10px; -fx-background-color: rgba(99, 102, 241, 0.28); -fx-text-fill: -title-color; -fx-font-weight: bold; -fx-padding: 3px 8px; -fx-background-radius: 4px;");
                draftBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.tooltip.have_personal_assistant_staff_formulate_a", "Have @Personal Assistant staff formulate a draft reply and store it in Gmail with 'Draft' label")));
                draftBtn.setOnAction(e -> handleAiDraftResponse(email));

                Button markBtn = new Button(email.isUnread() ? "Mark Read" : "Mark Unread");
                markBtn.setStyle("-fx-font-size: 10px;");
                markBtn.setTooltip(new Tooltip(email.isUnread()
                        ? com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.tooltip.mark_email_read", "Mark email as read")
                        : com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.tooltip.mark_email_unread", "Mark email as unread")));
                markBtn.setOnAction(e -> {
                    paService.markEmailReadUnread(email.id(), !email.isUnread());
                    refreshEmailData();
                });

                Button delBtn = new Button();
                delBtn.setGraphic(UiIcons.trash(11));
                delBtn.getStyleClass().addAll("settings-btn", "settings-remove-btn");
                delBtn.setStyle("-fx-padding: 4 7;");
                delBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.tooltip.move_email_to_trash", "Move email to Trash")));
                delBtn.setOnAction(e -> {
                    paService.deleteEmail(email.id());
                    refreshEmailData();
                });

                actions.getChildren().addAll(viewBtn, draftBtn, markBtn, delBtn);
            }

            row.getChildren().addAll(top, subjLbl, snipLbl, actions);
            emailListContainer.getChildren().add(row);
        }
    }

    // =========================================================================
    // 3. GOOGLE TASKS CARD
    // =========================================================================

    /**
     * Constructs the Google Tasks side card featuring a task-list selector combo box,
     * a quick-add task button, and a scrollable task item list.
     */
    private void buildTasksCard() {
        VBox content = new VBox(8);
        VBox.setVgrow(content, Priority.ALWAYS);

        HBox controls = new HBox(8);
        controls.setAlignment(Pos.CENTER_RIGHT);

        taskListComboBox.setPrefWidth(140);
        taskListComboBox.setCellFactory(lv -> new ListCell<>() {
            /**
             * Updates the dropdown cell text with the task list's title.
             *
             * @param item  the task group item for this row
             * @param empty {@code true} if the row has no associated item
             */
            @Override
            protected void updateItem(TaskGroupItem item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? "" : item.title());
            }
        });
        taskListComboBox.setButtonCell(new ListCell<>() {
            /**
             * Updates the combo box button text, falling back to {@code "My Tasks"} when empty.
             *
             * @param item  the currently selected task group
             * @param empty {@code true} if no selection is present
             */
            @Override
            protected void updateItem(TaskGroupItem item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? "My Tasks" : item.title());
            }
        });
        taskListComboBox.setOnAction(e -> {
            TaskGroupItem selected = taskListComboBox.getValue();
            if (selected != null) {
                selectedTaskListId = selected.id();
                refreshTasksData();
            }
        });

        taskListComboBox.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.tooltip.select_a_google_tasks_list", "Select a Google Tasks list")));

        Button addTaskBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.add", "➕ Add"));
        addTaskBtn.getStyleClass().add("action-button");
        addTaskBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.tooltip.add_a_new_task_to_the", "Add a new task to the selected list")));
        addTaskBtn.setOnAction(e -> showCreateTaskDialog());

        controls.getChildren().addAll(taskListComboBox, addTaskBtn);

        taskListContainer.setFillWidth(true);
        VBox.setVgrow(taskListContainer, Priority.ALWAYS);

        ScrollPane sp = new ScrollPane(taskListContainer);
        sp.setFitToWidth(true);
        sp.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
        sp.setPrefHeight(200);
        VBox.setVgrow(sp, Priority.ALWAYS);

        content.getChildren().add(sp);

        Node wrapped = wrapInDraggableCard("card-tasks", "Google Tasks", "✅", controls, content);
        cardNodes.put("card-tasks", wrapped);
    }

    /**
     * Renders {@link #tasksList} into {@link #taskListContainer} with completion checkboxes,
     * optional task notes, and edit/delete actions.
     */
    private void renderTasksList() {
        taskListContainer.getChildren().clear();

        if (tasksList.isEmpty()) {
            Label empty = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.no_active_tasks_in_this_list", "No active tasks in this list."));
            empty.setStyle("-fx-text-fill: -text-muted; -fx-padding: 15px;");
            taskListContainer.getChildren().add(empty);
            return;
        }

        for (TaskItem task : tasksList) {
            HBox row = new HBox(8);
            row.setAlignment(Pos.CENTER_LEFT);
            row.setStyle("-fx-background-color: rgba(255, 255, 255, 0.04); -fx-background-radius: 6px; -fx-padding: 8px;");

            CheckBox cb = new CheckBox();
            cb.setSelected(task.isCompleted());
            cb.setOnAction(e -> {
                boolean done = cb.isSelected();
                paService.toggleTaskComplete(task.taskListId(), task.id(), done);
                refreshTasksData();
            });

            VBox info = new VBox(2);
            HBox.setHgrow(info, Priority.ALWAYS);

            Label titleLbl = new Label(task.title());
            titleLbl.setStyle("-fx-font-size: 12px; -fx-text-fill: -text-color;" + (task.isCompleted() ? " -fx-strikethrough: true; -fx-opacity: 0.6;" : " -fx-font-weight: 600;"));

            info.getChildren().add(titleLbl);

            if (!task.notes().isBlank()) {
                Label noteLbl = new Label(task.notes());
                noteLbl.setStyle("-fx-font-size: 10px; -fx-text-fill: -text-muted;");
                info.getChildren().add(noteLbl);
            }

            Button editBtn = new Button();
            editBtn.setGraphic(UiIcons.edit(11, "-text-color"));
            editBtn.setStyle("-fx-padding: 4 7;");
            editBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.tooltip.edit_task", "Edit task")));
            editBtn.setOnAction(e -> showEditTaskDialog(task));

            Button delBtn = new Button();
            delBtn.setGraphic(UiIcons.trash(11));
            delBtn.getStyleClass().addAll("settings-btn", "settings-remove-btn");
            delBtn.setStyle("-fx-padding: 4 7;");
            delBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.tooltip.delete_task", "Delete task")));
            delBtn.setOnAction(e -> {
                paService.deleteTask(task.taskListId(), task.id());
                refreshTasksData();
            });

            row.getChildren().addAll(cb, info, editBtn, delBtn);
            taskListContainer.getChildren().add(row);
        }
    }

    // =========================================================================
    // 4. TRACKED BLOGS CARD
    // =========================================================================

    /**
     * Constructs the Tracked Blog Feeds side card with a manual scan trigger and scrollable article list.
     */
    private void buildBlogsCard() {
        VBox content = new VBox(8);
        VBox.setVgrow(content, Priority.ALWAYS);

        HBox controls = new HBox(8);
        controls.setAlignment(Pos.CENTER_RIGHT);

        Button scanBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.scan_blogs", "🔄 Scan Blogs"));
        scanBtn.getStyleClass().add("action-button");
        scanBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.tooltip.scan_tracked_rss_atom_tech_blogs", "Scan tracked RSS/Atom tech blogs for new articles")));
        scanBtn.setOnAction(e -> {
            paService.refreshBlogFeeds();
            refreshBlogData();
        });

        controls.getChildren().add(scanBtn);

        blogListContainer.setFillWidth(true);
        VBox.setVgrow(blogListContainer, Priority.ALWAYS);

        ScrollPane sp = new ScrollPane(blogListContainer);
        sp.setFitToWidth(true);
        sp.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
        sp.setPrefHeight(200);
        VBox.setVgrow(sp, Priority.ALWAYS);

        content.getChildren().add(sp);

        Node wrapped = wrapInDraggableCard("card-blogs", "Tracked Blog Feeds", "📰", controls, content);
        cardNodes.put("card-blogs", wrapped);
    }

    /**
     * Renders {@link #blogArticles} into {@link #blogListContainer}, showing source badges,
     * publication timestamps, article summaries, and browser links when available.
     */
    private void renderBlogArticles() {
        blogListContainer.getChildren().clear();

        if (blogArticles.isEmpty()) {
            Label empty = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.no_new_tracked_blog_articles", "No new tracked blog articles."));
            empty.setStyle("-fx-text-fill: -text-muted; -fx-padding: 15px;");
            blogListContainer.getChildren().add(empty);
            return;
        }

        for (BlogArticleItem art : blogArticles) {
            VBox row = new VBox(4);
            row.setStyle("-fx-background-color: rgba(255, 255, 255, 0.04); -fx-background-radius: 6px; -fx-padding: 8px; -fx-border-color: rgba(255, 255, 255, 0.06); -fx-border-width: 1px; -fx-border-radius: 6px;");

            HBox top = new HBox(6);
            top.setAlignment(Pos.CENTER_LEFT);

            Label srcBadge = new Label(art.blogSource());
            srcBadge.setStyle("-fx-background-color: #0284c7; -fx-text-fill: #ffffff; -fx-font-size: 9px; -fx-font-weight: bold; -fx-padding: 2px 5px; -fx-background-radius: 4px;");

            Region sp = new Region();
            HBox.setHgrow(sp, Priority.ALWAYS);

            Label dateLbl = new Label(art.dateTime() != null ? art.dateTime().format(DateTimeFormatter.ofPattern("MMM d, h:mm a")) : "Recent");
            dateLbl.setStyle("-fx-font-size: 10px; -fx-text-fill: -text-muted;");

            top.getChildren().addAll(srcBadge, sp, dateLbl);

            Label titleLbl = new Label(art.title());
            titleLbl.setStyle("-fx-font-weight: bold; -fx-font-size: 12px; -fx-text-fill: -title-color;");
            titleLbl.setWrapText(true);

            Label sumLbl = new Label(art.summary());
            sumLbl.setStyle("-fx-font-size: 11px; -fx-text-fill: -text-muted;");
            sumLbl.setWrapText(true);

            HBox act = new HBox();
            act.setAlignment(Pos.CENTER_RIGHT);
            if (!art.url().isBlank()) {
                Button openBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.read_article", "🌐 Read Article"));
                openBtn.setStyle("-fx-font-size: 10px;");
                openBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.tooltip.open_article_in_your_default_web", "Open article in your default web browser")));
                openBtn.setOnAction(e -> openUrlInBrowser(art.url()));
                act.getChildren().add(openBtn);
            }

            row.getChildren().addAll(top, titleLbl, sumLbl, act);
            blogListContainer.getChildren().add(row);
        }
    }

    // =========================================================================
    // 5. WEATHER FORECAST CARD
    // =========================================================================

    /**
     * Constructs the Weather Forecast side card with a manual refresh control and content container.
     */
    private void buildWeatherCard() {
        VBox content = new VBox(8);
        VBox.setVgrow(content, Priority.ALWAYS);

        HBox controls = new HBox(8);
        controls.setAlignment(Pos.CENTER_RIGHT);

        Button refreshWeatherBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.refresh", "🔄 Refresh"));
        refreshWeatherBtn.getStyleClass().add("action-button");
        refreshWeatherBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.tooltip.refresh_current_weather_and_hourly_forecast", "Refresh current weather and hourly forecast")));
        refreshWeatherBtn.setOnAction(e -> refreshWeatherData());

        controls.getChildren().add(refreshWeatherBtn);

        weatherCardContent.setFillWidth(true);
        content.getChildren().add(weatherCardContent);

        Node wrapped = wrapInDraggableCard("card-weather", "Weather Forecast (Today)", "🌦️", controls, content);
        cardNodes.put("card-weather", wrapped);
    }

    /**
     * Renders {@link #weatherData} inside {@link #weatherCardContent}, showing a loading placeholder
     * while null or a current-conditions hero banner plus horizontally scrollable hourly forecast pills.
     */
    private void renderWeatherCard() {
        weatherCardContent.getChildren().clear();

        if (weatherData == null) {
            Label loading = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.loading_weather_conditions", "Loading weather conditions..."));
            loading.setStyle("-fx-text-fill: -text-muted;");
            weatherCardContent.getChildren().add(loading);
            return;
        }

        // Hero Row
        HBox hero = new HBox(12);
        hero.setAlignment(Pos.CENTER_LEFT);
        hero.setStyle("-fx-background-color: rgba(99, 102, 241, 0.12); -fx-background-radius: 8px; -fx-padding: 12px;");

        Label bigEmoji = new Label(weatherData.conditionEmoji());
        bigEmoji.setStyle("-fx-font-size: 32px;");

        VBox tempBox = new VBox(2);
        Label tempLbl = new Label(weatherData.currentTemp());
        tempLbl.setStyle("-fx-font-size: 22px; -fx-font-weight: bold; -fx-text-fill: -title-color;");

        Label condLbl = new Label(weatherData.conditionText() + " • " + weatherData.location());
        condLbl.setStyle("-fx-font-size: 11px; -fx-text-fill: -text-color;");
        tempBox.getChildren().addAll(tempLbl, condLbl);

        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);

        VBox statsBox = new VBox(3);
        statsBox.setAlignment(Pos.CENTER_RIGHT);
        Label hiLo = new Label("🔺 " + weatherData.highTemp() + "  🔻 " + weatherData.lowTemp());
        hiLo.setStyle("-fx-font-size: 11px; -fx-font-weight: 600; -fx-text-fill: -text-color;");

        Label precipWind = new Label("💧 " + weatherData.precipitation() + "  💨 " + weatherData.windSpeed());
        precipWind.setStyle("-fx-font-size: 10px; -fx-text-fill: -text-muted;");
        statsBox.getChildren().addAll(hiLo, precipWind);

        hero.getChildren().addAll(bigEmoji, tempBox, sp, statsBox);
        weatherCardContent.getChildren().add(hero);

        // Hourly Rest of Day Forecast Pills
        Label hourlyHeader = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.hourly_forecast_for_rest_of_today", "Hourly Forecast for Rest of Today:"));
        hourlyHeader.setStyle("-fx-font-size: 11px; -fx-font-weight: bold; -fx-text-fill: -text-muted; -fx-padding: 4px 0 0 0;");
        weatherCardContent.getChildren().add(hourlyHeader);

        HBox hourlyRow = new HBox(8);
        hourlyRow.setAlignment(Pos.CENTER_LEFT);
        hourlyRow.setStyle("-fx-padding: 4px 0;");

        for (HourlyForecastItem h : weatherData.hourlyForecast()) {
            VBox pill = new VBox(3);
            pill.setAlignment(Pos.CENTER);
            pill.setStyle("-fx-background-color: rgba(255, 255, 255, 0.05); -fx-background-radius: 6px; -fx-padding: 6px 8px; -fx-min-width: 55px;");

            Label timeL = new Label(h.displayHour());
            timeL.setStyle("-fx-font-size: 9px; -fx-text-fill: -text-muted;");

            Label iconL = new Label(h.conditionEmoji());
            iconL.setStyle("-fx-font-size: 14px;");

            Label tempL = new Label(h.temperature());
            tempL.setStyle("-fx-font-size: 10px; -fx-font-weight: bold; -fx-text-fill: -text-color;");

            pill.getChildren().addAll(timeL, iconL, tempL);
            hourlyRow.getChildren().add(pill);
        }

        ScrollPane hourlyScroll = new ScrollPane(hourlyRow);
        hourlyScroll.setFitToHeight(true);
        hourlyScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        hourlyScroll.setStyle("-fx-background-color: transparent; -fx-background: transparent;");

        weatherCardContent.getChildren().add(hourlyScroll);
    }

    // =========================================================================
    // ASYNCHRONOUS DATA REFRESH LOOPS
    // =========================================================================

    /**
     * Triggers concurrent asynchronous refreshes across calendar, email, tasks, blogs, and weather feeds.
     */
    private void refreshAllData() {
        refreshBriefsData();
        refreshCalendarData();
        refreshEmailData();
        refreshTasksData();
        refreshBlogData();
        refreshWeatherData();
    }

    /**
     * Fetches the user's calendar list and events for {@link #currentMonth} (padded by 7 days on each
     * side to cover leading/trailing week spillover) on a virtual thread and updates the UI on the FX thread.
     */
    private void refreshCalendarData() {
        Thread.ofVirtual().name("pa-cal-sync").start(() -> {
            try {
                this.calendarList = paService.getCalendarList();
                // Pad by +/- 7 days so spillover weeks and day-boundary transitions stay populated
                LocalDate start = currentMonth.atDay(1).minusDays(7);
                LocalDate end = currentMonth.atEndOfMonth().plusDays(7);
                this.calendarEvents = paService.getEventsForRange(start, end);

                Platform.runLater(this::updateCalendarDisplay);
            } catch (Exception e) {
                logger.warn("[PersonalAssistantView] Calendar fetch error: {}", e.getMessage());
            }
        });
    }

    /**
     * Fetches either today's emails or important/draft emails depending on {@link #showAllEmails}
     * on a virtual thread and re-renders {@link #emailListContainer} on the FX thread.
     */
    private void refreshEmailData() {
        Thread.ofVirtual().name("pa-email-sync").start(() -> {
            try {
                this.emailsList = showAllEmails ? paService.getTodayEmails() : paService.getImportantAndDraftEmails();
                Platform.runLater(this::renderEmailList);
            } catch (Exception e) {
                logger.warn("[PersonalAssistantView] Email fetch error: {}", e.getMessage());
            }
        });
    }

    /**
     * Fetches available Google Task lists and tasks for {@link #selectedTaskListId} on a virtual
     * thread, then updates {@link #taskListComboBox} and {@link #taskListContainer} on the FX thread.
     */
    private void refreshTasksData() {
        Thread.ofVirtual().name("pa-tasks-sync").start(() -> {
            try {
                this.taskLists = paService.getTaskLists();
                this.tasksList = paService.getTasks(selectedTaskListId);

                Platform.runLater(() -> {
                    taskListComboBox.getItems().setAll(taskLists);
                    // Only initialize default selection when no list has been selected yet
                    if (!taskLists.isEmpty() && taskListComboBox.getValue() == null) {
                        taskListComboBox.setValue(taskLists.get(0));
                    }
                    renderTasksList();
                });
            } catch (Exception e) {
                logger.warn("[PersonalAssistantView] Tasks fetch error: {}", e.getMessage());
            }
        });
    }

    /**
     * Fetches tracked blog articles on a virtual thread and re-renders {@link #blogListContainer}
     * on the FX thread.
     */
    private void refreshBlogData() {
        Thread.ofVirtual().name("pa-blog-sync").start(() -> {
            try {
                this.blogArticles = paService.getTrackedBlogArticles();
                Platform.runLater(this::renderBlogArticles);
            } catch (Exception e) {
                logger.warn("[PersonalAssistantView] Blog fetch error: {}", e.getMessage());
            }
        });
    }

    /**
     * Fetches the current weather forecast on a virtual thread and re-renders
     * {@link #weatherCardContent} on the FX thread.
     */
    private void refreshWeatherData() {
        Thread.ofVirtual().name("pa-weather-sync").start(() -> {
            try {
                this.weatherData = paService.getWeatherForecast("Paris, KY");
                Platform.runLater(this::renderWeatherCard);
            } catch (Exception e) {
                logger.warn("[PersonalAssistantView] Weather fetch error: {}", e.getMessage());
            }
        });
    }

    // =========================================================================
    // DIALOGS & ACTION HANDLERS
    // =========================================================================

    /**
     * Displays a modal dialog to create a new Google Calendar event pre-seeded with
     * {@link #selectedDate}, then submits the event asynchronously on confirmation.
     */
    private void showCreateEventDialog() {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.create_google_calendar_event", "Create Google Calendar Event"));
        dialog.setHeaderText(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.add_a_new_event_to_your", "Add a new event to your Google Calendar"));
        initDialogOwner(dialog);

        ButtonType saveBtnType = new ButtonType("Create Event", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(saveBtnType, ButtonType.CANCEL);

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(15));

        TextField titleField = new TextField();
        titleField.setPromptText(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.event_title_e_g_marching_band", "Event Title (e.g. Marching Band Practice)"));

        ComboBox<CalendarInfo> calCombo = new ComboBox<>();
        calCombo.getItems().setAll(calendarList);
        if (!calendarList.isEmpty()) calCombo.setValue(calendarList.get(0));
        calCombo.setCellFactory(lv -> new ListCell<>() {
            /**
             * Renders each calendar option in the dropdown using its summary name.
             *
             * @param item  calendar metadata item
             * @param empty {@code true} if the cell is empty
             */
            @Override
            protected void updateItem(CalendarInfo item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? "" : item.summary());
            }
        });
        calCombo.setButtonCell(new ListCell<>() {
            /**
             * Renders the selected calendar name or a placeholder prompt on the combo button.
             *
             * @param item  selected calendar metadata item
             * @param empty {@code true} if nothing is selected
             */
            @Override
            protected void updateItem(CalendarInfo item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? "Select Calendar" : item.summary());
            }
        });

        DatePicker datePicker = new DatePicker(selectedDate);
        TextField startTimeField = new TextField("15:45");
        TextField endTimeField = new TextField("18:00");
        TextField locField = new TextField();
        locField.setPromptText(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.location_e_g_bourbon_county_high", "Location (e.g. Bourbon County High Turf)"));
        TextArea descArea = new TextArea();
        descArea.setPromptText(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.description_notes", "Description notes..."));
        descArea.setPrefRowCount(3);

        grid.add(new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.title", "Title:")), 0, 0);
        grid.add(titleField, 1, 0);
        grid.add(new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.calendar", "Calendar:")), 0, 1);
        grid.add(calCombo, 1, 1);
        grid.add(new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.date", "Date:")), 0, 2);
        grid.add(datePicker, 1, 2);
        grid.add(new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.start_time_hh_mm", "Start Time (HH:mm):")), 0, 3);
        grid.add(startTimeField, 1, 3);
        grid.add(new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.end_time_hh_mm", "End Time (HH:mm):")), 0, 4);
        grid.add(endTimeField, 1, 4);
        grid.add(new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.location", "Location:")), 0, 5);
        grid.add(locField, 1, 5);
        grid.add(new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.description", "Description:")), 0, 6);
        grid.add(descArea, 1, 6);

        dialog.getDialogPane().setContent(grid);

        Optional<ButtonType> res = dialog.showAndWait();
        if (res.isPresent() && res.get() == saveBtnType) {
            String title = titleField.getText();
            CalendarInfo cal = calCombo.getValue();
            LocalDate d = datePicker.getValue();
            try {
                // Parse HH:mm strings into LocalDateTime before dispatching async creation
                String[] sParts = startTimeField.getText().split(":");
                String[] eParts = endTimeField.getText().split(":");
                LocalDateTime start = d.atTime(Integer.parseInt(sParts[0].trim()), Integer.parseInt(sParts[1].trim()));
                LocalDateTime end = d.atTime(Integer.parseInt(eParts[0].trim()), Integer.parseInt(eParts[1].trim()));

                Thread.ofVirtual().start(() -> {
                    paService.createCalendarEvent(cal != null ? cal.id() : "primary", title, start, end, locField.getText(), descArea.getText());
                    refreshCalendarData();
                });
            } catch (Exception ex) {
                logger.warn("[PersonalAssistantView] Parse time error: {}", ex.getMessage());
            }
        }
    }

    /**
     * Displays a modal dialog to edit the title, location, and description of an existing calendar event.
     *
     * @param event the calendar event to modify
     */
    private void showEditEventDialog(CalendarEventItem event) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.edit_calendar_event", "Edit Calendar Event"));
        dialog.setHeaderText("Edit '" + event.summary() + "'");
        initDialogOwner(dialog);

        ButtonType saveBtnType = new ButtonType("Save Changes", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(saveBtnType, ButtonType.CANCEL);

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(15));

        TextField titleField = new TextField(event.summary());
        TextField locField = new TextField(event.location());
        TextArea descArea = new TextArea(event.description());
        descArea.setPrefRowCount(3);

        grid.add(new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.title", "Title:")), 0, 0);
        grid.add(titleField, 1, 0);
        grid.add(new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.location", "Location:")), 0, 1);
        grid.add(locField, 1, 1);
        grid.add(new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.description", "Description:")), 0, 2);
        grid.add(descArea, 1, 2);

        dialog.getDialogPane().setContent(grid);

        Optional<ButtonType> res = dialog.showAndWait();
        if (res.isPresent() && res.get() == saveBtnType) {
            Thread.ofVirtual().start(() -> {
                // Pass null start/end to preserve the event's existing time bounds
                paService.updateCalendarEvent(event.calendarId(), event.id(), titleField.getText(), null, null, locField.getText(), descArea.getText());
                refreshCalendarData();
            });
        }
    }

    /**
     * Prompts the user for confirmation before permanently deleting a calendar event.
     *
     * @param event the calendar event to delete
     */
    private void confirmDeleteEvent(CalendarEventItem event) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        alert.setTitle(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.delete_calendar_event", "Delete Calendar Event"));
        alert.setHeaderText("Delete '" + event.summary() + "'?");
        alert.setContentText(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.this_will_permanently_remove_this_event", "This will permanently remove this event from your Google Calendar."));
        initDialogOwner(alert);

        Optional<ButtonType> res = alert.showAndWait();
        if (res.isPresent() && res.get() == ButtonType.OK) {
            Thread.ofVirtual().start(() -> {
                paService.deleteCalendarEvent(event.calendarId(), event.id());
                refreshCalendarData();
            });
        }
    }

    /**
     * Opens the email composition dialog for a new message or draft (without an existing draft ID).
     *
     * @param to      initial recipient address, or {@code null}
     * @param subject initial subject line, or {@code null}
     * @param body    initial message body, or {@code null}
     */
    private void showComposeEmailDialog(String to, String subject, String body) {
        showComposeEmailDialog(null, to, subject, body);
    }

    /**
     * Opens a modal email composer supporting both new messages and updates to an existing Gmail draft.
     * Users can either save/update the draft or send the message immediately on a virtual thread.
     *
     * @param draftId existing Gmail draft ID when editing a draft, or {@code null} for a new composition
     * @param to      initial recipient address, or {@code null}
     * @param subject initial subject line, or {@code null}
     * @param body    initial message body, or {@code null}
     */
    private void showComposeEmailDialog(String draftId, String to, String subject, String body) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(draftId != null ? "Edit Draft Email" : "Compose Email / Draft");
        dialog.setHeaderText(draftId != null ? "Modify draft and store in Gmail with 'Draft' label" : "Compose a new message or draft in Gmail");
        initDialogOwner(dialog);

        ButtonType saveDraftBtn = new ButtonType(draftId != null ? "💾 Update Draft" : "💾 Save to Drafts", ButtonBar.ButtonData.OK_DONE);
        ButtonType sendBtn = new ButtonType(draftId != null ? "📤 Send Draft" : "🚀 Send Now", ButtonBar.ButtonData.OTHER);
        dialog.getDialogPane().getButtonTypes().addAll(saveDraftBtn, sendBtn, ButtonType.CANCEL);

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(15));

        TextField toField = new TextField(to != null ? to : "");
        toField.setPromptText(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.recipient_email_e_g_director_bourbonband", "Recipient email (e.g. director@bourbonband.org)"));
        TextField subjField = new TextField(subject != null ? subject : "");
        subjField.setPromptText(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.subject_line", "Subject line"));
        TextArea bodyArea = new TextArea(body != null ? body : "");
        bodyArea.setPromptText(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.message_body", "Message body..."));
        bodyArea.setPrefRowCount(8);

        grid.add(new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.to", "To:")), 0, 0);
        grid.add(toField, 1, 0);
        grid.add(new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.subject", "Subject:")), 0, 1);
        grid.add(subjField, 1, 1);
        grid.add(new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.body", "Body:")), 0, 2);
        grid.add(bodyArea, 1, 2);

        dialog.getDialogPane().setContent(grid);

        Optional<ButtonType> res = dialog.showAndWait();
        if (res.isPresent()) {
            // Route to update/send draft when draftId is present, otherwise create/send fresh message
            if (res.get() == saveDraftBtn) {
                Thread.ofVirtual().start(() -> {
                    if (draftId != null) {
                        paService.updateDraft(draftId, toField.getText(), subjField.getText(), bodyArea.getText());
                    } else {
                        paService.createDraft(toField.getText(), subjField.getText(), bodyArea.getText());
                    }
                    refreshEmailData();
                });
            } else if (res.get() == sendBtn) {
                Thread.ofVirtual().start(() -> {
                    if (draftId != null) {
                        paService.sendDraft(draftId);
                    } else {
                        paService.sendEmail(toField.getText(), subjField.getText(), bodyArea.getText());
                    }
                    refreshEmailData();
                });
            }
        }
    }

    /**
     * Displays a read-only viewer dialog for an email or draft, offering an AI reply trigger
     * for non-draft messages.
     *
     * @param email the email or draft item to inspect
     */
    private void showViewEmailDialog(EmailItem email) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(email.isDraft() ? "View Draft Email" : "View Email");
        dialog.setHeaderText(email.subject());
        initDialogOwner(dialog);

        ButtonType draftBtnType = new ButtonType("✨ Draft Reply (@Personal Assistant)", ButtonBar.ButtonData.OTHER);
        // Only incoming/non-draft messages support generating an AI reply draft
        if (!email.isDraft()) {
            dialog.getDialogPane().getButtonTypes().addAll(draftBtnType, ButtonType.CLOSE);
        } else {
            dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        }

        VBox box = new VBox(8);
        box.setPadding(new Insets(15));

        Label fromLbl = new Label("From: " + email.from());
        fromLbl.setStyle("-fx-font-weight: bold;");
        Label toLbl = new Label("To: " + (email.to() != null && !email.to().isBlank() ? email.to() : "(None)"));
        toLbl.setStyle("-fx-font-weight: bold;");
        Label dateLbl = new Label("Date: " + email.dateStr());
        dateLbl.setStyle("-fx-text-fill: -text-muted;");
        Label labelLbl = new Label("Label: " + (email.label() != null ? email.label() : (email.isDraft() ? "Draft" : "Inbox")));
        labelLbl.setStyle("-fx-text-fill: -text-accent; -fx-font-weight: bold;");

        TextArea content = new TextArea(email.snippet());
        content.setEditable(false);
        content.setWrapText(true);
        content.setPrefRowCount(8);

        box.getChildren().addAll(fromLbl, toLbl, dateLbl, labelLbl, new Separator(), content);
        dialog.getDialogPane().setContent(box);

        Optional<ButtonType> res = dialog.showAndWait();
        if (res.isPresent() && res.get() == draftBtnType) {
            handleAiDraftResponse(email);
        }
    }

    /**
     * Invokes the Personal Assistant AI service on a virtual thread to generate a reply draft
     * while showing a non-blocking progress alert, then opens the compose dialog with the result.
     *
     * @param email the source email to reply to
     */
    private void handleAiDraftResponse(EmailItem email) {
        Alert progress = new Alert(Alert.AlertType.INFORMATION);
        progress.setTitle(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.ai_assistant_drafting_reply", "AI Assistant Drafting Reply"));
        progress.setHeaderText(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.personal_assistant_is_drafting_a_response", "Personal Assistant is drafting a response..."));
        progress.setContentText(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.analyzing_email_content_generating_response_and", "Analyzing email content, generating response, and storing in Gmail with 'Draft' label..."));
        initDialogOwner(progress);
        progress.show();

        Thread.ofVirtual().start(() -> {
            String draftText = paService.draftAiResponse(email.id(), email.from(), email.subject(), email.snippet());
            Platform.runLater(() -> {
                progress.close();
                showComposeEmailDialog(email.from(), "Re: " + email.subject(), draftText);
                refreshEmailData();
            });
        });
    }

    /**
     * Prompts for confirmation and asynchronously dispatches an existing Gmail draft.
     *
     * @param email the draft email item to send
     */
    private void handleSendDraft(EmailItem email) {
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.send_draft_email", "Send Draft Email"));
        confirm.setHeaderText("Send Draft to " + (email.to().isBlank() ? "recipient" : email.to()) + "?");
        confirm.setContentText(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.this_will_immediately_send_the_draft", "This will immediately send the draft message from your Gmail account."));
        initDialogOwner(confirm);

        Optional<ButtonType> res = confirm.showAndWait();
        if (res.isPresent() && res.get() == ButtonType.OK) {
            Thread.ofVirtual().start(() -> {
                // Fall back to message id when a separate draftId is not populated
                String targetDraftId = email.draftId() != null ? email.draftId() : email.id();
                paService.sendDraft(targetDraftId);
                refreshEmailData();
            });
        }
    }

    /**
     * Prompts for confirmation and permanently deletes an existing Gmail draft asynchronously.
     *
     * @param email the draft email item to discard
     */
    private void handleDeleteDraft(EmailItem email) {
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.discard_draft", "Discard Draft"));
        confirm.setHeaderText(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.discard_draft_email", "Discard Draft Email?"));
        confirm.setContentText(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.are_you_sure_you_want_to", "Are you sure you want to permanently delete this draft from Gmail?"));
        initDialogOwner(confirm);

        Optional<ButtonType> res = confirm.showAndWait();
        if (res.isPresent() && res.get() == ButtonType.OK) {
            Thread.ofVirtual().start(() -> {
                String targetDraftId = email.draftId() != null ? email.draftId() : email.id();
                paService.deleteDraft(targetDraftId);
                refreshEmailData();
            });
        }
    }

    /**
     * Displays a modal dialog to create a new Google Task in {@link #selectedTaskListId}
     * and submits it asynchronously on confirmation.
     */
    private void showCreateTaskDialog() {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.create_google_task", "Create Google Task"));
        dialog.setHeaderText("Add a new task to " + (taskListComboBox.getValue() != null ? taskListComboBox.getValue().title() : "My Tasks"));
        initDialogOwner(dialog);

        ButtonType saveBtn = new ButtonType("Add Task", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(saveBtn, ButtonType.CANCEL);

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(15));

        TextField titleField = new TextField();
        titleField.setPromptText(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.task_title", "Task Title"));
        TextArea notesArea = new TextArea();
        notesArea.setPromptText(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.notes_details", "Notes / details..."));
        notesArea.setPrefRowCount(3);

        grid.add(new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.title", "Title:")), 0, 0);
        grid.add(titleField, 1, 0);
        grid.add(new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.notes", "Notes:")), 0, 1);
        grid.add(notesArea, 1, 1);

        dialog.getDialogPane().setContent(grid);

        Optional<ButtonType> res = dialog.showAndWait();
        if (res.isPresent() && res.get() == saveBtn) {
            Thread.ofVirtual().start(() -> {
                paService.createTask(selectedTaskListId, titleField.getText(), notesArea.getText(), null);
                refreshTasksData();
            });
        }
    }

    /**
     * Displays a modal dialog to edit the title and notes of an existing Google Task,
     * preserving its completion status.
     *
     * @param task the task item to edit
     */
    private void showEditTaskDialog(TaskItem task) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.edit_task", "Edit Task"));
        dialog.setHeaderText(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.edit_task", "Edit Task"));
        initDialogOwner(dialog);

        ButtonType saveBtn = new ButtonType("Save Changes", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(saveBtn, ButtonType.CANCEL);

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(15));

        TextField titleField = new TextField(task.title());
        TextArea notesArea = new TextArea(task.notes());
        notesArea.setPrefRowCount(3);

        grid.add(new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.title", "Title:")), 0, 0);
        grid.add(titleField, 1, 0);
        grid.add(new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.notes", "Notes:")), 0, 1);
        grid.add(notesArea, 1, 1);

        dialog.getDialogPane().setContent(grid);

        Optional<ButtonType> res = dialog.showAndWait();
        if (res.isPresent() && res.get() == saveBtn) {
            Thread.ofVirtual().start(() -> {
                paService.updateTask(task.taskListId(), task.id(), titleField.getText(), notesArea.getText(), task.status());
                refreshTasksData();
            });
        }
    }

    /**
     * Opens the supplied URL in the user's default web browser, falling back to a Windows
     * {@code cmd /c start} invocation if AWT {@link Desktop} browsing is unsupported.
     *
     * @param url the target web URL; ignored when {@code null} or blank
     */
    private void openUrlInBrowser(String url) {
        if (url == null || url.isBlank()) return;
        String trimmed = url.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.startsWith("javascript:") || lower.startsWith("vbscript:") || lower.startsWith("data:")) {
            return;
        }
        if (lower.startsWith("www.")) {
            trimmed = "https://" + trimmed;
        }
        try {
            URI uri = new URI(trimmed);
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(uri);
            } else {
                // Cross-platform fallback when AWT Desktop browsing is unavailable
                String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
                if (os.contains("win")) {
                    new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", uri.toASCIIString()).start();
                } else if (os.contains("mac")) {
                    new ProcessBuilder("open", uri.toASCIIString()).start();
                } else {
                    new ProcessBuilder("xdg-open", uri.toASCIIString()).start();
                }
            }
        } catch (Exception e) {
            logger.warn("[PersonalAssistantView] Error opening browser URL '{}': {}", url, e.getMessage());
        }
    }

    /**
     * Sets the owner window of {@code dialog} to this view's host window if currently attached to a scene.
     *
     * @param dialog the JavaFX dialog or alert to anchor
     */
    private void initDialogOwner(Dialog<?> dialog) {
        if (getScene() != null && getScene().getWindow() != null) {
            dialog.initOwner(getScene().getWindow());
        }
    }
}
