package com.nadia.plugin.ical.ui;

import com.nadia.plugin.ical.model.IcsCalendar;
import com.nadia.plugin.ical.model.IcsEvent;
import com.nadia.plugin.ical.service.IcsFileService;
import javafx.application.Platform;
import javafx.geometry.HPos;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.Month;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Interactive JavaFX iCalendar ({@code .ics}) viewer and editor supporting
 * <b>Day</b>, <b>Week</b>, <b>Month</b>, and <b>Year</b> views with full event CRUD
 * and automatic live reload when AI tools modify the backing {@code .ics} file.
 */
public final class IcsCalendarWindowView extends BorderPane {

    private static final Logger logger = LoggerFactory.getLogger(IcsCalendarWindowView.class);

    public enum ViewMode { DAY, WEEK, MONTH, YEAR }

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter TIME_12_FMT = DateTimeFormatter.ofPattern("h:mm a");
    private static final DateTimeFormatter DAY_TITLE_FMT = DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy");
    private static final DateTimeFormatter SHORT_DATE_FMT = DateTimeFormatter.ofPattern("MMM d");
    private static final DateTimeFormatter MONTH_YEAR_FMT = DateTimeFormatter.ofPattern("MMMM yyyy");

    private final IcsFileService fileService;
    private File currentFile;
    private IcsCalendar calendar = new IcsCalendar();
    private ViewMode viewMode = ViewMode.MONTH;
    private LocalDate anchorDate = LocalDate.now();
    private AutoCloseable changeListenerHandle;

    private final Label fileTitleLabel = new Label("📅 Calendar");
    private final Label eventCountBadge = new Label("0 events");
    private final Label periodLabel = new Label();
    private final Label statusLabel = new Label();

    private final ToggleButton dayBtn = new ToggleButton("Day");
    private final ToggleButton weekBtn = new ToggleButton("Week");
    private final ToggleButton monthBtn = new ToggleButton("Month");
    private final ToggleButton yearBtn = new ToggleButton("Year");

    private final VBox bodyContainer = new VBox(8);
    private final ScrollPane bodyScrollPane = new ScrollPane();

    public IcsCalendarWindowView(IcsFileService fileService, File initialFile) {
        this.fileService = fileService;
        this.currentFile = initialFile;

        getStyleClass().addAll("ical-calendar-window-view", "settings-tab-content");
        setStyle("-fx-background-color: -window-bg;");
        setPadding(new Insets(12));

        setTop(buildToolbar());

        bodyContainer.setFillWidth(true);
        bodyContainer.setPadding(new Insets(6));
        bodyScrollPane.setContent(bodyContainer);
        bodyScrollPane.setFitToWidth(true);
        bodyScrollPane.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
        setCenter(bodyScrollPane);

        statusLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: -text-muted; -fx-padding: 4px 2px 0 2px;");
        setBottom(statusLabel);

        if (fileService != null) {
            this.changeListenerHandle = fileService.addFileChangeListener(changedFile -> {
                if (currentFile != null && isSameFile(currentFile, changedFile)) {
                    Platform.runLater(this::reloadFromDisk);
                }
            });
        }

        if (currentFile != null && currentFile.exists()) {
            reloadFromDisk();
        } else {
            renderActiveView();
        }
    }

