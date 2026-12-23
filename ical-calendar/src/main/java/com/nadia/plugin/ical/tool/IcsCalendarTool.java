package com.nadia.plugin.ical.tool;

import com.nadia.app.annotation.NadiaTool;
import com.nadia.app.annotation.NadiaToolParam;
import com.nadia.app.annotation.ToolRiskLevel;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaToolExtension;
import com.nadia.plugin.ical.IcsCalendarPlugin;
import com.nadia.plugin.ical.model.IcsCalendar;
import com.nadia.plugin.ical.model.IcsEvent;
import com.nadia.plugin.ical.service.IcsFileService;
import org.pf4j.Extension;

import java.io.File;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * AI tools enabling Nadia and specialist staff personas to create, inspect, add events to,
 * remove events from, and open iCalendar ({@code .ics} / {@code .ical}) files in project directories.
 */
@Extension
public final class IcsCalendarTool implements NadiaToolExtension {

    private final IcsFileService fileService;
    private final NadiaPluginContext pluginContext;

    public IcsCalendarTool() {
        this.pluginContext = IcsCalendarPlugin.getCurrentPluginContext();
        this.fileService = IcsCalendarPlugin.getOrCreateFileService(this.pluginContext);
    }

    public IcsCalendarTool(IcsFileService fileService, NadiaPluginContext pluginContext) {
        this.fileService = fileService;
        this.pluginContext = pluginContext;
    }

    private IcsFileService resolveService() {
        if (fileService != null) {
            return fileService;
        }
        return IcsCalendarPlugin.getOrCreateFileService(resolveContext());
    }

    private NadiaPluginContext resolveContext() {
        return pluginContext != null ? pluginContext : IcsCalendarPlugin.getCurrentPluginContext();
    }

    @NadiaTool(
            name = "createIcsCalendarFile",
            description = "Creates a new iCalendar (.ics) file in the active project directory (or specified path) and opens it in Nadia's Calendar view.",
            riskLevel = ToolRiskLevel.LOCAL_MUTATION
    )
    public String createIcsCalendarFile(
            @NadiaToolParam(description = "Relative filename (e.g., 'project-schedule.ics' or 'docs/milestones.ics') or absolute path") String filePath,
            @NadiaToolParam(description = "Optional display name for the calendar", required = false) String calendarName) {
        try {
            IcsFileService svc = resolveService();
            File target = svc.resolveCalendarFile(filePath);
            IcsCalendar cal = new IcsCalendar();
            if (calendarName != null && !calendarName.isBlank()) {
                cal.setName(calendarName.trim());
            } else {
                String n = target.getName();
                int dot = n.lastIndexOf('.');
                cal.setName(dot > 0 ? n.substring(0, dot) : n);
            }
            svc.saveCalendar(target, cal);
            NadiaPluginContext ctx = resolveContext();
            if (ctx != null) {
                ctx.openFile(target);
            }
            return "Created iCalendar file: " + target.getAbsolutePath();
        } catch (Exception e) {
            return "Error creating iCalendar file: " + e.getMessage();
        }
    }

