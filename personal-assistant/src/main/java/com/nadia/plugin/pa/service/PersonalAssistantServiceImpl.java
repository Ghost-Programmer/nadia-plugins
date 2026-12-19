package com.nadia.plugin.pa.service;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginBriefEntry;
import com.nadia.app.plugin.api.PluginChatTurn;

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
 * Provides unified, asynchronous integration with:
 * </p>
 * <ul>
 *   <li>Google Calendar multi-calendar color-coordinated event sync, creation, update, and deletion via {@code gws}.</li>
 *   <li>Gmail priority message filtering, draft management, and autonomous AI response drafting via the Personal Assistant persona.</li>
 *   <li>Google Tasks task list switching, CRUD task manipulation, and completion toggles.</li>
 *   <li>Tracked blog RSS/JSON monitoring and AI-synthesized intelligence article feeds.</li>
 *   <li>Hourly weather forecasting for the remainder of today via Open-Meteo and local geocoding.</li>
 *   <li>Draggable widget layout and view mode persistence backed by {@link LayoutService}.</li>
 * </ul>
 * <p>
 * Thread-safety: This service holds only immutable or thread-safe Spring dependencies and spawns
 * short-lived virtual threads for parallel calendar queries and asynchronous blog refreshes.
 * </p>
 */
public class PersonalAssistantServiceImpl implements PersonalAssistantService {

    /** SLF4J logger for Personal Assistant service diagnostics and external CLI warnings. */
    private static final Logger logger = LoggerFactory.getLogger(PersonalAssistantService.class);

    /** Formatter used to display hourly weather slots in 12-hour local time (e.g., {@code 2:00 PM}). */
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("h:mm a");

    /** Optional layout and user-setting persistence service for dashboard preferences. */
    private final NadiaPluginContext pluginContext;

    /** Repository storing parsed intelligence briefs and tracked blog news entries. */
        /** Optional AI orchestrator used to generate context-aware Gmail reply drafts. */
        /** Optional blog watcher tool invoked asynchronously to refresh tracked tech feeds. */
        /** Jackson mapper shared for serializing {@code gws} CLI arguments and parsing JSON responses. */
    private final ObjectMapper objectMapper;

    /**
     * Constructs a new {@code PersonalAssistantServiceImpl} with required and optional subsystem dependencies.
     *
     * @param layoutService     the layout and settings persistence service
     * @param briefRepository   the repository for stored system intelligence briefs
     * @param orchestrator      the AI cognitive orchestrator (may be {@code null} if AI drafting is disabled)
     * @param blogWatcherTool   the RSS/JSON blog monitoring tool (may be {@code null} if blog polling is disabled)
     */
    public PersonalAssistantServiceImpl(NadiaPluginContext pluginContext, GoogleDriveService driveService) {
        this.pluginContext = pluginContext;
        this.objectMapper = new ObjectMapper();
    }

    // =========================================================================
    // 1. GOOGLE CALENDAR OPERATIONS
    // =========================================================================

    /**
     * Retrieves all user Google Calendars with their associated colors and display names.
     *
     * @return list of {@link CalendarInfo} records
     */
    @Override
    public List<CalendarInfo> getCalendarList() {
        List<CalendarInfo> list = new ArrayList<>();
        try {
            String output = executeGwsCommand("calendar", "calendarList", "list");
            if (output != null && !output.isBlank()) {
                JsonNode root = objectMapper.readTree(output);
                JsonNode items = root.get("items");
                if (items != null && items.isArray()) {
                    for (JsonNode item : items) {
                        String id = item.path("id").asText("");
                        // Prefer user-defined summaryOverride over the calendar's original summary
                        String summary = item.path("summaryOverride").asText(item.path("summary").asText("Calendar"));
                        String bg = item.path("backgroundColor").asText("#6366f1");
                        String fg = item.path("foregroundColor").asText("#ffffff");
                        boolean primary = item.path("primary").asBoolean(false);
                        boolean selected = item.path("selected").asBoolean(true);
                        list.add(new CalendarInfo(id, summary, bg, fg, primary, selected));
                    }
                }
            }
        } catch (Exception e) {
            logger.warn("[PersonalAssistantService] Failed to list calendars: {}", e.getMessage());
        }

        // Fallback default calendars if CLI returns empty
        if (list.isEmpty()) {
            list.add(new CalendarInfo("primary", "Personal Calendar", "#9fc6e7", "#000000", true, true));
            list.add(new CalendarInfo("family", "Family", "#9a9cff", "#000000", false, true));
            list.add(new CalendarInfo("band", "Marching Band", "#4986e7", "#ffffff", false, true));
        }
        return list;
    }

    /**
     * Helper utility to safely convert an ISO 8601 or RFC 3339 date/time string into the user's local LocalDate.
     *
     * @param dateStr the input date or timestamp string
     * @return the local LocalDate
     */
    public static LocalDate parseToLocalDate(String dateStr) {
        if (dateStr == null || dateStr.isBlank()) return LocalDate.now();
        try {
            // Date-only values (all-day events) have no time component or timezone offset
            if (!dateStr.contains("T")) {
                return LocalDate.parse(dateStr);
            }
            ZonedDateTime zdt = ZonedDateTime.parse(dateStr, DateTimeFormatter.ISO_DATE_TIME);
            return zdt.withZoneSameInstant(ZoneId.systemDefault()).toLocalDate();
        } catch (Exception e) {
            try {
                // Fallback to OffsetDateTime if zone region ID parsing fails
                OffsetDateTime odt = OffsetDateTime.parse(dateStr);
                return odt.atZoneSameInstant(ZoneId.systemDefault()).toLocalDate();
            } catch (Exception e2) {
                try {
                    // Last-resort prefix slice for malformed timestamp strings containing YYYY-MM-DD
                    return LocalDate.parse(dateStr.substring(0, 10));
                } catch (Exception e3) {
                    return LocalDate.now();
                }
            }
        }
    }

    /**
     * Formats the start and end timestamp strings into a clean local display time range (e.g. "3:45 PM - 6:00 PM" or "All Day").
     *
     * @param startStr the start date/time
     * @param endStr   the end date/time
     * @param allDay   true if all-day event
     * @return formatted time range string
     */
    public static String formatTimeRange(String startStr, String endStr, boolean allDay) {
        if (allDay || startStr == null || !startStr.contains("T")) {
            return "All Day";
        }
        try {
            // Convert event timestamps into the host system's local timezone before formatting
            ZonedDateTime sZdt = ZonedDateTime.parse(startStr, DateTimeFormatter.ISO_DATE_TIME).withZoneSameInstant(ZoneId.systemDefault());
            String startFormatted = sZdt.format(DateTimeFormatter.ofPattern("h:mm a"));
            if (endStr != null && endStr.contains("T")) {
                ZonedDateTime eZdt = ZonedDateTime.parse(endStr, DateTimeFormatter.ISO_DATE_TIME).withZoneSameInstant(ZoneId.systemDefault());
                String endFormatted = eZdt.format(DateTimeFormatter.ofPattern("h:mm a"));
                return startFormatted + " - " + endFormatted;
            }
            return startFormatted;
        } catch (Exception e) {
            return "Scheduled";
        }
    }

