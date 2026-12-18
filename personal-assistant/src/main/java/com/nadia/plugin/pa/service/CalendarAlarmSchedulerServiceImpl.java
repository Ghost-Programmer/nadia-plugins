package com.nadia.plugin.pa.service;

import com.nadia.app.plugin.api.NadiaPluginContext;

import com.nadia.plugin.pa.PluginProcessUtils;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Service managing proactive, dynamic pre-meeting alarm scheduling for Google Calendar events.
 * <p>
 * Eliminates the need for continuous background hourly calendar polling by performing an
 * asynchronous startup sync and a daily synchronization at 6:00 AM (or on demand), parsing
 * scheduled meetings for the day, and registering precise one-shot execution alarms with
 * {@link PromptSchedulerService} 10 minutes prior to each meeting start time.
 * </p>
 * <p>
 * Thread-safety &amp; invariants: alarm registrations are deduplicated per day, title, and start
 * instant via a {@link ConcurrentHashMap}-backed set so repeated refreshes never schedule
 * duplicate reminders.
 * </p>
 */
public class CalendarAlarmSchedulerServiceImpl implements CalendarAlarmSchedulerService {

    /** SLF4J logger for calendar alarm synchronization diagnostics. */
    private static final Logger logger = LoggerFactory.getLogger(CalendarAlarmSchedulerService.class);

    /** Regex matching 12-hour or 24-hour clock times (with optional AM/PM) in plain-text agenda lines. */
    private static final Pattern TIME_PATTERN = Pattern.compile("(\\d{1,2}):(\\d{2})\\s*(AM|PM|am|pm)?");

    /** Regex matching ISO-8601 timestamps with optional fractional seconds and UTC/offset designators. */
    private static final Pattern ISO_PATTERN = Pattern.compile("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(?:\\.\\d+)?(?:Z|[+-]\\d{2}:\\d{2})?");

