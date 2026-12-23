package com.nadia.plugin.ical.service;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.plugin.ical.model.IcsCalendar;
import com.nadia.plugin.ical.model.IcsEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * RFC 5545 iCalendar ({@code .ics} / {@code .ical}) parsing, serialization, recurrence expansion,
 * project-directory file resolution, and live file-change notification service.
 */
public final class IcsFileService {

    private static final Logger logger = LoggerFactory.getLogger(IcsFileService.class);

    private static final DateTimeFormatter ICS_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final DateTimeFormatter ICS_LOCAL_DATETIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss");
    private static final DateTimeFormatter ICS_UTC_DATETIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'");
    private static final Pattern DURATION_PATTERN = Pattern.compile(
            "^([+-])?P(?:(\\d+)W)?(?:(\\d+)D)?(?:T(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+)S)?)?$",
            Pattern.CASE_INSENSITIVE
    );

    private final NadiaPluginContext pluginContext;
    private final List<Consumer<File>> fileChangeListeners = new CopyOnWriteArrayList<>();

    public IcsFileService(NadiaPluginContext pluginContext) {
        this.pluginContext = pluginContext;
    }

    /**
     * Registers a listener invoked whenever an {@code .ics} file is created or modified via this service.
     */
    public AutoCloseable addFileChangeListener(Consumer<File> listener) {
        if (listener == null) {
            return () -> {};
        }
        fileChangeListeners.add(listener);
        return () -> fileChangeListeners.remove(listener);
    }

    private void notifyFileChanged(File file) {
        if (file == null) {
            return;
        }
        for (Consumer<File> listener : fileChangeListeners) {
            try {
                listener.accept(file);
            } catch (Exception e) {
                logger.debug("[IcsFileService] Listener error for {}: {}", file.getName(), e.getMessage());
            }
        }
    }

    /**
     * Creates a new empty valid {@code .ics} calendar file inside {@code parentDir}.
     */
    public File createCalendarFile(File parentDir, String requestedName) {
        if (parentDir == null) {
            throw new IllegalArgumentException("Target directory cannot be null.");
        }
        if (!parentDir.exists() && !parentDir.mkdirs()) {
            throw new IllegalStateException("Could not create directory: " + parentDir.getAbsolutePath());
        }
        String cleanName = sanitizeFileName(requestedName);
        String lower = cleanName.toLowerCase(Locale.ROOT);
        if (!lower.endsWith(".ics") && !lower.endsWith(".ical")) {
            cleanName = cleanName + ".ics";
        }
        File target = new File(parentDir, cleanName);
        if (!target.exists()) {
            IcsCalendar cal = new IcsCalendar();
            cal.setName(stripExtension(cleanName));
            try {
                saveCalendar(target, cal);
            } catch (IOException e) {
                throw new RuntimeException("Failed to write calendar file: " + e.getMessage(), e);
            }
        }
        return target;
    }

    /**
     * Resolves a user- or AI-supplied path to a local {@code .ics} file.
     * Relative paths resolve against the active project directory (when open) or Nadia's home directory.
     */
    public File resolveCalendarFile(String filePath) {
        if (filePath == null || filePath.isBlank()) {
            throw new IllegalArgumentException("Calendar file path must not be blank.");
        }
        String trimmed = filePath.trim();
        if (trimmed.startsWith("file:///")) {
            trimmed = trimmed.substring("file:///".length());
        } else if (trimmed.startsWith("file://")) {
            trimmed = trimmed.substring("file://".length());
        }
        if (trimmed.matches("^/[a-zA-Z]:.*")) {
            trimmed = trimmed.substring(1);
        }

        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (!lower.endsWith(".ics") && !lower.endsWith(".ical")) {
            trimmed = trimmed + ".ics";
        }

        File candidate = new File(trimmed);
        if (candidate.isAbsolute()) {
            return candidate;
        }

        if (pluginContext != null) {
            Optional<Path> activeProject = pluginContext.getActiveProjectDir();
            if (activeProject.isPresent()) {
                return activeProject.get().resolve(trimmed).normalize().toFile();
            }
            Path home = pluginContext.getNadiaHomeDir();
            if (home != null) {
                return home.resolve(trimmed).normalize().toFile();
            }
        }
        return candidate.getAbsoluteFile();
    }

