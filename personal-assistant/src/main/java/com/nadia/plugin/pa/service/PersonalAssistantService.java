package com.nadia.plugin.pa.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Core business service backing the Personal Assistant Operations Center desktop view in Nadia.
 * <p>
 * Provides unified, asynchronous integration with:</p>
 * <ul>
 *   <li>Google Calendar multi-calendar color-coordinated event sync, creation, update, and deletion via {@code gws}.</li>
 *   <li>Gmail priority message filtering, draft management, and autonomous AI response drafting via the Personal Assistant persona.</li>
 *   <li>Google Tasks task list switching, CRUD task manipulation, and completion toggles.</li>
 *   <li>Tracked blog RSS/JSON monitoring and AI-synthesized intelligence article feeds.</li>
 *   <li>Hourly weather forecasting for the remainder of today via Open-Meteo and local geocoding.</li>
 *   <li>Draggable widget layout and view mode persistence backed by {@link LayoutService}.</li>
 * </ul>
 * <p>Exposes typed DTO records and asynchronous operations for desktop dashboard widgets.</p>
 */
public interface PersonalAssistantService {

    /**
     * DTO record representing a Google Calendar metadata descriptor.
     *
     * @param id              unique Google Calendar identifier
     * @param summary         calendar display name
     * @param backgroundColor calendar background hex color
     * @param foregroundColor calendar foreground hex color
     * @param isPrimary       {@code true} if this is the user's primary calendar
     * @param isSelected      {@code true} if the calendar is currently selected for display
     */
    public record CalendarInfo(
            String id,
            String summary,
            String backgroundColor,
            String foregroundColor,
            boolean isPrimary,
            boolean isSelected
    ) {}

    /**
     * DTO record representing a single Google Calendar event item.
     *
     * @param id               unique Google Calendar event identifier
     * @param calendarId       identifier of the parent calendar
     * @param calendarName     display name of the parent calendar
     * @param calendarColor    display color of the parent calendar
     * @param summary          event title or summary
     * @param description      detailed event description
     * @param location         event location string
     * @param startDateTime    raw start date or RFC 3339 timestamp string
     * @param endDateTime      raw end date or RFC 3339 timestamp string
     * @param localStartDate   parsed start date in the user's local timezone
     * @param localEndDate     parsed end date in the user's local timezone
     * @param displayTimeRange formatted display time range (e.g., "3:45 PM - 6:00 PM" or "All Day")
     * @param isAllDay         {@code true} if this is an all-day event
     * @param htmlLink         direct web URL to view the event in Google Calendar
     */
    public record CalendarEventItem(
            String id,
            String calendarId,
            String calendarName,
            String calendarColor,
            String summary,
            String description,
            String location,
            String startDateTime,
            String endDateTime,
            LocalDate localStartDate,
            LocalDate localEndDate,
            String displayTimeRange,
            boolean isAllDay,
            String htmlLink
    ) {
        /**
         * Returns true if this event falls on or spans across the specified date.
         *
         * @param date the date to check
         * @return true if event matches this date
         */
        public boolean matchesDate(LocalDate date) {
            if (date == null) return false;
            // Fall back to ISO date prefix matching when neither local boundary could be parsed
            if (localStartDate == null && localEndDate == null) {
                return startDateTime != null && startDateTime.startsWith(date.toString());
            }
            // Mirror a single-sided boundary so open-ended dates match the available endpoint
            LocalDate s = localStartDate != null ? localStartDate : localEndDate;
            LocalDate e = localEndDate != null ? localEndDate : localStartDate;
            return !date.isBefore(s) && !date.isAfter(e);
        }
    }