    private VBox buildToolbar() {
        VBox topBox = new VBox(8);
        topBox.setPadding(new Insets(10, 14, 10, 14));
        topBox.setStyle("-fx-background-color: -header-bg; -fx-border-color: -window-border; "
                + "-fx-border-width: 1px; -fx-border-radius: 10px; -fx-background-radius: 10px;");
        BorderPane.setMargin(topBox, new Insets(0, 0, 10, 0));

        // Row 1: Title, event count, open/add/reload actions
        HBox headerRow = new HBox(10);
        headerRow.setAlignment(Pos.CENTER_LEFT);

        fileTitleLabel.setStyle("-fx-font-size: 15.5px; -fx-font-weight: bold; -fx-text-fill: -title-color;");
        eventCountBadge.setStyle("-fx-background-color: rgba(99, 102, 241, 0.22); -fx-text-fill: #c7d2fe; "
                + "-fx-border-color: rgba(99, 102, 241, 0.50); -fx-border-radius: 10px; "
                + "-fx-font-size: 11px; -fx-font-weight: bold; -fx-padding: 2px 9px; -fx-background-radius: 10px;");

        Region spacer1 = new Region();
        HBox.setHgrow(spacer1, Priority.ALWAYS);

        Button addEventBtn = new Button("➕ Add Event");
        addEventBtn.setStyle(primaryBtnStyle());
        addEventBtn.setTooltip(new Tooltip("Add a new event to this iCalendar (.ics) file"));
        addEventBtn.setOnAction(e -> showEventEditorDialog(null, anchorDate));

        Button openBtn = new Button("📂 Open .ics");
        openBtn.setStyle(secondaryBtnStyle());
        openBtn.setTooltip(new Tooltip("Open another .ics / .ical calendar file"));
        openBtn.setOnAction(e -> chooseAndOpenFile());

        Button reloadBtn = new Button("🔄");
        reloadBtn.setStyle(secondaryBtnStyle());
        reloadBtn.setTooltip(new Tooltip("Reload calendar events from disk"));
        reloadBtn.setOnAction(e -> reloadFromDisk());

        headerRow.getChildren().addAll(fileTitleLabel, eventCountBadge, spacer1, addEventBtn, openBtn, reloadBtn);

        // Row 2: Period navigation + Day/Week/Month/Year switcher
        HBox navRow = new HBox(8);
        navRow.setAlignment(Pos.CENTER_LEFT);

        Button prevBtn = new Button("◀");
        prevBtn.setStyle(secondaryBtnStyle());
        prevBtn.setTooltip(new Tooltip("Previous period"));
        prevBtn.setOnAction(e -> navigate(-1));

        Button todayBtn = new Button("Today");
        todayBtn.setStyle(secondaryBtnStyle());
        todayBtn.setTooltip(new Tooltip("Jump to today"));
        todayBtn.setOnAction(e -> {
            anchorDate = LocalDate.now();
            renderActiveView();
        });

        Button nextBtn = new Button("▶");
        nextBtn.setStyle(secondaryBtnStyle());
        nextBtn.setTooltip(new Tooltip("Next period"));
        nextBtn.setOnAction(e -> navigate(1));

        periodLabel.setStyle("-fx-font-size: 14px; -fx-font-weight: bold; -fx-text-fill: -title-color; -fx-padding: 0 0 0 6px;");

        Region spacer2 = new Region();
        HBox.setHgrow(spacer2, Priority.ALWAYS);

        ToggleGroup modeGroup = new ToggleGroup();
        dayBtn.setToggleGroup(modeGroup);
        weekBtn.setToggleGroup(modeGroup);
        monthBtn.setToggleGroup(modeGroup);
        yearBtn.setToggleGroup(modeGroup);
        monthBtn.setSelected(true);
        styleViewModeButtons();

        dayBtn.setTooltip(new Tooltip("Show Day view"));
        weekBtn.setTooltip(new Tooltip("Show Week view"));
        monthBtn.setTooltip(new Tooltip("Show Month view"));
        yearBtn.setTooltip(new Tooltip("Show Year overview"));

        dayBtn.setOnAction(e -> switchViewMode(ViewMode.DAY));
        weekBtn.setOnAction(e -> switchViewMode(ViewMode.WEEK));
        monthBtn.setOnAction(e -> switchViewMode(ViewMode.MONTH));
        yearBtn.setOnAction(e -> switchViewMode(ViewMode.YEAR));

        HBox modeBar = new HBox(4, dayBtn, weekBtn, monthBtn, yearBtn);
        modeBar.setAlignment(Pos.CENTER_RIGHT);

        navRow.getChildren().addAll(prevBtn, todayBtn, nextBtn, periodLabel, spacer2, modeBar);
        topBox.getChildren().addAll(headerRow, navRow);
        return topBox;
    }

    public void switchViewMode(ViewMode mode) {
        if (mode == null) return;
        this.viewMode = mode;
        dayBtn.setSelected(mode == ViewMode.DAY);
        weekBtn.setSelected(mode == ViewMode.WEEK);
        monthBtn.setSelected(mode == ViewMode.MONTH);
        yearBtn.setSelected(mode == ViewMode.YEAR);
        styleViewModeButtons();
        renderActiveView();
    }

    private void styleViewModeButtons() {
        for (ToggleButton btn : new ToggleButton[]{dayBtn, weekBtn, monthBtn, yearBtn}) {
            if (btn.isSelected()) {
                btn.setStyle("-fx-background-color: -accent-color; -fx-text-fill: #ffffff; "
                        + "-fx-border-color: -accent-color; -fx-border-radius: 6; -fx-background-radius: 6; "
                        + "-fx-font-size: 11.5px; -fx-font-weight: bold; -fx-padding: 4 11; -fx-cursor: hand;");
            } else {
                btn.setStyle("-fx-background-color: -input-bg; -fx-text-fill: -text-muted; "
                        + "-fx-border-color: -input-border; -fx-border-radius: 6; -fx-background-radius: 6; "
                        + "-fx-font-size: 11.5px; -fx-font-weight: bold; -fx-padding: 4 11; -fx-cursor: hand;");
            }
        }
    }

    private static String primaryBtnStyle() {
        return "-fx-background-color: -accent-color; -fx-text-fill: #ffffff; -fx-font-weight: bold; "
                + "-fx-background-radius: 6; -fx-font-size: 11.5px; -fx-padding: 5 12; -fx-cursor: hand;";
    }

    private static String secondaryBtnStyle() {
        return "-fx-background-color: -input-bg; -fx-text-fill: -text-color; "
                + "-fx-border-color: -input-border; -fx-border-radius: 6; -fx-background-radius: 6; "
                + "-fx-font-size: 11.5px; -fx-font-weight: bold; -fx-padding: 5 10; -fx-cursor: hand;";
    }

    private void navigate(int delta) {
        anchorDate = switch (viewMode) {
            case DAY -> anchorDate.plusDays(delta);
            case WEEK -> anchorDate.plusWeeks(delta);
            case MONTH -> anchorDate.plusMonths(delta);
            case YEAR -> anchorDate.plusYears(delta);
        };
        renderActiveView();
    }