    /**
     * Reads and parses an RFC 5545 {@code .ics} file from disk.
     */
    public IcsCalendar loadCalendar(File file) throws IOException {
        if (file == null || !file.exists()) {
            throw new IOException("Calendar file does not exist: " + (file != null ? file.getAbsolutePath() : "null"));
        }
        String content = Files.readString(file.toPath(), StandardCharsets.UTF_8);
        IcsCalendar calendar = parse(content);
        if ("Calendar".equals(calendar.getName())) {
            calendar.setName(stripExtension(file.getName()));
        }
        return calendar;
    }

    /**
     * Serializes and writes an {@link IcsCalendar} to disk as UTF-8 CRLF RFC 5545 iCalendar text
     * and notifies any open viewer listeners.
     */
    public void saveCalendar(File file, IcsCalendar calendar) throws IOException {
        if (file == null || calendar == null) {
            throw new IllegalArgumentException("File and calendar must not be null.");
        }
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        String serialized = serialize(calendar);
        Files.writeString(file.toPath(), serialized, StandardCharsets.UTF_8);
        notifyFileChanged(file);
    }

    /**
     * Adds an event to an existing (or newly created) {@code .ics} file and persists it.
     */
    public IcsEvent addEvent(File file, IcsEvent event) throws IOException {
        IcsCalendar cal = file.exists() ? loadCalendar(file) : new IcsCalendar();
        if (!file.exists()) {
            cal.setName(stripExtension(file.getName()));
        }
        cal.getEvents().add(event);
        saveCalendar(file, cal);
        return event;
    }

    /**
     * Updates an existing event matched by {@code uid}, or returns {@code false} if not found.
     */
    public boolean updateEvent(File file, IcsEvent updated) throws IOException {
        if (updated == null || updated.getUid() == null || !file.exists()) {
            return false;
        }
        IcsCalendar cal = loadCalendar(file);
        for (int i = 0; i < cal.getEvents().size(); i++) {
            if (updated.getUid().equalsIgnoreCase(cal.getEvents().get(i).getUid())) {
                cal.getEvents().set(i, updated);
                saveCalendar(file, cal);
                return true;
            }
        }
        return false;
    }

    /**
     * Removes an event by exact UID or (if {@code uid} is blank) by matching summary and optional start date.
     *
     * @return list of removed {@link IcsEvent}s
     */
    public List<IcsEvent> removeEvents(File file, String uid, String summaryMatch, LocalDate dateMatch) throws IOException {
        if (!file.exists()) {
            return List.of();
        }
        IcsCalendar cal = loadCalendar(file);
        List<IcsEvent> removed = new ArrayList<>();
        cal.getEvents().removeIf(ev -> {
            boolean matches = false;
            if (uid != null && !uid.isBlank()) {
                matches = uid.trim().equalsIgnoreCase(ev.getUid());
            } else if (summaryMatch != null && !summaryMatch.isBlank()) {
                boolean titleMatch = ev.getSummary() != null
                        && ev.getSummary().toLowerCase(Locale.ROOT).contains(summaryMatch.trim().toLowerCase(Locale.ROOT));
                boolean dayMatch = (dateMatch == null) || ev.occursOn(dateMatch);
                matches = titleMatch && dayMatch;
            }
            if (matches) {
                removed.add(ev);
            }
            return matches;
        });
        if (!removed.isEmpty()) {
            saveCalendar(file, cal);
        }
        return removed;
    }