    @NadiaTool(
            name = "listIcsCalendarEvents",
            description = "Lists events stored in an iCalendar (.ics) file, optionally filtered to a date range (expanding recurring events).",
            riskLevel = ToolRiskLevel.READ_ONLY
    )
    public String listIcsCalendarEvents(
            @NadiaToolParam(description = "Relative path inside the active project or absolute path to the .ics file") String filePath,
            @NadiaToolParam(description = "Optional range start date (YYYY-MM-DD)", required = false) String startDate,
            @NadiaToolParam(description = "Optional range end date (YYYY-MM-DD)", required = false) String endDate) {
        try {
            IcsFileService svc = resolveService();
            File target = svc.resolveCalendarFile(filePath);
            if (!target.exists()) {
                return "Calendar file not found: " + target.getAbsolutePath();
            }
            IcsCalendar cal = svc.loadCalendar(target);
            List<IcsEvent> events;
            if (startDate != null && !startDate.isBlank() && endDate != null && !endDate.isBlank()) {
                LocalDate s = LocalDate.parse(startDate.trim());
                LocalDate e = LocalDate.parse(endDate.trim());
                events = svc.getOccurrencesInRange(cal, s, e);
            } else {
                events = cal.getEvents();
            }
            if (events.isEmpty()) {
                return "No events found in " + target.getName() + ".";
            }
            StringBuilder sb = new StringBuilder();
            sb.append("Calendar: ").append(cal.getName()).append(" (").append(target.getAbsolutePath()).append(")\n");
            sb.append("Total events: ").append(events.size()).append("\n\n");
            for (IcsEvent ev : events) {
                sb.append("- **").append(ev.getSummary()).append("**");
                sb.append(" | UID: `").append(ev.getUid()).append("`");
                if (ev.isAllDay()) {
                    sb.append(" | All-Day: ").append(ev.getStartDate());
                    if (!ev.getInclusiveEndDate().equals(ev.getStartDate())) {
                        sb.append(" to ").append(ev.getInclusiveEndDate());
                    }
                } else {
                    sb.append(" | ").append(ev.getStart()).append(" to ").append(ev.getEnd());
                }
                if (!ev.getLocation().isBlank()) {
                    sb.append(" | Location: ").append(ev.getLocation());
                }
                if (!ev.getRrule().isBlank()) {
                    sb.append(" | RRULE: ").append(ev.getRrule());
                }
                if (!ev.getDescription().isBlank()) {
                    sb.append("\n  ").append(ev.getDescription());
                }
                sb.append("\n");
            }
            return sb.toString();
        } catch (Exception e) {
            return "Error listing calendar events: " + e.getMessage();
        }
    }

    @NadiaTool(
            name = "addIcsCalendarEvent",
            description = "Adds a new event to an iCalendar (.ics) file (creating the file if needed) and refreshes any open Calendar view.",
            riskLevel = ToolRiskLevel.LOCAL_MUTATION
    )
    public String addIcsCalendarEvent(
            @NadiaToolParam(description = "Relative path in the active project (e.g., 'schedule.ics') or absolute path") String filePath,
            @NadiaToolParam(description = "Event title / summary") String summary,
            @NadiaToolParam(description = "Start date/time in ISO format: 'YYYY-MM-DD' for all-day or 'YYYY-MM-DDTHH:MM' for timed") String startDateTime,
            @NadiaToolParam(description = "Optional end date/time in ISO format ('YYYY-MM-DD' or 'YYYY-MM-DDTHH:MM'); defaults to +1 hour or +1 day", required = false) String endDateTime,
            @NadiaToolParam(description = "True for an all-day event (auto-detected if startDateTime has no time)", required = false) Boolean allDay,
            @NadiaToolParam(description = "Optional event location or URL", required = false) String location,
            @NadiaToolParam(description = "Optional event description or notes", required = false) String description,
            @NadiaToolParam(description = "Optional RFC 5545 recurrence rule (e.g., 'FREQ=WEEKLY;BYDAY=MO,WE,FR')", required = false) String rrule,
            @NadiaToolParam(description = "Optional comma-separated categories/tags", required = false) String categories,
            @NadiaToolParam(description = "Optional hex color (e.g., '#4f46e5')", required = false) String color) {
        try {
            IcsFileService svc = resolveService();
            File target = svc.resolveCalendarFile(filePath);
            boolean isAllDay = Boolean.TRUE.equals(allDay)
                    || (startDateTime != null && startDateTime.trim().length() == 10);

            LocalDateTime start = parseFlexibleDateTime(startDateTime, isAllDay);
            LocalDateTime end;
            if (endDateTime != null && !endDateTime.isBlank()) {
                end = parseFlexibleDateTime(endDateTime, isAllDay);
                if (isAllDay && !end.isAfter(start)) {
                    end = start.toLocalDate().plusDays(1).atStartOfDay();
                } else if (isAllDay && endDateTime.trim().length() == 10 && end.toLocalDate().equals(start.toLocalDate())) {
                    end = start.toLocalDate().plusDays(1).atStartOfDay();
                }
            } else {
                end = isAllDay ? start.toLocalDate().plusDays(1).atStartOfDay() : start.plusHours(1);
            }

            IcsEvent ev = new IcsEvent(
                    null, summary, description, location,
                    start, end, isAllDay, rrule, "CONFIRMED", categories, color
            );
            svc.addEvent(target, ev);
            return "Added event '" + ev.getSummary() + "' (UID: " + ev.getUid() + ") to " + target.getAbsolutePath();
        } catch (Exception e) {
            return "Error adding event to calendar: " + e.getMessage();
        }
    }