    /**
     * DTO record representing a Gmail message or draft item.
     *
     * @param id          unique message identifier or draft identifier
     * @param threadId    Gmail thread identifier
     * @param from        sender email address or name
     * @param to          recipient email address or name
     * @param subject     subject line of the email or draft
     * @param snippet     short body summary or text preview
     * @param dateStr     formatted display date or relative timestamp
     * @param isUnread    whether the email is marked as unread
     * @param isImportant whether the email is flagged as important or starred
     * @param isDraft     whether this item is a draft email
     * @param isAiDraft   whether this draft was composed by Personal Assistant AI
     * @param draftId     the Gmail draft ID (if this item is a draft)
     * @param label       display label tag (e.g. "Draft", "Important", "Inbox")
     */
    public record EmailItem(
            String id,
            String threadId,
            String from,
            String to,
            String subject,
            String snippet,
            String dateStr,
            boolean isUnread,
            boolean isImportant,
            boolean isDraft,
            boolean isAiDraft,
            String draftId,
            String label
    ) {
        /**
         * Convenience constructor for backwards compatibility with 11-argument callers.
         *
         * @param id          unique message identifier
         * @param threadId    Gmail thread identifier
         * @param from        sender email address
         * @param to          recipient email address
         * @param subject     subject line
         * @param snippet     snippet text
         * @param dateStr     date string
         * @param isUnread    unread status
         * @param isImportant important status
         * @param isDraft     draft status
         * @param isAiDraft   AI draft flag
         */
        public EmailItem(String id, String threadId, String from, String to, String subject, String snippet,
                         String dateStr, boolean isUnread, boolean isImportant, boolean isDraft, boolean isAiDraft) {
            // Reuse message id as draftId for drafts and derive a single display label by priority
            this(id, threadId, from, to, subject, snippet, dateStr, isUnread, isImportant, isDraft, isAiDraft,
                    isDraft ? id : null, isDraft ? "Draft" : (isImportant ? "Important" : (isUnread ? "Unread" : "Inbox")));
        }
    }

    /**
     * DTO record representing a Google Tasks task list / group.
     *
     * @param id      unique task list identifier
     * @param title   task list display title
     * @param updated RFC 3339 last-modified timestamp
     */
    public record TaskGroupItem(
            String id,
            String title,
            String updated
    ) {}

    /**
     * DTO record representing a single Google Task.
     *
     * @param id          unique task identifier
     * @param taskListId  parent task list identifier
     * @param title       task title
     * @param notes       optional task description or notes
     * @param status      task status string (e.g., {@code "needsAction"} or {@code "completed"})
     * @param due         optional due date ISO string
     * @param isCompleted {@code true} if the task is marked completed
     */
    public record TaskItem(
            String id,
            String taskListId,
            String title,
            String notes,
            String status,
            String due,
            boolean isCompleted
    ) {}

    /**
     * DTO record representing an article entry from tracked blogs.
     *
     * @param id         unique persisted brief identifier
     * @param title      article headline or title
     * @param blogSource source blog or publication name
     * @param url        canonical article URL
     * @param summary    AI-synthesized or extracted article summary
     * @param dateTime   publication or ingestion timestamp
     */
    public record BlogArticleItem(
            Long id,
            String title,
            String blogSource,
            String url,
            String summary,
            LocalDateTime dateTime
    ) {}

    /**
     * DTO record representing an hourly weather forecast slot.
     *
     * @param time           ISO 8601 forecast timestamp
     * @param displayHour    formatted local hour label (e.g., "3 PM")
     * @param temperature    formatted temperature string with unit
     * @param precipitation  formatted precipitation probability or amount
     * @param weatherCode    WMO weather interpretation code
     * @param conditionText  human-readable weather condition description
     * @param conditionEmoji emoji icon representing the weather condition
     */
    public record HourlyForecastItem(
            String time,
            String displayHour,
            String temperature,
            String precipitation,
            int weatherCode,
            String conditionText,
            String conditionEmoji
    ) {}

    /**
     * DTO record representing consolidated weather forecast data for the rest of today.
     *
     * @param location       resolved location display name
     * @param currentTemp    formatted current temperature
     * @param highTemp       formatted daily high temperature
     * @param lowTemp        formatted daily low temperature
     * @param precipitation  formatted precipitation summary
     * @param windSpeed      formatted wind speed summary
     * @param weatherCode    current WMO weather interpretation code
     * @param conditionText  human-readable current weather condition
     * @param conditionEmoji emoji icon representing current weather
     * @param hourlyForecast list of remaining hourly forecast slots for today
     */
    public record WeatherForecastData(
            String location,
            String currentTemp,
            String highTemp,
            String lowTemp,
            String precipitation,
            String windSpeed,
            int weatherCode,
            String conditionText,
            String conditionEmoji,
            List<HourlyForecastItem> hourlyForecast
    ) {}

    /**
     * Helper utility to safely convert an ISO 8601 or RFC 3339 date/time string into the user's local LocalDate.
     *
     * @param dateStr the input date or timestamp string
     * @return the local LocalDate
     */
    static LocalDate parseToLocalDate(String dateStr) {
        return PersonalAssistantServiceImpl.parseToLocalDate(dateStr);
    }

    /**
     * Formats the start and end timestamp strings into a clean local display time range (e.g. "3:45 PM - 6:00 PM" or "All Day").
     *
     * @param startStr the start date/time
     * @param endStr   the end date/time
     * @param allDay   true if all-day event
     * @return formatted time range string
     */
    static String formatTimeRange(String startStr, String endStr, boolean allDay) {
        return PersonalAssistantServiceImpl.formatTimeRange(startStr, endStr, allDay);
    }