    /**
     * Parses raw RFC 5545 text into an {@link IcsCalendar}.
     */
    public IcsCalendar parse(String rawText) {
        IcsCalendar calendar = new IcsCalendar();
        if (rawText == null || rawText.isBlank()) {
            return calendar;
        }

        List<String> unfoldedLines = unfoldLines(rawText);
        boolean inEvent = false;
        int nestedDepth = 0; // Skip VALARM or other nested sub-components inside VEVENT
        boolean inTimezone = false;

        IcsEvent current = null;
        Duration pendingDuration = null;

        for (String line : unfoldedLines) {
            if (line.isBlank()) {
                continue;
            }
            String upper = line.toUpperCase(Locale.ROOT);
            if ("BEGIN:VCALENDAR".equals(upper) || "END:VCALENDAR".equals(upper)) {
                continue;
            }
            if ("BEGIN:VTIMEZONE".equals(upper)) {
                inTimezone = true;
                continue;
            }
            if ("END:VTIMEZONE".equals(upper)) {
                inTimezone = false;
                continue;
            }
            if (inTimezone) {
                continue;
            }
            if ("BEGIN:VEVENT".equals(upper)) {
                inEvent = true;
                nestedDepth = 0;
                current = new IcsEvent();
                pendingDuration = null;
                continue;
            }
            if ("END:VEVENT".equals(upper)) {
                if (inEvent && current != null) {
                    finalizeParsedEvent(current, pendingDuration);
                    calendar.getEvents().add(current);
                }
                inEvent = false;
                current = null;
                pendingDuration = null;
                continue;
            }
            if (inEvent && upper.startsWith("BEGIN:")) {
                nestedDepth++;
                continue;
            }
            if (inEvent && upper.startsWith("END:")) {
                nestedDepth = Math.max(0, nestedDepth - 1);
                continue;
            }
            if (inEvent && nestedDepth > 0) {
                continue;
            }

            int colonIdx = line.indexOf(':');
            if (colonIdx <= 0) {
                continue;
            }
            String propAndParams = line.substring(0, colonIdx);
            String value = line.substring(colonIdx + 1);
            String[] parts = propAndParams.split(";");
            String propName = parts[0].trim().toUpperCase(Locale.ROOT);
            Map<String, String> params = new HashMap<>();
            for (int i = 1; i < parts.length; i++) {
                int eq = parts[i].indexOf('=');
                if (eq > 0) {
                    params.put(parts[i].substring(0, eq).trim().toUpperCase(Locale.ROOT),
                            parts[i].substring(eq + 1).trim().replace("\"", ""));
                }
            }

            if (!inEvent) {
                switch (propName) {
                    case "X-WR-CALNAME", "NAME" -> calendar.setName(unescapeText(value));
                    case "PRODID" -> calendar.setProdId(value.trim());
                    case "VERSION" -> calendar.setVersion(value.trim());
                    case "X-WR-TIMEZONE" -> calendar.setTimezone(value.trim());
                    default -> {
                        if (!"CALSCALE".equals(propName) && !"METHOD".equals(propName)) {
                            calendar.getPreservedHeaderLines().add(line);
                        }
                    }
                }
            } else if (current != null) {
                switch (propName) {
                    case "UID" -> current.setUid(value.trim());
                    case "SUMMARY" -> current.setSummary(unescapeText(value));
                    case "DESCRIPTION" -> current.setDescription(unescapeText(value));
                    case "LOCATION" -> current.setLocation(unescapeText(value));
                    case "STATUS" -> current.setStatus(value.trim());
                    case "CATEGORIES" -> current.setCategories(unescapeText(value));
                    case "RRULE" -> current.setRrule(value.trim());
                    case "COLOR", "X-APPLE-CALENDAR-COLOR" -> current.setColor(value.trim());
                    case "DTSTART" -> {
                        ParsedDateTime dt = parseIcsDateTime(value.trim(), params);
                        if (dt != null) {
                            current.setStart(dt.dateTime());
                            current.setAllDay(dt.allDay());
                        }
                    }
                    case "DTEND" -> {
                        ParsedDateTime dt = parseIcsDateTime(value.trim(), params);
                        if (dt != null) {
                            current.setEnd(dt.dateTime());
                        }
                    }
                    case "DURATION" -> pendingDuration = parseDuration(value.trim());
                    case "DTSTAMP", "CREATED", "LAST-MODIFIED", "SEQUENCE" -> {
                        // Regenerated cleanly on save
                    }
                    default -> current.addExtraLine(line);
                }
            }
        }

        calendar.getEvents().sort(Comparator.comparing(
                e -> e.getStart() != null ? e.getStart() : LocalDateTime.MIN));
        return calendar;
    }

    private void finalizeParsedEvent(IcsEvent ev, Duration pendingDuration) {
        if (ev.getStart() == null) {
            ev.setStart(LocalDate.now().atStartOfDay());
            ev.setAllDay(true);
        }
        if (ev.getEnd() == null) {
            if (pendingDuration != null) {
                ev.setEnd(ev.getStart().plus(pendingDuration));
            } else if (ev.isAllDay()) {
                ev.setEnd(ev.getStart().toLocalDate().plusDays(1).atStartOfDay());
            } else {
                ev.setEnd(ev.getStart().plusHours(1));
            }
        }
    }