    @NadiaTool(
            name = "removeIcsCalendarEvent",
            description = "Removes an event from an iCalendar (.ics) file by UID or by matching title (and optional date YYYY-MM-DD).",
            riskLevel = ToolRiskLevel.LOCAL_MUTATION
    )
    public String removeIcsCalendarEvent(
            @NadiaToolParam(description = "Relative path in the active project or absolute path to the .ics file") String filePath,
            @NadiaToolParam(description = "Exact UID of the event to remove (preferred)", required = false) String uid,
            @NadiaToolParam(description = "Case-insensitive title/summary substring to match when UID is not supplied", required = false) String summary,
            @NadiaToolParam(description = "Optional date (YYYY-MM-DD) to narrow summary-based removal", required = false) String date) {
        try {
            if ((uid == null || uid.isBlank()) && (summary == null || summary.isBlank())) {
                return "Please provide either 'uid' or 'summary' to identify the event to remove.";
            }
            IcsFileService svc = resolveService();
            File target = svc.resolveCalendarFile(filePath);
            if (!target.exists()) {
                return "Calendar file not found: " + target.getAbsolutePath();
            }
            LocalDate dateMatch = (date != null && !date.isBlank()) ? LocalDate.parse(date.trim()) : null;
            List<IcsEvent> removed = svc.removeEvents(target, uid, summary, dateMatch);
            if (removed.isEmpty()) {
                return "No matching events found in " + target.getName() + ".";
            }
            String names = removed.stream().map(IcsEvent::getSummary).reduce((a, b) -> a + ", " + b).orElse("");
            return "Removed " + removed.size() + " event(s) from " + target.getName() + ": " + names;
        } catch (Exception e) {
            return "Error removing event from calendar: " + e.getMessage();
        }
    }

    @NadiaTool(
            name = "openIcsCalendarFile",
            description = "Opens an iCalendar (.ics) file in Nadia's interactive Day/Week/Month/Year Calendar view.",
            riskLevel = ToolRiskLevel.READ_ONLY
    )
    public String openIcsCalendarFile(
            @NadiaToolParam(description = "Relative path in the active project or absolute path to the .ics file") String filePath) {
        try {
            IcsFileService svc = resolveService();
            File target = svc.resolveCalendarFile(filePath);
            if (!target.exists()) {
                return "Calendar file not found: " + target.getAbsolutePath();
            }
            NadiaPluginContext ctx = resolveContext();
            if (ctx != null) {
                ctx.openFile(target);
            }
            return "Opened calendar file: " + target.getAbsolutePath();
        } catch (Exception e) {
            return "Error opening calendar file: " + e.getMessage();
        }
    }

    private static LocalDateTime parseFlexibleDateTime(String input, boolean allDay) {
        if (input == null || input.isBlank()) {
            return allDay ? LocalDate.now().atStartOfDay() : LocalDateTime.now().withSecond(0).withNano(0);
        }
        String s = input.trim();
        if (s.length() == 10) {
            return LocalDate.parse(s, DateTimeFormatter.ISO_LOCAL_DATE).atStartOfDay();
        }
        if (s.contains(" ") && !s.contains("T")) {
            s = s.replace(' ', 'T');
        }
        if (s.endsWith("Z")) {
            s = s.substring(0, s.length() - 1);
        }
        return LocalDateTime.parse(s);
    }
}
