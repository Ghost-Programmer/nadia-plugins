package com.nadia.plugin.pa.service;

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
 * Eliminates the need for continuous background hourly calendar polling by performing a single
 * daily synchronization at 6:00 AM (or on demand), parsing scheduled meetings for the day, and
 * registering precise one-shot execution alarms with {@link PromptSchedulerService} 10 minutes
 * prior to each meeting start time.
 * </p>
 */
public interface CalendarAlarmSchedulerService {

    /**
     * DTO record representing a parsed calendar event.
     *
     * @param title       event title or summary
     * @param startTime   instant of event start
     * @param displayTime formatted time string
     */
    public record MeetingEvent(String title, Instant startTime, String displayTime) {}

    /**
     * Initializes the service and calculates today's meeting alarms on application startup.
     */
    void init();

    /**
     * Daily scheduled task running at 6:00 AM to calculate and register meeting alarms for the new day.
     */
    void scheduleDailyMeetingAlarms();

    /**
     * Synchronizes today's calendar agenda using the {@code gws} CLI and registers 10-minute pre-meeting alarms.
     *
     * @return number of new meeting alarms scheduled
     */
    int refreshTodayAlarms();

    /**
     * Parses agenda output (either structured JSON payload or tabular text) into a list of {@link MeetingEvent}s.
     *
     * @param agendaOutput the raw output string from {@code gws calendar +agenda}
     * @param today        the current local date
     * @return list of parsed {@link MeetingEvent} objects
     */
    List<MeetingEvent> parseAgendaEvents(String agendaOutput, LocalDate today);

    /**
     * Parses a single line of agenda output into a {@link MeetingEvent}.
     *
     * @param line  the raw agenda text line
     * @param today the current local date
     * @return populated {@link MeetingEvent} or {@code null} if unparseable
     */
    MeetingEvent parseAgendaLine(String line, LocalDate today);

    /**
     * Returns an unmodifiable set of all scheduled alarm keys for today.
     *
     * @return set of scheduled alarm keys
     */
    Set<String> getScheduledAlarmKeys();
}