    /**
     * Retrieves all user Google Calendars with their associated colors and display names.
     *
     * @return list of {@link CalendarInfo} records
     */
    List<CalendarInfo> getCalendarList();

    /**
     * Retrieves all events occurring within the specified date range across active Google Calendars.
     * Executes queries across all user calendars in parallel using virtual threads.
     *
     * @param startDate the start date
     * @param endDate   the end date
     * @return list of parsed {@link CalendarEventItem} records
     */
    List<CalendarEventItem> getEventsForRange(LocalDate startDate, LocalDate endDate);

    /**
     * Creates a new event in the specified Google Calendar.
     *
     * @param calendarId  the target calendar ID
     * @param title       the event title
     * @param start       the start date and time
     * @param end         the end date and time
     * @param location    the event location
     * @param description the event description
     * @return true if successfully created
     */
    boolean createCalendarEvent(String calendarId, String title, LocalDateTime start, LocalDateTime end, String location, String description);

    /**
     * Updates an existing event in Google Calendar.
     *
     * @param calendarId  the calendar ID
     * @param eventId     the event ID to update
     * @param title       the new summary
     * @param start       the new start time
     * @param end         the new end time
     * @param location    the new location
     * @param description the new description
     * @return true if successfully updated
     */
    boolean updateCalendarEvent(String calendarId, String eventId, String title, LocalDateTime start, LocalDateTime end, String location, String description);

    /**
     * Deletes an event from Google Calendar.
     *
     * @param calendarId the calendar ID
     * @param eventId    the event ID
     * @return true if successfully deleted
     */
    boolean deleteCalendarEvent(String calendarId, String eventId);

    /**
     * Retrieves all active drafts stored in Gmail, resolving full metadata (recipient, subject, body snippet, date, and "Draft" label).
     *
     * @return list of {@link EmailItem} draft records
     */
    List<EmailItem> getDrafts();

    /**
     * Fetches detailed headers, recipient, subject, and body snippet for a specific Gmail draft ID.
     *
     * @param draftId the Gmail draft identifier
     * @return {@link EmailItem} populated with draft information and "Draft" label, or {@code null} if failed
     */
    EmailItem getDraftDetail(String draftId);

    /**
     * Retrieves important emails and currently active drafts stored in Gmail.
     * All drafts are given the label "Draft" and shown at the top of the list.
     *
     * @return list of {@link EmailItem} records
     */
    List<EmailItem> getImportantAndDraftEmails();

    /**
     * Retrieves all emails received or created today, including active Gmail drafts.
     *
     * @return list of {@link EmailItem} records
     */
    List<EmailItem> getTodayEmails();

    /**
     * Marks an email as read or unread.
     *
     * @param messageId the Gmail message ID
     * @param unread    whether to mark unread (true) or read (false)
     * @return true if successfully modified
     */
    boolean markEmailReadUnread(String messageId, boolean unread);

    /**
     * Deletes or trashes a Gmail message.
     *
     * @param messageId the message ID
     * @return true if successfully trashed
     */
    boolean deleteEmail(String messageId);

    /**
     * Asks the Personal Assistant AI persona to analyze an incoming email and formulate a professional draft response.
     * Automatically creates and stores the draft in Gmail with the "Draft" label.
     *
     * @param messageId incoming message ID
     * @param sender    sender name/email
     * @param subject   email subject
     * @param snippet   email body snippet or content
     * @return the generated draft response text
     */
    String draftAiResponse(String messageId, String sender, String subject, String snippet);

    /**
     * Creates and stores a draft message in Gmail labeled "Draft" using RFC 2822 formatting and Base64URL encoding.
     *
     * @param to      recipient email
     * @param subject subject line
     * @param body    body text
     * @return true if draft was saved in Gmail
     */
    boolean createDraft(String to, String subject, String body);

    /**
     * Updates an existing draft stored in Gmail with updated recipient, subject, or body content.
     *
     * @param draftId the Gmail draft identifier
     * @param to      updated recipient email
     * @param subject updated subject line
     * @param body    updated body content
     * @return true if draft was successfully updated
     */
    boolean updateDraft(String draftId, String to, String subject, String body);

    /**
     * Sends an existing draft directly from Gmail.
     *
     * @param draftId the Gmail draft identifier
     * @return true if successfully sent
     */
    boolean sendDraft(String draftId);