    /**
     * Serializes an {@link IcsCalendar} into standard RFC 5545 text with 75-octet line folding.
     */
    public String serialize(IcsCalendar calendar) {
        StringBuilder sb = new StringBuilder();
        appendFolded(sb, "BEGIN:VCALENDAR");
        appendFolded(sb, "VERSION:" + calendar.getVersion());
        appendFolded(sb, "PRODID:" + calendar.getProdId());
        appendFolded(sb, "CALSCALE:GREGORIAN");
        if (calendar.getName() != null && !calendar.getName().isBlank()) {
            appendFolded(sb, "X-WR-CALNAME:" + escapeText(calendar.getName()));
        }
        if (calendar.getTimezone() != null && !calendar.getTimezone().isBlank()) {
            appendFolded(sb, "X-WR-TIMEZONE:" + calendar.getTimezone());
        }
        for (String extra : calendar.getPreservedHeaderLines()) {
            appendFolded(sb, extra);
        }

        String dtStamp = ICS_UTC_DATETIME.format(Instant.now().atOffset(ZoneOffset.UTC));
        for (IcsEvent ev : calendar.getEvents()) {
            appendFolded(sb, "BEGIN:VEVENT");
            appendFolded(sb, "UID:" + ev.getUid());
            appendFolded(sb, "DTSTAMP:" + dtStamp);
            if (ev.isAllDay()) {
                LocalDate s = ev.getStartDate();
                LocalDate e = ev.getEnd() != null ? ev.getEnd().toLocalDate() : s.plusDays(1);
                if (!e.isAfter(s)) {
                    e = s.plusDays(1);
                }
                appendFolded(sb, "DTSTART;VALUE=DATE:" + ICS_DATE.format(s));
                appendFolded(sb, "DTEND;VALUE=DATE:" + ICS_DATE.format(e));
            } else {
                LocalDateTime s = ev.getStart() != null ? ev.getStart() : LocalDateTime.now().withSecond(0).withNano(0);
                LocalDateTime e = (ev.getEnd() != null && !ev.getEnd().isBefore(s)) ? ev.getEnd() : s.plusHours(1);
                appendFolded(sb, "DTSTART:" + ICS_LOCAL_DATETIME.format(s));
                appendFolded(sb, "DTEND:" + ICS_LOCAL_DATETIME.format(e));
            }
            appendFolded(sb, "SUMMARY:" + escapeText(ev.getSummary()));
            if (!ev.getDescription().isBlank()) {
                appendFolded(sb, "DESCRIPTION:" + escapeText(ev.getDescription()));
            }
            if (!ev.getLocation().isBlank()) {
                appendFolded(sb, "LOCATION:" + escapeText(ev.getLocation()));
            }
            if (!ev.getStatus().isBlank()) {
                appendFolded(sb, "STATUS:" + ev.getStatus());
            }
            if (!ev.getCategories().isBlank()) {
                appendFolded(sb, "CATEGORIES:" + escapeText(ev.getCategories()));
            }
            if (!ev.getRrule().isBlank()) {
                appendFolded(sb, "RRULE:" + ev.getRrule());
            }
            if (!ev.getColor().isBlank()) {
                appendFolded(sb, "COLOR:" + ev.getColor());
            }
            for (String extra : ev.getExtraLines()) {
                appendFolded(sb, extra);
            }
            appendFolded(sb, "END:VEVENT");
        }
        appendFolded(sb, "END:VCALENDAR");
        return sb.toString();
    }

