package com.nadia.plugin.ical.model;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Represents a single RFC 5545 {@code VEVENT} entry inside an iCalendar ({@code .ics}) file.
 */
public final class IcsEvent {

    private String uid;
    private String summary;
    private String description;
    private String location;
    private LocalDateTime start;
    private LocalDateTime end;
    private boolean allDay;
    private String rrule;
    private String status;
    private String categories;
    private String color;
    private final List<String> extraLines = new ArrayList<>();

    public IcsEvent() {
        this.uid = UUID.randomUUID() + "@nadia.local";
        this.summary = "Untitled Event";
        this.status = "CONFIRMED";
    }

    public IcsEvent(String uid,
                    String summary,
                    String description,
                    String location,
                    LocalDateTime start,
                    LocalDateTime end,
                    boolean allDay,
                    String rrule,
                    String status,
                    String categories,
                    String color) {
        this.uid = (uid == null || uid.isBlank()) ? (UUID.randomUUID() + "@nadia.local") : uid.trim();
        this.summary = (summary == null || summary.isBlank()) ? "Untitled Event" : summary.trim();
        this.description = description != null ? description : "";
        this.location = location != null ? location : "";
        this.start = start != null ? start : LocalDateTime.now().withSecond(0).withNano(0);
        this.allDay = allDay;
        if (end != null && !end.isBefore(this.start)) {
            this.end = end;
        } else {
            this.end = allDay ? this.start.toLocalDate().plusDays(1).atStartOfDay() : this.start.plusHours(1);
        }
        this.rrule = rrule != null ? rrule.trim() : "";
        this.status = (status == null || status.isBlank()) ? "CONFIRMED" : status.trim();
        this.categories = categories != null ? categories.trim() : "";
        this.color = color != null ? color.trim() : "";
    }

    public String getUid() { return uid; }
    public void setUid(String uid) { this.uid = uid; }

    public String getSummary() { return summary; }
    public void setSummary(String summary) { this.summary = summary; }

    public String getDescription() { return description != null ? description : ""; }
    public void setDescription(String description) { this.description = description; }

    public String getLocation() { return location != null ? location : ""; }
    public void setLocation(String location) { this.location = location; }

    public LocalDateTime getStart() { return start; }
    public void setStart(LocalDateTime start) { this.start = start; }

    public LocalDateTime getEnd() { return end; }
    public void setEnd(LocalDateTime end) { this.end = end; }

    public boolean isAllDay() { return allDay; }
    public void setAllDay(boolean allDay) { this.allDay = allDay; }

    public String getRrule() { return rrule != null ? rrule : ""; }
    public void setRrule(String rrule) { this.rrule = rrule; }

    public String getStatus() { return status != null ? status : "CONFIRMED"; }
    public void setStatus(String status) { this.status = status; }

    public String getCategories() { return categories != null ? categories : ""; }
    public void setCategories(String categories) { this.categories = categories; }

    public String getColor() { return color != null ? color : ""; }
    public void setColor(String color) { this.color = color; }

    public List<String> getExtraLines() { return Collections.unmodifiableList(extraLines); }
    public void addExtraLine(String line) {
        if (line != null && !line.isBlank()) {
            extraLines.add(line);
        }
    }

    /**
     * Returns the inclusive start date of this event.
     */
    public LocalDate getStartDate() {
        return start != null ? start.toLocalDate() : LocalDate.now();
    }

    /**
     * Returns the inclusive end date of this event. For RFC 5545 all-day events where {@code DTEND}
     * is exclusive midnight of the following day, returns {@code end.toLocalDate().minusDays(1)}.
     */
    public LocalDate getInclusiveEndDate() {
        LocalDate startDate = getStartDate();
        if (end == null) {
            return startDate;
        }
        LocalDate endDate = end.toLocalDate();
        if (allDay && end.toLocalTime().equals(LocalTime.MIDNIGHT) && endDate.isAfter(startDate)) {
            return endDate.minusDays(1);
        }
        if (end.toLocalTime().equals(LocalTime.MIDNIGHT) && endDate.isAfter(startDate)) {
            return endDate.minusDays(1);
        }
        return endDate.isBefore(startDate) ? startDate : endDate;
    }

    /**
     * Checks whether this event occurrence spans or falls on the given {@link LocalDate}.
     */
    public boolean occursOn(LocalDate date) {
        if (date == null || start == null) {
            return false;
        }
        LocalDate s = getStartDate();
        LocalDate e = getInclusiveEndDate();
        return !date.isBefore(s) && !date.isAfter(e);
    }

    /**
     * Creates a shallow copy shifted to a new start/end for recurrence expansion.
     */
    public IcsEvent withOccurrenceWindow(LocalDateTime occStart, LocalDateTime occEnd) {
        IcsEvent copy = new IcsEvent(uid, summary, description, location, occStart, occEnd,
                allDay, rrule, status, categories, color);
        return copy;
    }

    /**
     * Returns a deterministic accent hex color for UI chips when no explicit color is stored.
     */
    public String resolveDisplayColor() {
        if (color != null && color.matches("^#[0-9a-fA-F]{6}$")) {
            return color;
        }
        String[] palette = {
                "#4f46e5", "#0284c7", "#059669", "#d97706",
                "#dc2626", "#7c3aed", "#0891b2", "#db2777"
        };
        int hash = Math.abs(Objects.hashCode(categories != null && !categories.isBlank() ? categories : summary));
        return palette[hash % palette.length];
    }
}