    /**
     * Directly sends a new email message via Gmail.
     *
     * @param to      recipient email address
     * @param subject subject line
     * @param body    body text
     * @return true if successfully dispatched
     */
    boolean sendEmail(String to, String subject, String body);

    /**
     * Deletes or discards a draft message from Gmail.
     *
     * @param draftId the draft ID
     * @return true if successfully discarded
     */
    boolean deleteDraft(String draftId);

    /**
     * Retrieves all task lists / groups from Google Tasks.
     *
     * @return list of {@link TaskGroupItem} records
     */
    List<TaskGroupItem> getTaskLists();

    /**
     * Retrieves all tasks within a specific task list.
     *
     * @param taskListId the task list ID
     * @return list of {@link TaskItem} records
     */
    List<TaskItem> getTasks(String taskListId);

    /**
     * Creates a new task in Google Tasks.
     *
     * @param taskListId target task list ID
     * @param title      task title
     * @param notes      task description or notes
     * @param due        due date ISO string
     * @return true if created
     */
    boolean createTask(String taskListId, String title, String notes, String due);

    /**
     * Updates an existing task's title, notes, or completion status.
     *
     * @param taskListId task list ID
     * @param taskId     task ID
     * @param title      new title
     * @param notes      new notes
     * @param status     status ("completed" or "needsAction")
     * @return true if updated
     */
    boolean updateTask(String taskListId, String taskId, String title, String notes, String status);

    /**
     * Deletes a task from Google Tasks.
     *
     * @param taskListId task list ID
     * @param taskId     task ID
     * @return true if deleted
     */
    boolean deleteTask(String taskListId, String taskId);

    /**
     * Toggles task completion state.
     *
     * @param taskListId task list ID
     * @param taskId     task ID
     * @param completed  whether the task is completed
     * @return true if updated
     */
    boolean toggleTaskComplete(String taskListId, String taskId, boolean completed);

    /**
     * Retrieves recent articles from tracked blogs recorded in the Briefs system.
     *
     * @return list of {@link BlogArticleItem} records
     */
    List<BlogArticleItem> getTrackedBlogArticles();

    /**
     * Triggers active blog monitoring scans across tracked publications.
     */
    void refreshBlogFeeds();

    /**
     * Retrieves weather forecast data for the rest of today for a given location address.
     *
     * @param address the location name / address (defaults to Paris, KY)
     * @return {@link WeatherForecastData} record
     */
    WeatherForecastData getWeatherForecast(String address);

    /**
     * Reads a persisted system setting for the Personal Assistant view.
     *
     * @param key        the setting key
     * @param defaultVal fallback default value
     * @return persisted value or default
     */
    String getSavedSetting(String key, String defaultVal);

    /**
     * Persists a system setting for the Personal Assistant view.
     *
     * @param key the setting key
     * @param val the value to save
     */
    void saveSetting(String key, String val);

    /**
     * DTO record representing a staff brief entry inserted by Nadia or specialist staff personas.
     *
     * @param id        unique persisted brief database identifier
     * @param dateTime  timestamp when the brief entry was stored or last updated
     * @param category  brief category (e.g., {@code "news"}, {@code "market"}, {@code "weather"}, {@code "todo"})
     * @param text      brief content body
     * @param staffName authoring staff persona name (may be {@code null} or blank)
     * @param code      optional deduplication/tracking code
     */
    public record StaffBriefItem(
            long id,
            LocalDateTime dateTime,
            String category,
            String text,
            String staffName,
            String code
    ) {}

    /**
     * Retrieves all active brief entries inserted by Nadia and specialist staff personas,
     * ordered newest first.
     *
     * @return list of {@link StaffBriefItem} records
     */
    default List<StaffBriefItem> getStaffBriefEntries() {
        return Collections.emptyList();
    }

    /**
     * Dismisses and closes out a specific brief entry by its database ID so it is removed
     * from the Personal Assistant view and persistent brief store.
     *
     * @param id unique database identifier of the brief entry
     * @return {@code true} if the brief entry was found and closed out
     */
    default boolean dismissBriefEntry(long id) {
        return false;
    }

    /**
     * Clears and closes out all active brief entries from the persistent brief store.
     */
    default void clearAllBriefEntries() {
        // Default no-op
    }

    /**
     * Registers a listener notified whenever brief entries are added, updated, or dismissed
     * by any staff persona or tool.
     *
     * @param listener callback invoked on brief store changes
     * @return {@link AutoCloseable} handle to unregister the listener
     */
    default AutoCloseable onBriefsChanged(Runnable listener) {
        return () -> {};
    }
}