    /**
     * Expands all events (including basic {@code RRULE} recurrences) overlapping {@code [rangeStart, rangeEnd]}.
     */
    public List<IcsEvent> getOccurrencesInRange(IcsCalendar calendar, LocalDate rangeStart, LocalDate rangeEnd) {
        if (calendar == null || rangeStart == null || rangeEnd == null) {
            return List.of();
        }
        List<IcsEvent> out = new ArrayList<>();
        for (IcsEvent ev : calendar.getEvents()) {
            if (ev.getStart() == null) {
                continue;
            }
            if (ev.getRrule().isBlank()) {
                if (!ev.getInclusiveEndDate().isBefore(rangeStart) && !ev.getStartDate().isAfter(rangeEnd)) {
                    out.add(ev);
                }
            } else {
                out.addAll(expandRecurringEvent(ev, rangeStart, rangeEnd));
            }
        }
        out.sort(Comparator.comparing(IcsEvent::getStart)
                .thenComparing(IcsEvent::getSummary, String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    private List<IcsEvent> expandRecurringEvent(IcsEvent ev, LocalDate rangeStart, LocalDate rangeEnd) {
        Map<String, String> parts = new HashMap<>();
        for (String token : ev.getRrule().split(";")) {
            int eq = token.indexOf('=');
            if (eq > 0) {
                parts.put(token.substring(0, eq).trim().toUpperCase(Locale.ROOT),
                        token.substring(eq + 1).trim().toUpperCase(Locale.ROOT));
            }
        }
        String freq = parts.getOrDefault("FREQ", "");
        if (freq.isEmpty()) {
            return !ev.getInclusiveEndDate().isBefore(rangeStart) && !ev.getStartDate().isAfter(rangeEnd)
                    ? List.of(ev) : List.of();
        }

        int interval = 1;
        try {
            if (parts.containsKey("INTERVAL")) {
                interval = Math.max(1, Integer.parseInt(parts.get("INTERVAL")));
            }
        } catch (NumberFormatException ignored) {}

        int maxCount = Integer.MAX_VALUE;
        try {
            if (parts.containsKey("COUNT")) {
                maxCount = Math.max(1, Integer.parseInt(parts.get("COUNT")));
            }
        } catch (NumberFormatException ignored) {}

        LocalDate untilDate = rangeEnd;
        if (parts.containsKey("UNTIL")) {
            ParsedDateTime until = parseIcsDateTime(parts.get("UNTIL"), Map.of());
            if (until != null && until.dateTime().toLocalDate().isBefore(untilDate)) {
                untilDate = until.dateTime().toLocalDate();
            }
        }

        Set<DayOfWeek> byDays = parseByDay(parts.get("BYDAY"));
        Duration dur = Duration.between(ev.getStart(), ev.getEnd());
        if (dur.isNegative() || dur.isZero()) {
            dur = ev.isAllDay() ? Duration.ofDays(1) : Duration.ofHours(1);
        }

        List<IcsEvent> occurrences = new ArrayList<>();
        LocalDateTime cursor = ev.getStart();
        int generated = 0;
        int safetyCap = 2000;

        while (generated < maxCount && safetyCap-- > 0 && !cursor.toLocalDate().isAfter(untilDate)) {
            if ("WEEKLY".equals(freq) && !byDays.isEmpty()) {
                LocalDate weekStart = cursor.toLocalDate().with(DayOfWeek.MONDAY);
                for (int d = 0; d < 7 && generated < maxCount; d++) {
                    LocalDate candidateDate = weekStart.plusDays(d);
                    if (candidateDate.isBefore(ev.getStartDate()) || candidateDate.isAfter(untilDate)) {
                        continue;
                    }
                    if (byDays.contains(candidateDate.getDayOfWeek())) {
                        LocalDateTime occStart = LocalDateTime.of(candidateDate, ev.getStart().toLocalTime());
                        LocalDateTime occEnd = occStart.plus(dur);
                        IcsEvent occ = ev.withOccurrenceWindow(occStart, occEnd);
                        generated++;
                        if (!occ.getInclusiveEndDate().isBefore(rangeStart) && !occ.getStartDate().isAfter(rangeEnd)) {
                            occurrences.add(occ);
                        }
                    }
                }
                cursor = cursor.plusWeeks(interval);
            } else {
                LocalDateTime occEnd = cursor.plus(dur);
                IcsEvent occ = ev.withOccurrenceWindow(cursor, occEnd);
                generated++;
                if (!occ.getInclusiveEndDate().isBefore(rangeStart) && !occ.getStartDate().isAfter(rangeEnd)) {
                    occurrences.add(occ);
                }
                cursor = switch (freq) {
                    case "DAILY" -> cursor.plusDays(interval);
                    case "WEEKLY" -> cursor.plusWeeks(interval);
                    case "MONTHLY" -> cursor.plusMonths(interval);
                    case "YEARLY" -> cursor.plusYears(interval);
                    default -> untilDate.plusDays(1).atStartOfDay();
                };
            }
        }
        return occurrences;
    }

    private static Set<DayOfWeek> parseByDay(String byDay) {
        if (byDay == null || byDay.isBlank()) {
            return Set.of();
        }
        Set<DayOfWeek> days = new LinkedHashSet<>();
        for (String tok : byDay.split(",")) {
            String t = tok.replaceAll("[^A-Z]", "");
            switch (t) {
                case "MO" -> days.add(DayOfWeek.MONDAY);
                case "TU" -> days.add(DayOfWeek.TUESDAY);
                case "WE" -> days.add(DayOfWeek.WEDNESDAY);
                case "TH" -> days.add(DayOfWeek.THURSDAY);
                case "FR" -> days.add(DayOfWeek.FRIDAY);
                case "SA" -> days.add(DayOfWeek.SATURDAY);
                case "SU" -> days.add(DayOfWeek.SUNDAY);
                default -> {}
            }
        }
        return days;
    }

    private record ParsedDateTime(LocalDateTime dateTime, boolean allDay) {}

    private static ParsedDateTime parseIcsDateTime(String value, Map<String, String> params) {
        if (value == null || value.isBlank()) {
            return null;
        }
        boolean isDateOnly = "DATE".equalsIgnoreCase(params.get("VALUE")) || value.length() == 8;
        try {
            if (isDateOnly) {
                LocalDate d = LocalDate.parse(value.substring(0, 8), ICS_DATE);
                return new ParsedDateTime(d.atStartOfDay(), true);
            }
            if (value.endsWith("Z")) {
                LocalDateTime utc = LocalDateTime.parse(value, ICS_UTC_DATETIME);
                ZonedDateTime local = utc.atZone(ZoneOffset.UTC).withZoneSameInstant(ZoneId.systemDefault());
                return new ParsedDateTime(local.toLocalDateTime(), false);
            }
            LocalDateTime dt = LocalDateTime.parse(value, ICS_LOCAL_DATETIME);
            String tzid = params.get("TZID");
            if (tzid != null && !tzid.isBlank()) {
                try {
                    ZoneId sourceZone = ZoneId.of(tzid);
                    return new ParsedDateTime(dt.atZone(sourceZone).withZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime(), false);
                } catch (Exception ignored) {
                    // Use floating local time if TZID is non-IANA (e.g., Windows timezone name)
                }
            }
            return new ParsedDateTime(dt, false);
        } catch (DateTimeParseException e) {
            logger.debug("[IcsFileService] Unable to parse iCal date/time '{}': {}", value, e.getMessage());
            return null;
        }
    }

    private static Duration parseDuration(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        Matcher m = DURATION_PATTERN.matcher(raw.trim());
        if (!m.matches()) {
            return null;
        }
        long weeks = m.group(2) != null ? Long.parseLong(m.group(2)) : 0;
        long days = m.group(3) != null ? Long.parseLong(m.group(3)) : 0;
        long hours = m.group(4) != null ? Long.parseLong(m.group(4)) : 0;
        long mins = m.group(5) != null ? Long.parseLong(m.group(5)) : 0;
        long secs = m.group(6) != null ? Long.parseLong(m.group(6)) : 0;
        Duration d = Duration.ofDays(weeks * 7 + days).plusHours(hours).plusMinutes(mins).plusSeconds(secs);
        return "-".equals(m.group(1)) ? d.negated() : d;
    }

    private static List<String> unfoldLines(String rawText) {
        String normalized = rawText.replace("\r\n", "\n").replace('\r', '\n');
        String[] rawLines = normalized.split("\n", -1);
        List<String> unfolded = new ArrayList<>(rawLines.length);
        for (String line : rawLines) {
            if (!line.isEmpty() && (line.charAt(0) == ' ' || line.charAt(0) == '\t') && !unfolded.isEmpty()) {
                int last = unfolded.size() - 1;
                unfolded.set(last, unfolded.get(last) + line.substring(1));
            } else {
                unfolded.add(line);
            }
        }
        return unfolded;
    }

    private static void appendFolded(StringBuilder sb, String line) {
        if (line == null) {
            return;
        }
        int maxLen = 73;
        if (line.length() <= maxLen) {
            sb.append(line).append("\r\n");
            return;
        }
        sb.append(line, 0, maxLen).append("\r\n");
        int idx = maxLen;
        while (idx < line.length()) {
            int end = Math.min(line.length(), idx + maxLen - 1);
            sb.append(' ').append(line, idx, end).append("\r\n");
            idx = end;
        }
    }

    private static String escapeText(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("\\", "\\\\")
                .replace("\r\n", "\\n")
                .replace("\n", "\\n")
                .replace("\r", "\\n")
                .replace(",", "\\,")
                .replace(";", "\\;");
    }

    private static String unescapeText(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\\' && i + 1 < text.length()) {
                char next = text.charAt(++i);
                switch (next) {
                    case 'n', 'N' -> out.append('\n');
                    case ',', ';', '\\' -> out.append(next);
                    default -> out.append('\\').append(next);
                }
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    private static String sanitizeFileName(String raw) {
        String s = (raw == null || raw.isBlank()) ? "Schedule" : raw.trim();
        s = s.replaceAll("[\\\\/:*?\"<>|]", "_");
        return s.isBlank() ? "Schedule" : s;
    }

    private static String stripExtension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot > 0 ? fileName.substring(0, dot) : fileName;
    }
}