    public void loadFile(File file) {
        this.currentFile = file;
        reloadFromDisk();
    }

    public void reloadFromDisk() {
        if (currentFile == null || !currentFile.exists()) {
            calendar = new IcsCalendar();
            fileTitleLabel.setText("📅 Calendar (No file loaded)");
            eventCountBadge.setText("0 events");
            statusLabel.setText("Open an .ics file or create one from Project Files.");
            renderActiveView();
            return;
        }
        try {
            calendar = fileService.loadCalendar(currentFile);
            fileTitleLabel.setText("📅 " + calendar.getName() + " (" + currentFile.getName() + ")");
            int count = calendar.getEvents().size();
            eventCountBadge.setText(count + (count == 1 ? " event" : " events"));
            statusLabel.setText("File: " + currentFile.getAbsolutePath());
        } catch (IOException ex) {
            logger.warn("[IcsCalendarWindowView] Failed to load {}: {}", currentFile.getAbsolutePath(), ex.getMessage());
            statusLabel.setText("Failed to load " + currentFile.getName() + ": " + ex.getMessage());
        }
        renderActiveView();
    }

    private void renderActiveView() {
        bodyContainer.getChildren().clear();
        switch (viewMode) {
            case DAY -> renderDayView();
            case WEEK -> renderWeekView();
            case MONTH -> renderMonthView();
            case YEAR -> renderYearView();
        }
    }

    // =========================================================================
    // DAY VIEW
    // =========================================================================