    /**
     * Retrieves all events occurring within the specified date range across active Google Calendars.
     * Executes queries across all user calendars in parallel using virtual threads.
     *
     * @param startDate the start date
     * @param endDate   the end date
     * @return list of parsed {@link CalendarEventItem} records
     */
    @Override
    public List<CalendarEventItem> getEventsForRange(LocalDate startDate, LocalDate endDate) {
        // Thread-safe list because virtual threads append events concurrently per calendar
        List<CalendarEventItem> events = Collections.synchronizedList(new ArrayList<>());
        List<CalendarInfo> calendars = getCalendarList();

        // Span from start of startDate to start of the day after endDate (exclusive upper bound)
        String timeMin = startDate.atStartOfDay().atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
        String timeMax = endDate.plusDays(1).atStartOfDay().atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);

        // Fan out one virtual thread per calendar so slow gws subprocess calls overlap
        java.util.concurrent.ExecutorService vExecutor = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor();
        List<CompletableFuture<Void>> futures = new ArrayList<>();
        for (CalendarInfo cal : calendars) {
            futures.add(CompletableFuture.runAsync(() -> {
                try {
                    Map<String, Object> params = new LinkedHashMap<>();
                    params.put("calendarId", cal.id());
                    params.put("timeMin", timeMin);
                    params.put("timeMax", timeMax);
                    // Expand recurring events into individual occurrences within the window
                    params.put("singleEvents", true);
                    params.put("orderBy", "startTime");

                    String paramsJson = objectMapper.writeValueAsString(params);
                    String evJson = executeGwsCommand("calendar", "events", "list", "--params", paramsJson);
                    if (evJson != null && !evJson.isBlank()) {
                        JsonNode root = objectMapper.readTree(evJson);
                        JsonNode items = root.get("items");
                        if (items != null && items.isArray()) {
                            for (JsonNode ev : items) {
                                String id = ev.path("id").asText(UUID.randomUUID().toString());
                                String summary = ev.path("summary").asText("Untitled Event");
                                String desc = ev.path("description").asText("");
                                String loc = ev.path("location").asText("");
                                String link = ev.path("htmlLink").asText("https://calendar.google.com/calendar/r");

                                JsonNode startNode = ev.path("start");
                                JsonNode endNode = ev.path("end");
                                String start = startNode.path("dateTime").asText(startNode.path("date").asText(""));
                                String end = endNode.path("dateTime").asText(endNode.path("date").asText(""));
                                boolean allDay = startNode.has("date");

                                LocalDate lStart = parseToLocalDate(start);
                                LocalDate lEnd = parseToLocalDate(end);
                                // Google Calendar uses exclusive end dates for all-day and midnight-ending events; adjust to inclusive local end date
                                if (allDay && lEnd != null && lStart != null && lEnd.isAfter(lStart)) {
                                    lEnd = lEnd.minusDays(1);
                                } else if (!allDay && end != null && (end.contains("T00:00:00") || end.endsWith("T00:00:00Z")) && lEnd != null && lStart != null && lEnd.isAfter(lStart)) {
                                    lEnd = lEnd.minusDays(1);
                                }
                                String timeRange = formatTimeRange(start, end, allDay);

                                events.add(new CalendarEventItem(
                                        id,
                                        cal.id(),
                                        cal.summary(),
                                        cal.backgroundColor(),
                                        summary,
                                        desc,
                                        loc,
                                        start,
                                        end,
                                        lStart,
                                        lEnd,
                                        timeRange,
                                        allDay,
                                        link
                                ));
                            }
                        }
                    }
                } catch (Exception e) {
                    logger.debug("[PersonalAssistantService] Calendar fetch error for '{}': {}", cal.summary(), e.getMessage());
                }
            }, vExecutor));
        }

        try {
            // Cap total wait time so a stalled calendar query does not block the UI
            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            logger.warn("[PersonalAssistantService] Parallel calendar fetch completed with warning: {}", e.getMessage());
        } finally {
            vExecutor.close();
        }