    /** Scheduler service used to register one-off pre-meeting prompt reminders. */
    private final NadiaPluginContext pluginContext;
    private final java.util.concurrent.ScheduledExecutorService alarmExecutor = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> { Thread t = new Thread(r, "pa-calendar-alarm"); t.setDaemon(true); return t; });

    /** Jackson mapper used to deserialize JSON payloads returned by the {@code gws} CLI. */
    private final ObjectMapper objectMapper;

    /** Thread-safe set of composite alarm keys ({@code date::title::startTime}) preventing duplicate schedules. */
    private final Set<String> scheduledAlarmKeys = Collections.newSetFromMap(new ConcurrentHashMap<>());

    /**
     * Constructs a new {@code CalendarAlarmSchedulerService} with the prompt scheduler and optional object mapper.
     *
     * @param promptSchedulerService the prompt scheduling service for registering one-off alarms
     * @param objectMapper          the JSON object mapper for parsing structured agenda payloads (optional)
     */
    public CalendarAlarmSchedulerServiceImpl(NadiaPluginContext pluginContext, GoogleDriveService driveService) {
        this.pluginContext = pluginContext;
        this.objectMapper = new ObjectMapper();
    }
    public void stop() { alarmExecutor.shutdownNow(); }

    /**
     * Initializes the service and asynchronously calculates today's meeting alarms on application startup.
     * Runs on a dedicated virtual thread after a brief startup delay so application boot is not blocked.
     */
    @Override
        public void init() {
        Thread.ofVirtual().name("calendar-initial-alarm-sync").start(() -> {
            try {
                // Short pause to allow system boot before invoking external gws CLI
                Thread.sleep(3000);
                refreshTodayAlarms();
            } catch (Exception e) {
                // Non-fatal on startup; daily cron or manual refresh can retry later
                logger.debug("[CalendarAlarmSchedulerService] Initial alarm sync note: {}", e.getMessage());
            }
        });
    }

    /**
     * Daily scheduled task running at 6:00 AM to calculate and register meeting alarms for the new day.
     */
    @Override
        public void scheduleDailyMeetingAlarms() {
        logger.info("[CalendarAlarmSchedulerService] Running daily 6:00 AM meeting alarm calculation...");
        refreshTodayAlarms();
    }

    /**
     * Synchronizes today's calendar agenda using the {@code gws} CLI and registers 10-minute pre-meeting alarms.
     *
     * @return number of new meeting alarms scheduled during this synchronization pass
     */
    @Override
    public int refreshTodayAlarms() {
        // Guard against incomplete test or optional dependency wiring
        if (pluginContext == null) {
            logger.warn("[CalendarAlarmSchedulerService] PromptSchedulerService is null. Cannot schedule meeting alarms.");
            return 0;
        }

        int scheduledCount = 0;
        LocalDate today = LocalDate.now();
        logger.info("[CalendarAlarmSchedulerService] Synchronizing calendar agenda for {}...", today);

        try {
            String agendaOutput = executeGwsCalendarAgenda();
            if (agendaOutput == null || agendaOutput.isBlank()) {
                logger.info("[CalendarAlarmSchedulerService] No calendar events or agenda returned for today.");
                return 0;
            }

            List<MeetingEvent> events = parseAgendaEvents(agendaOutput, today);
            for (MeetingEvent event : events) {
                if (event != null && event.startTime() != null) {
                    Instant alarmTime = event.startTime().minusSeconds(600); // 10 minutes prior
                    Instant now = Instant.now();

                    // Only schedule future alarms; skip meetings whose 10-minute lead window has already passed
                    if (alarmTime.isAfter(now)) {
                        String alarmKey = today + "::" + event.title() + "::" + event.startTime();
                        // Deduplicate across repeated refreshes on the same day
                        if (scheduledAlarmKeys.add(alarmKey)) {
                            String prompt = String.format("""
                                    ## UPCOMING CALENDAR MEETING REMINDER (STARTING IN 10 MINUTES)

                                    You have a scheduled calendar event starting shortly:
                                    - **Meeting Title**: %s
                                    - **Start Time**: %s

                                    ### Action Plan:
                                    1. Retrieve meeting context and participants.
                                    2. Prepare meeting briefing notes and pending action items.
                                    3. Summarize the agenda for immediate review.
                                    """, event.title(), event.displayTime());

                            long delaySec = Math.max(1, java.time.Duration.between(java.time.Instant.now(), alarmTime).getSeconds()); alarmExecutor.schedule(() -> { if (pluginContext != null) { pluginContext.publishEvent("calendar", "meeting_alarm", event.title(), prompt); } }, delaySec, java.util.concurrent.TimeUnit.SECONDS);

                            scheduledCount++;
                            logger.info("[CalendarAlarmSchedulerService] Scheduled proactive meeting alarm for '{}' at {} (Event start: {})",
                                    event.title(), alarmTime, event.displayTime());
                        }
                    }
                }
            }

            logger.info("[CalendarAlarmSchedulerService] Calendar alarm sync complete. {} new alarm(s) scheduled for today.", scheduledCount);
        } catch (Exception e) {
            logger.warn("[CalendarAlarmSchedulerService] Error during calendar alarm synchronization: {}", e.getMessage());
        }

        return scheduledCount;
    }

    /**
     * Executes the {@code gws calendar +agenda --today --format json} command to fetch today's events.
     *
     * @return raw combined stdout/stderr string from the command, or {@code null} on timeout or execution error
     */
    private String executeGwsCalendarAgenda() {
        try {
            ProcessBuilder pb = new ProcessBuilder("gws", "calendar", "+agenda", "--today", "--format", "json");
            // Merge stderr with stdout so CLI diagnostic/keyring messages are captured and drained safely
            pb.redirectErrorStream(true);
            Process process = pb.start();

            // Enforce a 20-second timeout and destroy hung child processes if exceeded
            PluginProcessUtils.ProcessResult procResult =
                    PluginProcessUtils.awaitProcessOutput(
                            process, 20, java.util.concurrent.TimeUnit.SECONDS, true);
            if (!procResult.finished()) {
                logger.warn("[CalendarAlarmSchedulerService] 'gws' calendar CLI timed out after 20 seconds.");
                return null;
            }
            return procResult.output();
        } catch (Exception e) {
            logger.debug("[CalendarAlarmSchedulerService] Could not execute 'gws' calendar CLI: {}", e.getMessage());
            return null;
        }
    }

    /**
     * Parses agenda output (either structured JSON payload or tabular text) into a list of {@link MeetingEvent}s.
     *
     * @param agendaOutput the raw output string from {@code gws calendar +agenda}
     * @param today        the current local date
     * @return list of parsed {@link MeetingEvent} objects
     */
    @Override
    public List<MeetingEvent> parseAgendaEvents(String agendaOutput, LocalDate today) {
        List<MeetingEvent> events = new ArrayList<>();
        if (agendaOutput == null || agendaOutput.isBlank()) return events;

        // 1. Try parsing as JSON first (skipping any leading CLI preamble before the root object)
        int jsonStart = agendaOutput.indexOf('{');
        if (jsonStart != -1) {
            try {
                String jsonSub = agendaOutput.substring(jsonStart).trim();
                JsonNode root = objectMapper.readTree(jsonSub);
                JsonNode eventsNode = root.path("events");
                if (eventsNode.isArray()) {
                    for (JsonNode node : eventsNode) {
                        String summary = node.path("summary").asText("").trim();
                        String startStr = node.path("start").asText("").trim();
                        if (summary.isEmpty() || startStr.isEmpty()) continue;

                        try {
                            Instant startTime;
                            // Timed events include 'T' with offset; all-day events contain only a date
                            if (startStr.contains("T")) {
                                startTime = OffsetDateTime.parse(startStr).toInstant();
                            } else {
                                startTime = LocalDate.parse(startStr).atStartOfDay(ZoneId.systemDefault()).toInstant();
                            }
                            String displayTime = startTime.atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("hh:mm a"));
                            events.add(new MeetingEvent(summary, startTime, displayTime));
                        } catch (Exception e) {
                            logger.debug("[CalendarAlarmSchedulerService] Could not parse event start timestamp '{}': {}", startStr, e.getMessage());
                        }
                    }
                    // Return early when JSON yielded events; otherwise allow fallback text parsing
                    if (!events.isEmpty()) {
                        return events;
                    }
                }
            } catch (Exception e) {
                logger.debug("[CalendarAlarmSchedulerService] Failed to parse JSON agenda output, falling back to text parsing: {}", e.getMessage());
            }
        }

        // 2. Fallback to line-by-line tabular parsing
        String[] lines = agendaOutput.split("\r?\n");
        for (String rawLine : lines) {
            String line = rawLine.trim();
            // Skip blank lines, decorative table borders, column headers, and keyring status notices
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("=") || line.startsWith("---")
                    || line.startsWith("calendar") || line.startsWith("Using keyring")) {
                continue;
            }
            MeetingEvent event = parseAgendaLine(line, today);
            if (event != null && event.startTime() != null) {
                events.add(event);
            }
        }
        return events;
    }

    /**
     * Parses a single line of agenda output into a {@link MeetingEvent}.
     *
     * @param line  the raw agenda text line
     * @param today the current local date
     * @return populated {@link MeetingEvent} or {@code null} if unparseable
     */
    @Override
    public MeetingEvent parseAgendaLine(String line, LocalDate today) {
        if (line == null || line.isBlank()) return null;

        // Check for ISO-8601 timestamps first (resolves UTC 'Z' offsets and multi-column ordering)
        List<String> isoMatches = new ArrayList<>();
        Matcher isoMatcher = ISO_PATTERN.matcher(line);
        while (isoMatcher.find()) {
            isoMatches.add(isoMatcher.group());
        }

        if (!isoMatches.isEmpty()) {
            try {
                // In gws agenda tables, columns are: calendar, end, [location], start, summary.
                // When 2 or more ISO timestamps exist, the second is the START timestamp.
                String startIso = (isoMatches.size() >= 2) ? isoMatches.get(1) : isoMatches.get(0);
                Instant startTime = OffsetDateTime.parse(startIso).toInstant();
                String display = startTime.atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("hh:mm a"));

                // Extract trailing summary text after the start timestamp, stripping table/bullet delimiters
                int lastIsoIndex = line.lastIndexOf(startIso);
                String title = line.substring(lastIsoIndex + startIso.length()).replaceAll("^[-*•\\s|]+", "").trim();
                if (title.isEmpty()) title = "Calendar Meeting";

                return new MeetingEvent(title, startTime, display);
            } catch (Exception e) {
                logger.debug("[CalendarAlarmSchedulerService] ISO parse fallback note: {}", e.getMessage());
            }
        }

        // Fallback to plain clock-time extraction (e.g. "09:30 AM Standup")
        Matcher matcher = TIME_PATTERN.matcher(line);
        if (matcher.find()) {
            int hour = Integer.parseInt(matcher.group(1));
            int minute = Integer.parseInt(matcher.group(2));
            String ampm = matcher.group(3);

            // Normalize 12-hour AM/PM clock values into 24-hour LocalTime range
            if (ampm != null) {
                if ("pm".equalsIgnoreCase(ampm) && hour < 12) {
                    hour += 12;
                } else if ("am".equalsIgnoreCase(ampm) && hour == 12) {
                    hour = 0;
                }
            }

            try {
                LocalTime localTime = LocalTime.of(hour, minute);
                ZonedDateTime zdt = ZonedDateTime.of(today, localTime, ZoneId.systemDefault());
                String title = line.replaceAll("(?i)\\b\\d{1,2}:\\d{2}\\s*(am|pm)?\\b", "").replaceAll("^[-*•\\s|]+", "").trim();
                if (title.isEmpty()) title = "Calendar Meeting";
                String display = localTime.format(DateTimeFormatter.ofPattern("hh:mm a"));
                return new MeetingEvent(title, zdt.toInstant(), display);
            } catch (Exception ignored) {
                // Ignore lines with out-of-range hour/minute numbers that are not valid wall-clock times
            }
        }

        return null;
    }

    /**
     * Returns an unmodifiable set of all scheduled alarm keys for today.
     *
     * @return set of scheduled alarm keys
     */
    @Override
    public Set<String> getScheduledAlarmKeys() {
        return Collections.unmodifiableSet(scheduledAlarmKeys);
    }
}