    private void renderDayView() {
        periodLabel.setText(DAY_TITLE_FMT.format(anchorDate));
        List<IcsEvent> events = fileService.getOccurrencesInRange(calendar, anchorDate, anchorDate);

        List<IcsEvent> allDayEvents = new ArrayList<>();
        Map<Integer, List<IcsEvent>> timedByHour = new HashMap<>();
        for (IcsEvent ev : events) {
            if (ev.isAllDay() || !ev.getStartDate().equals(ev.getInclusiveEndDate())) {
                allDayEvents.add(ev);
            } else {
                int hour = ev.getStart().getHour();
                timedByHour.computeIfAbsent(hour, k -> new ArrayList<>()).add(ev);
            }
        }

        // All-day strip
        VBox allDayBox = new VBox(4);
        allDayBox.setStyle("-fx-background-color: rgba(99, 102, 241, 0.08); -fx-border-color: -window-border; -fx-border-radius: 6px; -fx-background-radius: 6px; -fx-padding: 8px;");
        Label allDayTitle = new Label("All-Day / Multi-Day");
        allDayTitle.setStyle("-fx-font-size: 11px; -fx-font-weight: bold; -fx-text-fill: -text-muted;");
        allDayBox.getChildren().add(allDayTitle);
        if (allDayEvents.isEmpty()) {
            Label none = new Label("No all-day events");
            none.setStyle("-fx-font-size: 11px; -fx-text-fill: -text-muted;");
            allDayBox.getChildren().add(none);
        } else {
            for (IcsEvent ev : allDayEvents) {
                allDayBox.getChildren().add(createEventCard(ev, true));
            }
        }
        bodyContainer.getChildren().add(allDayBox);

        // Hourly timeline grid (00:00 .. 23:00)
        GridPane hourGrid = new GridPane();
        hourGrid.setStyle("-fx-background-color: -input-bg; -fx-border-color: -window-border; "
                + "-fx-border-width: 1px; -fx-border-radius: 8px; -fx-background-radius: 8px;");
        ColumnConstraints timeCol = new ColumnConstraints(72);
        ColumnConstraints slotCol = new ColumnConstraints();
        slotCol.setHgrow(Priority.ALWAYS);
        slotCol.setFillWidth(true);
        hourGrid.getColumnConstraints().addAll(timeCol, slotCol);

        for (int hour = 0; hour < 24; hour++) {
            LocalTime t = LocalTime.of(hour, 0);
            Label hourLbl = new Label(TIME_12_FMT.format(t));
            hourLbl.setStyle("-fx-font-size: 11px; -fx-text-fill: -text-muted; -fx-padding: 6px 8px;");
            hourLbl.setAlignment(Pos.TOP_RIGHT);
            hourLbl.setMaxWidth(Double.MAX_VALUE);

            VBox slotBox = new VBox(4);
            slotBox.setMinHeight(42);
            slotBox.setPadding(new Insets(4, 8, 4, 8));
            slotBox.setStyle("-fx-border-color: -window-border; -fx-border-width: 0 0 1px 1px;");
            final int clickedHour = hour;
            slotBox.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2) {
                    showEventEditorDialog(null, anchorDate, LocalTime.of(clickedHour, 0));
                }
            });

            List<IcsEvent> hourEvents = timedByHour.getOrDefault(hour, List.of());
            for (IcsEvent ev : hourEvents) {
                slotBox.getChildren().add(createEventCard(ev, true));
            }

            hourGrid.add(hourLbl, 0, hour);
            hourGrid.add(slotBox, 1, hour);
        }
        bodyContainer.getChildren().add(hourGrid);
    }

    // =========================================================================
    // WEEK VIEW
    // =========================================================================

    private void renderWeekView() {
        LocalDate weekStart = anchorDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY));
        LocalDate weekEnd = weekStart.plusDays(6);
        periodLabel.setText(SHORT_DATE_FMT.format(weekStart) + " – " + SHORT_DATE_FMT.format(weekEnd) + ", " + weekEnd.getYear());

        List<IcsEvent> weekEvents = fileService.getOccurrencesInRange(calendar, weekStart, weekEnd);

        GridPane grid = new GridPane();
        grid.setMaxWidth(Double.MAX_VALUE);
        grid.setStyle("-fx-background-color: -input-bg; -fx-border-color: -window-border; "
                + "-fx-border-width: 1px; -fx-border-radius: 8px; -fx-background-radius: 8px;");

        for (int c = 0; c < 7; c++) {
            ColumnConstraints cc = new ColumnConstraints();
            cc.setPercentWidth(100.0 / 7.0);
            cc.setHgrow(Priority.ALWAYS);
            cc.setFillWidth(true);
            grid.getColumnConstraints().add(cc);
        }

        LocalDate today = LocalDate.now();
        for (int d = 0; d < 7; d++) {
            LocalDate day = weekStart.plusDays(d);
            boolean isToday = day.equals(today);

            // Day header
            VBox header = new VBox(2);
            header.setAlignment(Pos.CENTER);
            header.setPadding(new Insets(8, 4, 8, 4));
            header.setCursor(Cursor.HAND);
            header.setStyle((isToday ? "-fx-background-color: rgba(79, 70, 229, 0.25);" : "-fx-background-color: rgba(255, 255, 255, 0.04);")
                    + " -fx-border-color: -window-border; -fx-border-width: 0 1px 1px 0;");
            Label dowLbl = new Label(day.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.getDefault()).toUpperCase(Locale.ROOT));
            dowLbl.setStyle("-fx-font-size: 10px; -fx-font-weight: bold; -fx-text-fill: -text-muted;");
            Label numLbl = new Label(String.valueOf(day.getDayOfMonth()));
            numLbl.setStyle("-fx-font-size: 15px; -fx-font-weight: bold; -fx-text-fill: " + (isToday ? "#818cf8;" : "-title-color;"));
            header.getChildren().addAll(dowLbl, numLbl);
            header.setOnMouseClicked(e -> {
                anchorDate = day;
                switchViewMode(ViewMode.DAY);
            });
            grid.add(header, d, 0);

            // Day column events
            VBox dayCol = new VBox(6);
            dayCol.setMinHeight(380);
            dayCol.setPadding(new Insets(6));
            dayCol.setStyle("-fx-border-color: -window-border; -fx-border-width: 0 1px 0 0;"
                    + (isToday ? " -fx-background-color: rgba(79, 70, 229, 0.05);" : ""));
            dayCol.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2) {
                    showEventEditorDialog(null, day);
                }
            });

            List<IcsEvent> dayEvents = weekEvents.stream()
                    .filter(ev -> ev.occursOn(day))
                    .sorted(Comparator.comparing(IcsEvent::isAllDay).reversed().thenComparing(IcsEvent::getStart))
                    .toList();

            if (dayEvents.isEmpty()) {
                Label empty = new Label("—");
                empty.setStyle("-fx-font-size: 11px; -fx-text-fill: -text-muted;");
                dayCol.getChildren().add(empty);
            } else {
                for (IcsEvent ev : dayEvents) {
                    dayCol.getChildren().add(createEventCard(ev, false));
                }
            }
            grid.add(dayCol, d, 1);
        }
        bodyContainer.getChildren().add(grid);
    }

    // =========================================================================
    // MONTH VIEW
    // =========================================================================

    private void renderMonthView() {
        YearMonth ym = YearMonth.from(anchorDate);
        periodLabel.setText(MONTH_YEAR_FMT.format(ym));

        LocalDate firstOfMonth = ym.atDay(1);
        LocalDate gridStart = firstOfMonth.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY));
        LocalDate gridEnd = gridStart.plusDays(41);

        List<IcsEvent> monthEvents = fileService.getOccurrencesInRange(calendar, gridStart, gridEnd);

        GridPane grid = new GridPane();
        grid.setMaxWidth(Double.MAX_VALUE);
        grid.setStyle("-fx-background-color: -input-bg; -fx-border-color: -window-border; "
                + "-fx-border-width: 1px; -fx-border-radius: 8px; -fx-background-radius: 8px;");

        for (int c = 0; c < 7; c++) {
            ColumnConstraints cc = new ColumnConstraints();
            cc.setPercentWidth(100.0 / 7.0);
            cc.setHgrow(Priority.ALWAYS);
            cc.setFillWidth(true);
            grid.getColumnConstraints().add(cc);
        }

        DayOfWeek[] headers = {
                DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.TUESDAY,
                DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY
        };
        for (int c = 0; c < 7; c++) {
            Label hdr = new Label(headers[c].getDisplayName(TextStyle.SHORT, Locale.getDefault()));
            hdr.setStyle("-fx-font-size: 11px; -fx-font-weight: bold; -fx-text-fill: -text-muted; -fx-padding: 6px;");
            hdr.setMaxWidth(Double.MAX_VALUE);
            hdr.setAlignment(Pos.CENTER);
            GridPane.setHalignment(hdr, HPos.CENTER);
            grid.add(hdr, c, 0);
        }

        LocalDate today = LocalDate.now();
        for (int idx = 0; idx < 42; idx++) {
            LocalDate day = gridStart.plusDays(idx);
            int row = (idx / 7) + 1;
            int col = idx % 7;
            boolean inMonth = YearMonth.from(day).equals(ym);
            boolean isToday = day.equals(today);

            VBox cell = new VBox(3);
            cell.setMinHeight(92);
            cell.setPadding(new Insets(4, 5, 4, 5));
            String bg = isToday
                    ? "rgba(79, 70, 229, 0.14)"
                    : (inMonth ? "transparent" : "rgba(148, 163, 184, 0.05)");
            cell.setStyle("-fx-background-color: " + bg + "; -fx-border-color: -window-border; -fx-border-width: 1px 1px 0 0;");

            Label dayNum = new Label(String.valueOf(day.getDayOfMonth()));
            dayNum.setStyle("-fx-font-size: 12px; -fx-font-weight: " + (isToday ? "bold" : "normal")
                    + "; -fx-text-fill: " + (isToday ? "#818cf8" : (inMonth ? "-title-color" : "-text-muted")) + ";");
            dayNum.setCursor(Cursor.HAND);
            dayNum.setOnMouseClicked(e -> {
                anchorDate = day;
                switchViewMode(ViewMode.DAY);
            });
            cell.getChildren().add(dayNum);

            List<IcsEvent> dayEvents = monthEvents.stream()
                    .filter(ev -> ev.occursOn(day))
                    .toList();

            int shown = 0;
            for (IcsEvent ev : dayEvents) {
                if (shown >= 3) {
                    Label more = new Label("+" + (dayEvents.size() - shown) + " more");
                    more.setStyle("-fx-font-size: 10px; -fx-text-fill: #818cf8; -fx-font-weight: bold;");
                    more.setCursor(Cursor.HAND);
                    more.setOnMouseClicked(e -> {
                        anchorDate = day;
                        switchViewMode(ViewMode.DAY);
                    });
                    cell.getChildren().add(more);
                    break;
                }
                cell.getChildren().add(createMonthChip(ev));
                shown++;
            }

            cell.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2) {
                    showEventEditorDialog(null, day);
                }
            });

            grid.add(cell, col, row);
        }

        bodyContainer.getChildren().add(grid);
    }

    // =========================================================================
    // YEAR VIEW
    // =========================================================================

    private void renderYearView() {
        int year = anchorDate.getYear();
        periodLabel.setText(String.valueOf(year));

        LocalDate yearStart = LocalDate.of(year, 1, 1);
        LocalDate yearEnd = LocalDate.of(year, 12, 31);
        List<IcsEvent> yearEvents = fileService.getOccurrencesInRange(calendar, yearStart, yearEnd);

        Map<LocalDate, List<IcsEvent>> eventsByDate = new HashMap<>();
        for (IcsEvent ev : yearEvents) {
            LocalDate s = ev.getStartDate().isBefore(yearStart) ? yearStart : ev.getStartDate();
            LocalDate e = ev.getInclusiveEndDate().isAfter(yearEnd) ? yearEnd : ev.getInclusiveEndDate();
            for (LocalDate d = s; !d.isAfter(e); d = d.plusDays(1)) {
                eventsByDate.computeIfAbsent(d, k -> new ArrayList<>()).add(ev);
            }
        }

        GridPane yearGrid = new GridPane();
        yearGrid.setHgap(10);
        yearGrid.setVgap(10);
        yearGrid.setMaxWidth(Double.MAX_VALUE);

        for (int c = 0; c < 3; c++) {
            ColumnConstraints cc = new ColumnConstraints();
            cc.setPercentWidth(100.0 / 3.0);
            cc.setHgrow(Priority.ALWAYS);
            cc.setFillWidth(true);
            yearGrid.getColumnConstraints().add(cc);
        }

        LocalDate today = LocalDate.now();
        for (int m = 1; m <= 12; m++) {
            YearMonth ym = YearMonth.of(year, m);
            VBox miniCard = new VBox(4);
            miniCard.setPadding(new Insets(8));
            miniCard.setStyle("-fx-background-color: -header-bg; -fx-border-color: -window-border; -fx-border-radius: 8px; -fx-background-radius: 8px;");

            Label monthTitle = new Label(Month.of(m).getDisplayName(TextStyle.FULL, Locale.getDefault()));
            monthTitle.setStyle("-fx-font-size: 13px; -fx-font-weight: bold; -fx-text-fill: -title-color;");
            monthTitle.setCursor(Cursor.HAND);
            monthTitle.setOnMouseClicked(e -> {
                anchorDate = ym.atDay(1);
                switchViewMode(ViewMode.MONTH);
            });
            miniCard.getChildren().add(monthTitle);

            GridPane miniGrid = new GridPane();
            miniGrid.setHgap(2);
            miniGrid.setVgap(2);
            for (int c = 0; c < 7; c++) {
                ColumnConstraints cc = new ColumnConstraints();
                cc.setPercentWidth(100.0 / 7.0);
                miniGrid.getColumnConstraints().add(cc);
            }

            String[] letters = {"S", "M", "T", "W", "T", "F", "S"};
            for (int c = 0; c < 7; c++) {
                Label l = new Label(letters[c]);
                l.setStyle("-fx-font-size: 9px; -fx-text-fill: -text-muted; -fx-font-weight: bold;");
                GridPane.setHalignment(l, HPos.CENTER);
                miniGrid.add(l, c, 0);
            }

            int startOffset = ym.atDay(1).getDayOfWeek().getValue() % 7; // Sunday = 0
            int daysInMonth = ym.lengthOfMonth();
            for (int dayNum = 1; dayNum <= daysInMonth; dayNum++) {
                LocalDate date = ym.atDay(dayNum);
                int slot = startOffset + (dayNum - 1);
                int r = (slot / 7) + 1;
                int c = slot % 7;

                List<IcsEvent> dayEvs = eventsByDate.getOrDefault(date, List.of());
                boolean isToday = date.equals(today);

                Label dLbl = new Label(String.valueOf(dayNum));
                dLbl.setAlignment(Pos.CENTER);
                dLbl.setMaxWidth(Double.MAX_VALUE);
                dLbl.setCursor(Cursor.HAND);
                StringBuilder style = new StringBuilder("-fx-font-size: 10px; -fx-padding: 2px; -fx-background-radius: 4px; ");
                if (isToday) {
                    style.append("-fx-background-color: #4f46e5; -fx-text-fill: #ffffff; -fx-font-weight: bold;");
                } else if (!dayEvs.isEmpty()) {
                    style.append("-fx-background-color: rgba(16, 185, 129, 0.28); -fx-text-fill: -title-color; -fx-font-weight: bold;");
                } else {
                    style.append("-fx-text-fill: -text-color;");
                }
                dLbl.setStyle(style.toString());

                if (!dayEvs.isEmpty()) {
                    StringBuilder tip = new StringBuilder(DAY_TITLE_FMT.format(date));
                    for (IcsEvent ev : dayEvs) {
                        tip.append("\n• ").append(ev.getSummary());
                    }
                    Tooltip.install(dLbl, new Tooltip(tip.toString()));
                }
                dLbl.setOnMouseClicked(e -> {
                    anchorDate = date;
                    switchViewMode(ViewMode.DAY);
                });
                miniGrid.add(dLbl, c, r);
            }

            miniCard.getChildren().add(miniGrid);
            yearGrid.add(miniCard, (m - 1) % 3, (m - 1) / 3);
        }

        bodyContainer.getChildren().add(yearGrid);
    }

    // =========================================================================
    // EVENT CHIPS & CARDS
    // =========================================================================

    private Label createMonthChip(IcsEvent ev) {
        String prefix = ev.isAllDay() ? "" : (TIME_FMT.format(ev.getStart()) + " ");
        Label chip = new Label(prefix + ev.getSummary());
        chip.setMaxWidth(Double.MAX_VALUE);
        chip.setCursor(Cursor.HAND);
        chip.setStyle("-fx-background-color: " + ev.resolveDisplayColor() + "; -fx-text-fill: #ffffff; "
                + "-fx-font-size: 10px; -fx-padding: 2px 5px; -fx-background-radius: 4px;");
        Tooltip.install(chip, new Tooltip(buildEventTooltip(ev)));
        chip.setOnMouseClicked(e -> {
            e.consume();
            showEventEditorDialog(ev, ev.getStartDate());
        });
        return chip;
    }

    private VBox createEventCard(IcsEvent ev, boolean showDescription) {
        VBox card = new VBox(2);
        card.setCursor(Cursor.HAND);
        card.setPadding(new Insets(5, 8, 5, 8));
        card.setStyle("-fx-background-color: " + ev.resolveDisplayColor() + "22; "
                + "-fx-border-color: " + ev.resolveDisplayColor() + "; -fx-border-width: 0 0 0 3px; "
                + "-fx-background-radius: 4px; -fx-border-radius: 4px;");

        String timeText = ev.isAllDay()
                ? "All Day"
                : (TIME_12_FMT.format(ev.getStart()) + " – " + TIME_12_FMT.format(ev.getEnd()));
        Label title = new Label(ev.getSummary());
        title.setWrapText(true);
        title.setStyle("-fx-font-size: 12px; -fx-font-weight: bold; -fx-text-fill: -title-color;");

        Label meta = new Label(timeText + (ev.getLocation().isBlank() ? "" : ("  •  📍 " + ev.getLocation())));
        meta.setWrapText(true);
        meta.setStyle("-fx-font-size: 10px; -fx-text-fill: -text-muted;");

        card.getChildren().addAll(title, meta);
        if (showDescription && !ev.getDescription().isBlank()) {
            Label desc = new Label(ev.getDescription());
            desc.setWrapText(true);
            desc.setStyle("-fx-font-size: 11px; -fx-text-fill: -text-color;");
            card.getChildren().add(desc);
        }

        Tooltip.install(card, new Tooltip(buildEventTooltip(ev)));
        card.setOnMouseClicked(e -> {
            e.consume();
            showEventEditorDialog(ev, ev.getStartDate());
        });
        return card;
    }

    private static String buildEventTooltip(IcsEvent ev) {
        StringBuilder sb = new StringBuilder(ev.getSummary());
        sb.append("\n").append(ev.isAllDay()
                ? ("All-day: " + ev.getStartDate())
                : (ev.getStart() + " -> " + ev.getEnd()));
        if (!ev.getLocation().isBlank()) sb.append("\nLocation: ").append(ev.getLocation());
        if (!ev.getRrule().isBlank()) sb.append("\nRepeats: ").append(ev.getRrule());
        if (!ev.getDescription().isBlank()) sb.append("\n").append(ev.getDescription());
        sb.append("\n(Click to edit or delete)");
        return sb.toString();
    }

    // =========================================================================
    // EVENT CRUD DIALOG & FILE CHOOSER
    // =========================================================================

    private void showEventEditorDialog(IcsEvent existing, LocalDate defaultDate) {
        showEventEditorDialog(existing, defaultDate, LocalTime.of(9, 0));
    }

    private void showEventEditorDialog(IcsEvent existing, LocalDate defaultDate, LocalTime defaultTime) {
        if (currentFile == null) {
            Alert alert = new Alert(Alert.AlertType.INFORMATION, "Please open or create an .ics file first.");
            if (getScene() != null && getScene().getWindow() != null) {
                alert.initOwner(getScene().getWindow());
            }
            applyDialogTheme(alert.getDialogPane());
            alert.showAndWait();
            return;
        }

        boolean isEdit = existing != null;
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(isEdit ? "Edit Calendar Event" : "Add Calendar Event");
        dialog.setHeaderText(isEdit ? existing.getSummary() : "New Event in " + currentFile.getName());
        if (getScene() != null && getScene().getWindow() != null) {
            dialog.initOwner(getScene().getWindow());
        }
        applyDialogTheme(dialog.getDialogPane());

        ButtonType saveBtnType = new ButtonType("Save", ButtonBar.ButtonData.OK_DONE);
        ButtonType deleteBtnType = new ButtonType("Delete", ButtonBar.ButtonData.LEFT);
        if (isEdit) {
            dialog.getDialogPane().getButtonTypes().addAll(saveBtnType, deleteBtnType, ButtonType.CANCEL);
        } else {
            dialog.getDialogPane().getButtonTypes().addAll(saveBtnType, ButtonType.CANCEL);
        }

        GridPane form = new GridPane();
        form.setHgap(10);
        form.setVgap(8);
        form.setPadding(new Insets(10));

        TextField summaryField = new TextField(isEdit ? existing.getSummary() : "");
        summaryField.setPromptText("Event title");
        summaryField.getStyleClass().add("settings-input");
        summaryField.setPrefWidth(300);

        CheckBox allDayCheck = new CheckBox("All-day event");
        allDayCheck.setSelected(isEdit && existing.isAllDay());
        allDayCheck.setStyle("-fx-text-fill: -text-color;");

        LocalDate initStartDate = isEdit ? existing.getStartDate() : (defaultDate != null ? defaultDate : LocalDate.now());
        LocalDate initEndDate = isEdit ? existing.getInclusiveEndDate() : initStartDate;
        LocalTime initStartTime = isEdit ? existing.getStart().toLocalTime() : defaultTime;
        LocalTime initEndTime = isEdit ? existing.getEnd().toLocalTime() : defaultTime.plusHours(1);

        DatePicker startDatePicker = new DatePicker(initStartDate);
        startDatePicker.getStyleClass().add("settings-input");
        TextField startTimeField = new TextField(TIME_FMT.format(initStartTime));
        startTimeField.getStyleClass().add("settings-input");
        startTimeField.setPrefWidth(80);

        DatePicker endDatePicker = new DatePicker(initEndDate);
        endDatePicker.getStyleClass().add("settings-input");
        TextField endTimeField = new TextField(TIME_FMT.format(initEndTime));
        endTimeField.getStyleClass().add("settings-input");
        endTimeField.setPrefWidth(80);

        startTimeField.disableProperty().bind(allDayCheck.selectedProperty());
        endTimeField.disableProperty().bind(allDayCheck.selectedProperty());

        TextField locationField = new TextField(isEdit ? existing.getLocation() : "");
        locationField.getStyleClass().add("settings-input");
        locationField.setPromptText("Optional location or meeting link");

        ComboBox<String> rruleBox = new ComboBox<>();
        rruleBox.setEditable(true);
        rruleBox.getStyleClass().add("settings-input");
        rruleBox.getItems().addAll("", "FREQ=DAILY", "FREQ=WEEKLY", "FREQ=MONTHLY", "FREQ=YEARLY");
        rruleBox.setValue(isEdit ? existing.getRrule() : "");
        rruleBox.setPrefWidth(220);

        TextArea descArea = new TextArea(isEdit ? existing.getDescription() : "");
        descArea.getStyleClass().add("settings-input");
        descArea.setPrefRowCount(3);
        descArea.setWrapText(true);

        form.addRow(0, formLabel("Title:"), summaryField);
        form.add(allDayCheck, 1, 1);
        form.addRow(2, formLabel("Start:"), new HBox(6, startDatePicker, startTimeField));
        form.addRow(3, formLabel("End:"), new HBox(6, endDatePicker, endTimeField));
        form.addRow(4, formLabel("Location:"), locationField);
        form.addRow(5, formLabel("Repeat (RRULE):"), rruleBox);
        form.addRow(6, formLabel("Description:"), descArea);

        dialog.getDialogPane().setContent(form);

        Optional<ButtonType> result = dialog.showAndWait();
        if (result.isEmpty()) return;

        if (isEdit && result.get() == deleteBtnType) {
            try {
                fileService.removeEvents(currentFile, existing.getUid(), null, null);
                reloadFromDisk();
                statusLabel.setText("Deleted event: " + existing.getSummary());
            } catch (IOException ex) {
                statusLabel.setText("Failed to delete event: " + ex.getMessage());
            }
            return;
        }

        if (result.get() == saveBtnType) {
            String title = summaryField.getText().trim();
            if (title.isEmpty()) {
                title = "Untitled Event";
            }
            boolean allDay = allDayCheck.isSelected();
            LocalDate sDate = startDatePicker.getValue() != null ? startDatePicker.getValue() : LocalDate.now();
            LocalDate eDate = endDatePicker.getValue() != null ? endDatePicker.getValue() : sDate;
            if (eDate.isBefore(sDate)) eDate = sDate;

            LocalDateTime startDt;
            LocalDateTime endDt;
            if (allDay) {
                startDt = sDate.atStartOfDay();
                endDt = eDate.plusDays(1).atStartOfDay();
            } else {
                LocalTime sTime = parseTimeOrDefault(startTimeField.getText(), LocalTime.of(9, 0));
                LocalTime eTime = parseTimeOrDefault(endTimeField.getText(), sTime.plusHours(1));
                startDt = LocalDateTime.of(sDate, sTime);
                endDt = LocalDateTime.of(eDate, eTime);
                if (!endDt.isAfter(startDt)) {
                    endDt = startDt.plusHours(1);
                }
            }

            IcsEvent ev = new IcsEvent(
                    isEdit ? existing.getUid() : null,
                    title,
                    descArea.getText().trim(),
                    locationField.getText().trim(),
                    startDt,
                    endDt,
                    allDay,
                    rruleBox.getValue() != null ? rruleBox.getValue().trim() : "",
                    isEdit ? existing.getStatus() : "CONFIRMED",
                    isEdit ? existing.getCategories() : "",
                    isEdit ? existing.getColor() : ""
            );

            try {
                if (isEdit) {
                    fileService.updateEvent(currentFile, ev);
                } else {
                    fileService.addEvent(currentFile, ev);
                }
                reloadFromDisk();
                statusLabel.setText((isEdit ? "Updated" : "Added") + " event: " + ev.getSummary());
            } catch (IOException ex) {
                statusLabel.setText("Failed to save event: " + ex.getMessage());
            }
        }
    }

    private void chooseAndOpenFile() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Open iCalendar (.ics) File");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("iCalendar Files (*.ics, *.ical)", "*.ics", "*.ical"));
        if (currentFile != null && currentFile.getParentFile() != null && currentFile.getParentFile().exists()) {
            chooser.setInitialDirectory(currentFile.getParentFile());
        }
        File chosen = chooser.showOpenDialog(getScene() != null ? getScene().getWindow() : null);
        if (chosen != null) {
            loadFile(chosen);
        }
    }

    private void applyDialogTheme(DialogPane dp) {
        if (getScene() != null && getScene().getStylesheets() != null) {
            dp.getStylesheets().addAll(getScene().getStylesheets());
        }
        dp.getStyleClass().add("settings-dialog");
        dp.setStyle("-fx-background-color: -window-bg; -fx-border-color: -window-border;");
        if (getScene() != null && getScene().getRoot() != null) {
            for (String sc : getScene().getRoot().getStyleClass()) {
                if (sc.startsWith("theme-")) {
                    dp.getStyleClass().add(sc);
                }
            }
        }
    }

    private static Label formLabel(String text) {
        Label l = new Label(text);
        l.setStyle("-fx-text-fill: -text-color; -fx-font-weight: bold;");
        return l;
    }

    private static LocalTime parseTimeOrDefault(String text, LocalTime fallback) {
        if (text == null || text.isBlank()) return fallback;
        try {
            return LocalTime.parse(text.trim(), TIME_FMT);
        } catch (Exception e) {
            return fallback;
        }
    }

    private static boolean isSameFile(File a, File b) {
        if (a == null || b == null) return false;
        try {
            return a.getCanonicalPath().equalsIgnoreCase(b.getCanonicalPath());
        } catch (IOException e) {
            return a.getAbsolutePath().equalsIgnoreCase(b.getAbsolutePath());
        }
    }

    public ViewMode getViewMode() {
        return viewMode;
    }

    public IcsCalendar getCalendar() {
        return calendar;
    }

    public void dispose() {
        if (changeListenerHandle != null) {
            try {
                changeListenerHandle.close();
            } catch (Exception _) {}
        }
    }
}