        // Sort events by start date/time
        events.sort(Comparator.comparing(CalendarEventItem::startDateTime));
        return new ArrayList<>(events);
    }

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
    @Override
    public boolean createCalendarEvent(String calendarId, String title, LocalDateTime start, LocalDateTime end, String location, String description) {
        try {
            String calId = (calendarId != null && !calendarId.isBlank()) ? calendarId : "primary";
            ZoneId zone = ZoneId.systemDefault();

            // Build full event payload for Google Calendar events.insert
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("summary", title);
            if (location != null && !location.isBlank()) body.put("location", location);
            if (description != null && !description.isBlank()) body.put("description", description);

            Map<String, String> startMap = new HashMap<>();
            startMap.put("dateTime", start.atZone(zone).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
            body.put("start", startMap);

            Map<String, String> endMap = new HashMap<>();
            endMap.put("dateTime", end.atZone(zone).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
            body.put("end", endMap);

            Map<String, String> params = Map.of("calendarId", calId);

            String paramsJson = objectMapper.writeValueAsString(params);
            String bodyJson = objectMapper.writeValueAsString(body);

            String out = executeGwsCommand("calendar", "events", "insert", "--params", paramsJson, "--json", bodyJson);
            logger.info("[PersonalAssistantService] Created calendar event '{}': {}", title, out);
            return out != null && !out.contains("error");
        } catch (Exception e) {
            logger.error("[PersonalAssistantService] Failed to create calendar event", e);
            return false;
        }
    }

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
    @Override
    public boolean updateCalendarEvent(String calendarId, String eventId, String title, LocalDateTime start, LocalDateTime end, String location, String description) {
        try {
            String calId = (calendarId != null && !calendarId.isBlank()) ? calendarId : "primary";
            ZoneId zone = ZoneId.systemDefault();

            // Build partial-update body containing only non-null fields for PATCH semantics
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("summary", title);
            if (location != null) body.put("location", location);
            if (description != null) body.put("description", description);

            if (start != null) {
                body.put("start", Map.of("dateTime", start.atZone(zone).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)));
            }
            if (end != null) {
                body.put("end", Map.of("dateTime", end.atZone(zone).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)));
            }

            Map<String, String> params = Map.of("calendarId", calId, "eventId", eventId);
            String paramsJson = objectMapper.writeValueAsString(params);
            String bodyJson = objectMapper.writeValueAsString(body);

            String out = executeGwsCommand("calendar", "events", "patch", "--params", paramsJson, "--json", bodyJson);
            return out != null && !out.contains("error");
        } catch (Exception e) {
            logger.error("[PersonalAssistantService] Failed to update calendar event", e);
            return false;
        }
    }

    /**
     * Deletes an event from Google Calendar.
     *
     * @param calendarId the calendar ID
     * @param eventId    the event ID
     * @return true if successfully deleted
     */
    @Override
    public boolean deleteCalendarEvent(String calendarId, String eventId) {
        try {
            String calId = (calendarId != null && !calendarId.isBlank()) ? calendarId : "primary";
            Map<String, String> params = Map.of("calendarId", calId, "eventId", eventId);
            String paramsJson = objectMapper.writeValueAsString(params);
            String out = executeGwsCommand("calendar", "events", "delete", "--params", paramsJson);
            return out != null && !out.contains("error");
        } catch (Exception e) {
            logger.error("[PersonalAssistantService] Failed to delete calendar event", e);
            return false;
        }
    }

    // =========================================================================
    // 2. GMAIL EMAILS & DRAFT OPERATIONS
    // =========================================================================

    /**
     * Retrieves all active drafts stored in Gmail, resolving full metadata (recipient, subject, body snippet, date, and "Draft" label).
     *
     * @return list of {@link EmailItem} draft records
     */
    @Override
    public List<EmailItem> getDrafts() {
        List<EmailItem> draftsList = new ArrayList<>();
        try {
            String draftJson = executeGwsCommand("gmail", "users", "drafts", "list", "--params", "{\"userId\":\"me\"}");
            if (draftJson != null && !draftJson.isBlank()) {
                JsonNode root = objectMapper.readTree(draftJson);
                JsonNode drafts = root.get("drafts");
                if (drafts != null && drafts.isArray()) {
                    for (JsonNode d : drafts) {
                        String draftId = d.path("id").asText();
                        EmailItem item = getDraftDetail(draftId);
                        if (item != null) {
                            draftsList.add(item);
                        }
                    }
                }
            }
        } catch (Exception e) {
            logger.warn("[PersonalAssistantService] Failed to fetch Gmail drafts: {}", e.getMessage());
        }
        return draftsList;
    }

    /**
     * Fetches detailed headers, recipient, subject, and body snippet for a specific Gmail draft ID.
     *
     * @param draftId the Gmail draft identifier
     * @return {@link EmailItem} populated with draft information and "Draft" label, or {@code null} if failed
     */
    @Override
    public EmailItem getDraftDetail(String draftId) {
        try {
            Map<String, String> p = Map.of("userId", "me", "id", draftId, "format", "full");
            String res = executeGwsCommand("gmail", "users", "drafts", "get", "--params", objectMapper.writeValueAsString(p));
            if (res != null && !res.isBlank()) {
                JsonNode node = objectMapper.readTree(res);
                JsonNode msgNode = node.path("message");
                String msgId = msgNode.path("id").asText(draftId);
                String threadId = msgNode.path("threadId").asText("");
                String snippet = msgNode.path("snippet").asText("");

                String from = "Me (Draft)";
                String to = "";
                String subject = "(Draft Subject)";
                String dateStr = "Draft";

                JsonNode headers = msgNode.path("payload").path("headers");
                if (headers != null && headers.isArray()) {
                    for (JsonNode h : headers) {
                        String name = h.path("name").asText("");
                        String val = h.path("value").asText("");
                        if ("From".equalsIgnoreCase(name) && !val.isBlank()) from = val;
                        if ("To".equalsIgnoreCase(name) && !val.isBlank()) to = val;
                        if ("Subject".equalsIgnoreCase(name) && !val.isBlank()) subject = val;
                        if ("Date".equalsIgnoreCase(name) && !val.isBlank()) dateStr = formatEmailDate(val);
                    }
                }

                // Fallback: if Gmail returned an empty snippet, decode the raw Base64URL body payload
                if (snippet.isBlank()) {
                    String bodyData = msgNode.path("payload").path("body").path("data").asText("");
                    if (bodyData.isBlank()) {
                        // Multipart drafts store body content under payload.parts[0] rather than payload.body
                        JsonNode parts = msgNode.path("payload").path("parts");
                        if (parts != null && parts.isArray() && !parts.isEmpty()) {
                            bodyData = parts.get(0).path("body").path("data").asText("");
                        }
                    }
                    if (!bodyData.isBlank()) {
                        try {
                            byte[] decoded = Base64.getUrlDecoder().decode(bodyData);
                            snippet = new String(decoded, StandardCharsets.UTF_8).trim();
                        } catch (Exception ex) {
                            // Ignore malformed Base64URL payload segments
                        }
                    }
                }

                // Heuristic flag identifying replies drafted by the Personal Assistant persona
                boolean isAiDraft = (subject.startsWith("Re:") && from.contains("Draft")) || snippet.contains("Jeff");

                return new EmailItem(
                        msgId,
                        threadId,
                        from,
                        to,
                        subject.isBlank() ? "Draft Response" : subject,
                        snippet,
                        dateStr,
                        false,
                        false,
                        true,
                        isAiDraft,
                        draftId,
                        "Draft"
                );
            }
        } catch (Exception e) {
            logger.debug("[PersonalAssistantService] Draft detail parse error for draft {}: {}", draftId, e.getMessage());
        }
        return null;
    }

    /**
     * Retrieves important emails and currently active drafts stored in Gmail.
     * All drafts are given the label "Draft" and shown at the top of the list.
     *
     * @return list of {@link EmailItem} records
     */
    @Override
    public List<EmailItem> getImportantAndDraftEmails() {
        List<EmailItem> list = new ArrayList<>();
        Set<String> seenIds = new HashSet<>();

        // 1. Fetch Drafts with "Draft" label from Gmail and record IDs to avoid duplicates
        List<EmailItem> drafts = getDrafts();
        for (EmailItem d : drafts) {
            list.add(d);
            seenIds.add(d.id());
            if (d.draftId() != null) seenIds.add(d.draftId());
        }

        // 2. Fetch Important / Unread messages
        try {
            String q = "is:unread OR is:important OR is:starred";
            Map<String, Object> params = Map.of("userId", "me", "q", q, "maxResults", 20);
            String paramsJson = objectMapper.writeValueAsString(params);
            String msgListJson = executeGwsCommand("gmail", "users", "messages", "list", "--params", paramsJson);

            if (msgListJson != null && !msgListJson.isBlank()) {
                JsonNode root = objectMapper.readTree(msgListJson);
                JsonNode msgs = root.get("messages");
                if (msgs != null && msgs.isArray()) {
                    for (JsonNode m : msgs) {
                        String id = m.path("id").asText();
                        // Skip messages already included via the drafts pass
                        if (seenIds.contains(id)) continue;
                        String threadId = m.path("threadId").asText();
                        EmailItem item = getEmailDetail(id, threadId);
                        if (item != null) {
                            list.add(item);
                            seenIds.add(id);
                        }
                    }
                }
            }
        } catch (Exception e) {
            logger.warn("[PersonalAssistantService] Failed to fetch important emails: {}", e.getMessage());
        }

        // Fallback demo data if no credentials / empty
        if (list.isEmpty()) {
            list.add(new EmailItem("msg-draft-1", "t-draft-1", "Personal Assistant (Draft)", "director@bourbonband.org", "Re: Louisville Regional Itinerary Updates", "Thank you for the update. We have confirmed the 3:45 PM rehearsal schedule.", "Draft", false, false, true, true, "draft-1", "Draft"));
            list.add(new EmailItem("msg-1", "t-1", "Director <director@bourbonband.org>", "me", "Louisville Regional Itinerary Updates", "Please review the updated call times for Saturday competition...", "9:15 AM", true, true, false, false, null, "Important"));
            list.add(new EmailItem("msg-2", "t-2", "Infinite Campus <portal@infinitecampus.org>", "me", "Parent Portal Account Notification", "Your account security verification was completed successfully.", "8:30 AM", false, true, false, false, null, "Important"));
        }
        return list;
    }

    /**
     * Retrieves all emails received or created today, including active Gmail drafts.
     *
     * @return list of {@link EmailItem} records
     */
    @Override
    public List<EmailItem> getTodayEmails() {
        List<EmailItem> list = new ArrayList<>();
        Set<String> seenIds = new HashSet<>();

        // Include drafts first so pending replies remain pinned at the top
        List<EmailItem> drafts = getDrafts();
        for (EmailItem d : drafts) {
            list.add(d);
            seenIds.add(d.id());
            if (d.draftId() != null) seenIds.add(d.draftId());
        }

        try {
            Map<String, Object> params = Map.of("userId", "me", "q", "newer_than:1d", "maxResults", 35);
            String paramsJson = objectMapper.writeValueAsString(params);
            String out = executeGwsCommand("gmail", "users", "messages", "list", "--params", paramsJson);

            if (out != null && !out.isBlank()) {
                JsonNode root = objectMapper.readTree(out);
                JsonNode msgs = root.get("messages");
                if (msgs != null && msgs.isArray()) {
                    for (JsonNode m : msgs) {
                        String id = m.path("id").asText();
                        // Deduplicate message IDs that belong to active drafts
                        if (seenIds.contains(id)) continue;
                        String threadId = m.path("threadId").asText();
                        EmailItem item = getEmailDetail(id, threadId);
                        if (item != null) {
                            list.add(item);
                            seenIds.add(id);
                        }
                    }
                }
            }
        } catch (Exception e) {
            logger.warn("[PersonalAssistantService] Failed to fetch today's emails: {}", e.getMessage());
        }

        // Fall back to important/demo emails when today's inbox query returns nothing
        if (list.isEmpty()) {
            return getImportantAndDraftEmails();
        }
        return list;
    }

    /**
     * Fetches detailed headers and snippet for a specific Gmail message ID.
     *
     * @param id       the Gmail message ID
     * @param threadId the Gmail thread ID
     * @return {@link EmailItem} record, or {@code null} if failed
     */
    private EmailItem getEmailDetail(String id, String threadId) {
        try {
            Map<String, String> p = Map.of("userId", "me", "id", id, "format", "metadata");
            String res = executeGwsCommand("gmail", "users", "messages", "get", "--params", objectMapper.writeValueAsString(p));
            if (res != null && !res.isBlank()) {
                JsonNode node = objectMapper.readTree(res);
                String snippet = node.path("snippet").asText("");
                JsonNode labels = node.path("labelIds");
                boolean unread = false;
                boolean important = false;
                boolean draft = false;
                String primaryLabel = "Inbox";

                // Derive boolean flags and highest-priority display label from Gmail labelIds
                if (labels != null && labels.isArray()) {
                    for (JsonNode l : labels) {
                        String text = l.asText();
                        if ("UNREAD".equalsIgnoreCase(text)) unread = true;
                        if ("IMPORTANT".equalsIgnoreCase(text) || "STARRED".equalsIgnoreCase(text)) {
                            important = true;
                            primaryLabel = "Important";
                        }
                        if ("DRAFT".equalsIgnoreCase(text)) {
                            draft = true;
                            primaryLabel = "Draft";
                        }
                    }
                }

                String from = "Unknown";
                String to = "me";
                String subject = "No Subject";
                String dateStr = "Today";

                JsonNode headers = node.path("payload").path("headers");
                if (headers != null && headers.isArray()) {
                    for (JsonNode h : headers) {
                        String name = h.path("name").asText("");
                        String val = h.path("value").asText("");
                        if ("From".equalsIgnoreCase(name)) from = val;
                        if ("To".equalsIgnoreCase(name)) to = val;
                        if ("Subject".equalsIgnoreCase(name)) subject = val;
                        if ("Date".equalsIgnoreCase(name)) dateStr = formatEmailDate(val);
                    }
                }

                return new EmailItem(id, threadId, from, to, subject, snippet, dateStr, unread, important, draft, false, draft ? id : null, primaryLabel);
            }
        } catch (Exception e) {
            logger.debug("[PersonalAssistantService] Detail parse error for message {}: {}", id, e.getMessage());
        }
        return null;
    }

    /**
     * Formats raw RFC email dates into human-friendly strings.
     *
     * @param rawDate raw RFC header date string
     * @return formatted date string
     */
    private String formatEmailDate(String rawDate) {
        if (rawDate == null || rawDate.isBlank()) return "Today";
        try {
            // Strip weekday prefix and trailing timezone offset from RFC 2822 headers (e.g. "Tue, 1 Oct 2026 09:15:00 -0400")
            if (rawDate.contains(",")) {
                String[] parts = rawDate.split(",");
                if (parts.length > 1) {
                    return parts[1].trim().split(" \\+")[0].split(" -")[0];
                }
            }
            return rawDate.length() > 16 ? rawDate.substring(0, 16) : rawDate;
        } catch (Exception e) {
            return "Today";
        }
    }

    /**
     * Marks an email as read or unread.
     *
     * @param messageId the Gmail message ID
     * @param unread    whether to mark unread (true) or read (false)
     * @return true if successfully modified
     */
    @Override
    public boolean markEmailReadUnread(String messageId, boolean unread) {
        try {
            Map<String, Object> body = new HashMap<>();
            if (unread) {
                body.put("addLabelIds", List.of("UNREAD"));
            } else {
                body.put("removeLabelIds", List.of("UNREAD"));
            }
            Map<String, String> p = Map.of("userId", "me", "id", messageId);
            String out = executeGwsCommand("gmail", "users", "messages", "modify",
                    "--params", objectMapper.writeValueAsString(p),
                    "--json", objectMapper.writeValueAsString(body));
            return out != null && !out.contains("error");
        } catch (Exception e) {
            logger.error("[PersonalAssistantService] Failed to modify email read status", e);
            return false;
        }
    }

    /**
     * Deletes or trashes a Gmail message.
     *
     * @param messageId the message ID
     * @return true if successfully trashed
     */
    @Override
    public boolean deleteEmail(String messageId) {
        try {
            Map<String, String> p = Map.of("userId", "me", "id", messageId);
            String out = executeGwsCommand("gmail", "users", "messages", "trash", "--params", objectMapper.writeValueAsString(p));
            return out != null && !out.contains("error");
        } catch (Exception e) {
            logger.error("[PersonalAssistantService] Failed to trash email", e);
            return false;
        }
    }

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
    @Override
    public String draftAiResponse(String messageId, String sender, String subject, String snippet) {
        String draftPrompt = """
                You are the Executive Personal Assistant (@Personal Assistant) for Jeff.
                Please draft a polite, highly professional, and context-aware email reply to the following incoming email:
                
                - From: %s
                - Subject: %s
                - Content / Snippet: %s
                
                Write only the clean, complete email body suitable for sending. Do not add metadata commentary.
                """.formatted(sender, subject, snippet);

        String generatedResponse = null;
        if (pluginContext != null) {
            try {
                // Isolate each draft request in a short-lived session ID so conversation memory stays clean
                String sessionId = "session-email-draft-" + UUID.randomUUID().toString().substring(0, 8);
                List<PluginChatTurn> turns = pluginContext.submitChatQuery(sessionId, draftPrompt, null, "Personal Assistant", null); generatedResponse = (turns != null && !turns.isEmpty()) ? turns.get(turns.size() - 1).text() : null;
            } catch (Exception e) {
                logger.warn("[PersonalAssistantService] AI draft generation error: {}", e.getMessage());
            }
        }

        // Fall back to a polite static template if the orchestrator is absent or failed
        if (generatedResponse == null || generatedResponse.isBlank()) {
            generatedResponse = "Hi " + sender.split("<")[0].trim() + ",\n\nThank you for your email regarding \"" + subject + "\".\n\nI have reviewed the details and will follow up with any additional information needed.\n\nBest regards,\nJeff";
        }

        // Store draft with "Draft" label in Gmail
        createDraft(sender, "Re: " + subject, generatedResponse);

        return generatedResponse;
    }

    /**
     * Creates and stores a draft message in Gmail labeled "Draft" using RFC 2822 formatting and Base64URL encoding.
     *
     * @param to      recipient email
     * @param subject subject line
     * @param body    body text
     * @return true if draft was saved in Gmail
     */
    @Override
    public boolean createDraft(String to, String subject, String body) {
        try {
            // Construct RFC 2822 plain-text payload and encode as unpadded Base64URL per Gmail API spec
            String rawMessage = "To: " + (to != null ? to : "") + "\r\n" +
                    "Subject: " + (subject != null ? subject : "") + "\r\n" +
                    "Content-Type: text/plain; charset=\"UTF-8\"\r\n\r\n" +
                    (body != null ? body : "");

            String base64Url = Base64.getUrlEncoder().withoutPadding().encodeToString(rawMessage.getBytes(StandardCharsets.UTF_8));
            Map<String, Object> draftObj = Map.of("message", Map.of("raw", base64Url));
            Map<String, String> params = Map.of("userId", "me");

            String out = executeGwsCommand("gmail", "users", "drafts", "create",
                    "--params", objectMapper.writeValueAsString(params),
                    "--json", objectMapper.writeValueAsString(draftObj));

            logger.info("[PersonalAssistantService] Created Gmail draft with 'Draft' label: {}", out);
            return out != null && !out.contains("error");
        } catch (Exception e) {
            logger.warn("[PersonalAssistantService] Error saving Gmail draft: {}", e.getMessage());
            return false;
        }
    }

    /**
     * Updates an existing draft stored in Gmail with updated recipient, subject, or body content.
     *
     * @param draftId the Gmail draft identifier
     * @param to      updated recipient email
     * @param subject updated subject line
     * @param body    updated body content
     * @return true if draft was successfully updated
     */
    @Override
    public boolean updateDraft(String draftId, String to, String subject, String body) {
        try {
            // Re-encode the full RFC 2822 message because Gmail drafts.update replaces the raw MIME payload
            String rawMessage = "To: " + (to != null ? to : "") + "\r\n" +
                    "Subject: " + (subject != null ? subject : "") + "\r\n" +
                    "Content-Type: text/plain; charset=\"UTF-8\"\r\n\r\n" +
                    (body != null ? body : "");

            String base64Url = Base64.getUrlEncoder().withoutPadding().encodeToString(rawMessage.getBytes(StandardCharsets.UTF_8));
            Map<String, Object> draftObj = Map.of("id", draftId, "message", Map.of("raw", base64Url));
            Map<String, String> params = Map.of("userId", "me", "id", draftId);

            String out = executeGwsCommand("gmail", "users", "drafts", "update",
                    "--params", objectMapper.writeValueAsString(params),
                    "--json", objectMapper.writeValueAsString(draftObj));

            logger.info("[PersonalAssistantService] Updated Gmail draft {}: {}", draftId, out);
            return out != null && !out.contains("error");
        } catch (Exception e) {
            logger.warn("[PersonalAssistantService] Error updating Gmail draft: {}", e.getMessage());
            return false;
        }
    }

    /**
     * Sends an existing draft directly from Gmail.
     *
     * @param draftId the Gmail draft identifier
     * @return true if successfully sent
     */
    @Override
    public boolean sendDraft(String draftId) {
        try {
            Map<String, String> params = Map.of("userId", "me");
            Map<String, Object> body = Map.of("id", draftId);

            String out = executeGwsCommand("gmail", "users", "drafts", "send",
                    "--params", objectMapper.writeValueAsString(params),
                    "--json", objectMapper.writeValueAsString(body));

            logger.info("[PersonalAssistantService] Sent Gmail draft {}: {}", draftId, out);
            return out != null && !out.contains("error");
        } catch (Exception e) {
            logger.error("[PersonalAssistantService] Failed to send Gmail draft", e);
            return false;
        }
    }

    /**
     * Directly sends a new email message via Gmail.
     *
     * @param to      recipient email address
     * @param subject subject line
     * @param body    body text
     * @return true if successfully dispatched
     */
    @Override
    public boolean sendEmail(String to, String subject, String body) {
        try {
            // Encode RFC 2822 message as Base64URL for Gmail messages.send
            String rawMessage = "To: " + (to != null ? to : "") + "\r\n" +
                    "Subject: " + (subject != null ? subject : "") + "\r\n" +
                    "Content-Type: text/plain; charset=\"UTF-8\"\r\n\r\n" +
                    (body != null ? body : "");

            String base64Url = Base64.getUrlEncoder().withoutPadding().encodeToString(rawMessage.getBytes(StandardCharsets.UTF_8));
            Map<String, Object> msgObj = Map.of("raw", base64Url);
            Map<String, String> params = Map.of("userId", "me");

            String out = executeGwsCommand("gmail", "users", "messages", "send",
                    "--params", objectMapper.writeValueAsString(params),
                    "--json", objectMapper.writeValueAsString(msgObj));

            logger.info("[PersonalAssistantService] Sent email to '{}': {}", to, out);
            return out != null && !out.contains("error");
        } catch (Exception e) {
            logger.error("[PersonalAssistantService] Failed to send email", e);
            return false;
        }
    }

    /**
     * Deletes or discards a draft message from Gmail.
     *
     * @param draftId the draft ID
     * @return true if successfully discarded
     */
    @Override
    public boolean deleteDraft(String draftId) {
        try {
            Map<String, String> p = Map.of("userId", "me", "id", draftId);
            String out = executeGwsCommand("gmail", "users", "drafts", "delete", "--params", objectMapper.writeValueAsString(p));
            return out != null && !out.contains("error");
        } catch (Exception e) {
            logger.error("[PersonalAssistantService] Failed to delete draft", e);
            return false;
        }
    }

    // =========================================================================
    // 3. GOOGLE TASKS OPERATIONS
    // =========================================================================

    /**
     * Retrieves all task lists / groups from Google Tasks.
     *
     * @return list of {@link TaskGroupItem} records
     */
    @Override
    public List<TaskGroupItem> getTaskLists() {
        List<TaskGroupItem> list = new ArrayList<>();
        try {
            String out = executeGwsCommand("tasks", "tasklists", "list");
            if (out != null && !out.isBlank()) {
                JsonNode root = objectMapper.readTree(out);
                JsonNode items = root.get("items");
                if (items != null && items.isArray()) {
                    for (JsonNode item : items) {
                        String id = item.path("id").asText();
                        String title = item.path("title").asText("My Tasks");
                        String updated = item.path("updated").asText("");
                        list.add(new TaskGroupItem(id, title, updated));
                    }
                }
            }
        } catch (Exception e) {
            logger.warn("[PersonalAssistantService] Failed to list task lists: {}", e.getMessage());
        }

        // Provide default task list fallback when gws is unconfigured or offline
        if (list.isEmpty()) {
            list.add(new TaskGroupItem("@default", "My Tasks", ""));
        }
        return list;
    }

    /**
     * Retrieves all tasks within a specific task list.
     *
     * @param taskListId the task list ID
     * @return list of {@link TaskItem} records
     */
    @Override
    public List<TaskItem> getTasks(String taskListId) {
        List<TaskItem> list = new ArrayList<>();
        try {
            String listId = (taskListId != null && !taskListId.isBlank()) ? taskListId : "@default";
            Map<String, String> p = Map.of("tasklist", listId);
            String out = executeGwsCommand("tasks", "tasks", "list", "--params", objectMapper.writeValueAsString(p));

            if (out != null && !out.isBlank()) {
                JsonNode root = objectMapper.readTree(out);
                JsonNode items = root.get("items");
                if (items != null && items.isArray()) {
                    for (JsonNode item : items) {
                        String id = item.path("id").asText();
                        String title = item.path("title").asText("Untitled Task");
                        String notes = item.path("notes").asText("");
                        String status = item.path("status").asText("needsAction");
                        String due = item.path("due").asText("");
                        boolean completed = "completed".equalsIgnoreCase(status);
                        list.add(new TaskItem(id, listId, title, notes, status, due, completed));
                    }
                }
            }
        } catch (Exception e) {
            logger.warn("[PersonalAssistantService] Failed to list tasks: {}", e.getMessage());
        }

        // Provide demo tasks when the remote task list is unreachable or empty
        if (list.isEmpty()) {
            list.add(new TaskItem("t1", taskListId, "Review Bands of America schedule & rehearsal times", "High School band practice at 3:45 PM", "needsAction", "2026-10-01", false));
            list.add(new TaskItem("t2", taskListId, "Coordinate Physical Therapy appointment logistics", "Scheduled at 4:00 PM", "needsAction", "2026-10-01", false));
            list.add(new TaskItem("t3", taskListId, "Prepare Q4 2026 technical objectives roadmap", "Consolidate Nadia architecture and staff directives", "completed", "2026-09-30", true));
        }
        return list;
    }

    /**
     * Creates a new task in Google Tasks.
     *
     * @param taskListId target task list ID
     * @param title      task title
     * @param notes      task description or notes
     * @param due        due date ISO string
     * @return true if created
     */
    @Override
    public boolean createTask(String taskListId, String title, String notes, String due) {
        try {
            String listId = (taskListId != null && !taskListId.isBlank()) ? taskListId : "@default";
            Map<String, Object> body = new HashMap<>();
            body.put("title", title);
            if (notes != null && !notes.isBlank()) body.put("notes", notes);
            if (due != null && !due.isBlank()) body.put("due", due);

            Map<String, String> p = Map.of("tasklist", listId);
            String out = executeGwsCommand("tasks", "tasks", "insert",
                    "--params", objectMapper.writeValueAsString(p),
                    "--json", objectMapper.writeValueAsString(body));
            return out != null && !out.contains("error");
        } catch (Exception e) {
            logger.error("[PersonalAssistantService] Failed to create task", e);
            return false;
        }
    }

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
    @Override
    public boolean updateTask(String taskListId, String taskId, String title, String notes, String status) {
        try {
            String listId = (taskListId != null && !taskListId.isBlank()) ? taskListId : "@default";
            Map<String, Object> body = new HashMap<>();
            body.put("id", taskId);
            if (title != null) body.put("title", title);
            if (notes != null) body.put("notes", notes);
            if (status != null) body.put("status", status);

            Map<String, String> p = Map.of("tasklist", listId, "task", taskId);
            String out = executeGwsCommand("tasks", "tasks", "update",
                    "--params", objectMapper.writeValueAsString(p),
                    "--json", objectMapper.writeValueAsString(body));
            return out != null && !out.contains("error");
        } catch (Exception e) {
            logger.error("[PersonalAssistantService] Failed to update task", e);
            return false;
        }
    }

    /**
     * Deletes a task from Google Tasks.
     *
     * @param taskListId task list ID
     * @param taskId     task ID
     * @return true if deleted
     */
    @Override
    public boolean deleteTask(String taskListId, String taskId) {
        try {
            String listId = (taskListId != null && !taskListId.isBlank()) ? taskListId : "@default";
            Map<String, String> p = Map.of("tasklist", listId, "task", taskId);
            String out = executeGwsCommand("tasks", "tasks", "delete", "--params", objectMapper.writeValueAsString(p));
            return out != null && !out.contains("error");
        } catch (Exception e) {
            logger.error("[PersonalAssistantService] Failed to delete task", e);
            return false;
        }
    }

    /**
     * Toggles task completion state.
     *
     * @param taskListId task list ID
     * @param taskId     task ID
     * @param completed  whether the task is completed
     * @return true if updated
     */
    @Override
    public boolean toggleTaskComplete(String taskListId, String taskId, boolean completed) {
        String status = completed ? "completed" : "needsAction";
        return updateTask(taskListId, taskId, null, null, status);
    }

    // =========================================================================
    // 4. TRACKED BLOG ARTICLES
    // =========================================================================

    /**
     * Retrieves recent articles from tracked blogs recorded in the Briefs system.
     *
     * @return list of {@link BlogArticleItem} records
     */
    @Override
    public List<BlogArticleItem> getTrackedBlogArticles() {
        List<BlogArticleItem> list = new ArrayList<>();
        try {
            // News briefs are populated by the blog-watcher plugin when installed
        } catch (Exception e) {
            logger.warn("[PersonalAssistantService] Failed to load blog briefs: {}", e.getMessage());
        }

        // Seed curated sample articles if no blog briefs have been ingested yet
        if (list.isEmpty()) {
            list.add(new BlogArticleItem(1L, "TypeSafe AI Releases Jev: Decision-Only Model That Emits Typed Probabilities", "InfoQ News", "https://www.infoq.com/news/2026/10/typesafe-ai-jev-released/", "Specialized decision model emitting typed probabilities rather than free-form text for high-assurance workflows.", LocalDateTime.now().minusHours(2)));
            list.add(new BlogArticleItem(2L, "A Bootiful Podcast: JReleaser Creator Andres Almiray on Modern Release Automation", "Spring.io Blog", "https://spring.io/blog/2026/10/01/a-bootiful-podcast-andres-almiray", "Explores automated release engineering and package distribution across Homebrew, SDKMAN!, and modern JVM tooling.", LocalDateTime.now().minusHours(4)));
        }
        return list;
    }

    /**
     * Triggers active blog monitoring scans across tracked publications.
     */
    @Override
    public void refreshBlogFeeds() {
        // Blog feed refreshes are handled by the blog-watcher plugin
    }

    // =========================================================================
    // 5. WEATHER FORECAST OPERATIONS
    // =========================================================================

    /**
     * Retrieves weather forecast data for the rest of today for a given location address.
     *
     * @param address the location name / address (defaults to Paris, KY)
     * @return {@link WeatherForecastData} record
     */
    @Override
    public WeatherForecastData getWeatherForecast(String address) {
        String loc = (address != null && !address.isBlank()) ? address : "Paris, KY";
        try {
            // Prefer the installed skill directory path, falling back to a workspace-relative script path
            File weatherScript = (pluginContext != null && pluginContext.getNadiaHomeDir() != null ? pluginContext.getNadiaHomeDir().resolve("skills").resolve("geo/weather/scripts/weather.py").toFile() : new File("skills/" + "geo/weather/scripts/weather.py"));
            String weatherPath = weatherScript.exists() ? weatherScript.getAbsolutePath() : "skills/geo/weather/scripts/weather.py";
            // Run python weather.py script with merged stderr so output is captured cleanly
            ProcessBuilder pb = new ProcessBuilder(
                    "python",
                    weatherPath,
                    "--address", loc,
                    "--days", "1"
            );
            pb.redirectErrorStream(true);
            Process proc = pb.start();

            StringBuilder sb = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line).append("\n");
                }
            }
            // Wait up to 10 seconds for geocoding and Open-Meteo API retrieval
            proc.waitFor(10, TimeUnit.SECONDS);

            String json = sb.toString().trim();
            if (json.startsWith("{")) {
                JsonNode root = objectMapper.readTree(json);
                String displayLoc = root.path("location").asText(loc);
                JsonNode curr = root.path("current");
                String curTemp = curr.path("temperature").asText("72°F");
                String precip = curr.path("precipitation").asText("0.0 in");
                String wind = curr.path("windspeed").asText("10 km/h");
                int code = curr.path("weathercode").asInt(0);

                List<HourlyForecastItem> hourly = new ArrayList<>();
                JsonNode hourlyArray = root.path("hourly");
                int currentHour = LocalTime.now().getHour();

                double maxTemp = -999;
                double minTemp = 999;

                if (hourlyArray != null && hourlyArray.isArray()) {
                    for (JsonNode h : hourlyArray) {
                        String timeStr = h.path("time").asText("");
                        String temp = h.path("temperature").asText("--°F");
                        String p = h.path("precipitation").asText("0.0 in");
                        int wCode = h.path("weathercode").asInt(0);

                        // Track daily high/low across all 24 hourly points before filtering past hours
                        try {
                            double val = Double.parseDouble(temp.replace("°F", "").replace("°C", "").trim());
                            if (val > maxTemp) maxTemp = val;
                            if (val < minTemp) minTemp = val;
                        } catch (Exception ignored) {}

                        // Parse hour component from ISO timestamp (e.g., "2026-10-01T14:00")
                        int hour = 0;
                        if (timeStr.contains("T")) {
                            String[] parts = timeStr.split("T")[1].split(":");
                            hour = Integer.parseInt(parts[0]);
                        }

                        // Filter only remaining hours of today
                        if (hour >= currentHour) {
                            String dispHour = LocalTime.of(hour, 0).format(TIME_FMT);
                            String cond = getWeatherConditionText(wCode);
                            String emoji = getWeatherConditionEmoji(wCode);
                            hourly.add(new HourlyForecastItem(timeStr, dispHour, temp, p, wCode, cond, emoji));
                        }
                    }
                }

                // Use default temperature bounds if no numeric hourly readings could be parsed
                String high = (maxTemp > -999) ? String.format("%.1f°F", maxTemp) : "85°F";
                String low = (minTemp < 999) ? String.format("%.1f°F", minTemp) : "60°F";

                return new WeatherForecastData(
                        displayLoc,
                        curTemp,
                        high,
                        low,
                        precip,
                        wind,
                        code,
                        getWeatherConditionText(code),
                        getWeatherConditionEmoji(code),
                        hourly
                );
            }
        } catch (Exception e) {
            logger.warn("[PersonalAssistantService] Weather script error: {}", e.getMessage());
        }

        // Fallback default forecast
        List<HourlyForecastItem> fallbackHourly = List.of(
                new HourlyForecastItem("14:00", "2:00 PM", "79.0°F", "0.0 in", 0, "Sunny", "☀️"),
                new HourlyForecastItem("16:00", "4:00 PM", "85.4°F", "0.0 in", 0, "Sunny", "☀️"),
                new HourlyForecastItem("18:00", "6:00 PM", "87.8°F", "0.0 in", 1, "Partly Cloudy", "⛅"),
                new HourlyForecastItem("20:00", "8:00 PM", "88.1°F", "0.0 in", 1, "Clear Evening", "🌙"),
                new HourlyForecastItem("22:00", "10:00 PM", "82.0°F", "0.0 in", 0, "Clear Night", "✨")
        );
        return new WeatherForecastData("Paris, Kentucky", "74.8°F", "88.1°F", "59.8°F", "0.0 in", "11.4 km/h", 0, "Clear Sky", "☀️", fallbackHourly);
    }

    /**
     * Maps a WMO weather interpretation code returned by Open-Meteo to a human-readable condition label.
     *
     * @param code the WMO weather code
     * @return concise condition description (defaults to {@code "Fair"} for unmapped codes)
     */
    private String getWeatherConditionText(int code) {
        return switch (code) {
            case 0 -> "Clear Sky";
            case 1, 2 -> "Partly Cloudy";
            case 3 -> "Overcast";
            case 45, 48 -> "Fog";
            case 51, 53, 55 -> "Drizzle";
            case 61, 63, 65 -> "Rain";
            case 71, 73, 75 -> "Snow";
            case 80, 81, 82 -> "Rain Showers";
            case 95, 96, 99 -> "Thunderstorm";
            default -> "Fair";
        };
    }

    /**
     * Maps a WMO weather interpretation code to a representative weather emoji for UI display.
     *
     * @param code the WMO weather code
     * @return weather emoji string (defaults to {@code "🌤️"} for unmapped codes)
     */
    private String getWeatherConditionEmoji(int code) {
        return switch (code) {
            case 0 -> "☀️";
            case 1, 2 -> "⛅";
            case 3 -> "☁️";
            case 45, 48 -> "🌫️";
            case 51, 53, 55, 61, 63, 65, 80, 81, 82 -> "🌧️";
            case 71, 73, 75 -> "❄️";
            case 95, 96, 99 -> "⛈️";
            default -> "🌤️";
        };
    }

    // =========================================================================
    // 6. LAYOUT & SETTING PERSISTENCE
    // =========================================================================

    /**
     * Reads a persisted system setting for the Personal Assistant view.
     *
     * @param key        the setting key
     * @param defaultVal fallback default value
     * @return persisted value or default
     */
    @Override
    public String getSavedSetting(String key, String defaultVal) {
        return (pluginContext != null) ? pluginContext.getProperty("pa." + key, defaultVal) : defaultVal;
    }

    /**
     * Persists a system setting for the Personal Assistant view.
     *
     * @param key the setting key
     * @param val the value to save
     */
    @Override
    public void saveSetting(String key, String val) {
        if (pluginContext != null) { pluginContext.setProperty("pa." + key, val); }
    }

    // =========================================================================
    // HELPER PROCESS EXECUTOR
    // =========================================================================

    /**
     * Locates the Google Workspace CLI ({@code gws}) executable across common per-user install locations,
     * falling back to {@code "gws"} on the system {@code PATH}.
     *
     * @return absolute path to the discovered {@code gws} binary, or {@code "gws"} if none found
     */
    private String resolveGwsBinary() {
        String userHome = System.getProperty("user.home");
        if (userHome != null) {
            // Check Windows and Unix home-directory binary locations first
            java.io.File dotGws = new java.io.File(userHome, ".gws\\gws.exe");
            if (dotGws.exists()) return dotGws.getAbsolutePath();
            java.io.File dotGwsUnix = new java.io.File(userHome, ".gws/gws");
            if (dotGwsUnix.exists()) return dotGwsUnix.getAbsolutePath();
        }
        String localAppData = System.getenv("LOCALAPPDATA");
        if (localAppData != null) {
            // Fall back to Windows LocalAppData install path before relying on PATH
            java.io.File appGws = new java.io.File(localAppData, "gws\\gws.exe");
            if (appGws.exists()) return appGws.getAbsolutePath();
        }
        return "gws";
    }

    /**
     * Executes a {@code gws} CLI subcommand with a 12-second timeout and extracts any JSON object or array
     * from its combined standard output and error stream.
     *
     * @param args CLI arguments passed after the {@code gws} executable
     * @return extracted JSON payload or trimmed CLI output, or {@code null} on timeout or execution failure
     */
    /**
     * Retrieves all active brief entries inserted by Nadia and specialist staff personas,
     * ordered newest first.
     *
     * @return list of {@link StaffBriefItem} records
     */
    @Override
    public List<StaffBriefItem> getStaffBriefEntries() {
        if (pluginContext == null) {
            return Collections.emptyList();
        }
        try {
            List<PluginBriefEntry> rawEntries = pluginContext.getBriefEntries("all");
            if (rawEntries == null || rawEntries.isEmpty()) {
                return Collections.emptyList();
            }
            List<StaffBriefItem> items = new ArrayList<>(rawEntries.size());
            for (PluginBriefEntry entry : rawEntries) {
                if (entry == null) {
                    continue;
                }
                items.add(new StaffBriefItem(
                        entry.id(),
                        entry.dateTime(),
                        entry.category() != null ? entry.category() : "general",
                        entry.text() != null ? entry.text() : "",
                        entry.staffName() != null && !entry.staffName().isBlank() ? entry.staffName() : "Staff",
                        entry.code()
                ));
            }
            return items;
        } catch (Exception e) {
            logger.warn("[PersonalAssistantService] Failed to load staff brief entries: {}", e.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * Dismisses and closes out a specific brief entry by its database ID.
     *
     * @param id unique database identifier of the brief entry
     * @return {@code true} if the brief entry was found and closed out
     */
    @Override
    public boolean dismissBriefEntry(long id) {
        if (pluginContext == null) {
            return false;
        }
        try {
            return pluginContext.deleteBrief(id);
        } catch (Exception e) {
            logger.warn("[PersonalAssistantService] Failed to dismiss brief entry {}: {}", id, e.getMessage());
            return false;
        }
    }

    /**
     * Clears and closes out all active brief entries from the persistent brief store.
     */
    @Override
    public void clearAllBriefEntries() {
        if (pluginContext == null) {
            return;
        }
        try {
            pluginContext.clearBriefs("all");
        } catch (Exception e) {
            logger.warn("[PersonalAssistantService] Failed to clear brief entries: {}", e.getMessage());
        }
    }

    /**
     * Registers a listener notified whenever brief entries change in the host store.
     *
     * @param listener callback invoked on brief store mutations
     * @return {@link AutoCloseable} handle to unregister the listener
     */
    @Override
    public AutoCloseable onBriefsChanged(Runnable listener) {
        if (pluginContext == null || listener == null) {
            return () -> {};
        }
        return pluginContext.registerBriefChangeListener(listener);
    }

    private String executeGwsCommand(String... args) {
        try {
            List<String> cmd = new ArrayList<>();
            cmd.add(resolveGwsBinary());
            boolean isWindows = System.getProperty("os.name", "").toLowerCase().contains("win");
            for (String arg : args) {
                // Escape embedded quotes in JSON/array args on Windows CreateProcess command-line passing
                if (isWindows && arg != null && (arg.startsWith("{") || arg.startsWith("[") || arg.contains("\""))) {
                    cmd.add(arg.replace("\"", "\\\""));
                } else {
                    cmd.add(arg);
                }
            }

            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);
            Process process = pb.start();

            StringBuilder stdout = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    // Strip noisy CLI preamble and validation/usage banners before extracting JSON
                    if (!line.startsWith("Using keyring") && !line.startsWith("error[validation]") && !line.startsWith("Usage:")) {
                        stdout.append(line).append("\n");
                    }
                }
            }
            // Enforce a 12-second guardrail so hung CLI subprocesses do not exhaust virtual/request threads
            boolean finished = process.waitFor(12, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                logger.warn("[PersonalAssistantService] Command timed out: {}", String.join(" ", args));
                return null;
            }
            String result = stdout.toString().trim();
            // Extract top-level JSON object boundaries when present around surrounding CLI log lines
            int jsonStart = result.indexOf('{');
            int jsonEnd = result.lastIndexOf('}');
            if (jsonStart != -1 && jsonEnd != -1 && jsonEnd > jsonStart) {
                return result.substring(jsonStart, jsonEnd + 1);
            }
            // Otherwise extract top-level JSON array boundaries if returned
            int arrStart = result.indexOf('[');
            int arrEnd = result.lastIndexOf(']');
            if (arrStart != -1 && arrEnd != -1 && arrEnd > arrStart) {
                return result.substring(arrStart, arrEnd + 1);
            }
            return result;
        } catch (Exception e) {
            logger.warn("[PersonalAssistantService] Command execution failed: {}", e.getMessage());
            return null;
        }
    }
}
