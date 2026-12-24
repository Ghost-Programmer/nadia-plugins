package com.nadia.plugin.ical.model;


import lombok.Getter;
import java.util.ArrayList;
import java.util.List;

/**
 * In-memory representation of an RFC 5545 {@code VCALENDAR} document.
 */
@Getter
public final class IcsCalendar {

    private String name = "Calendar";
    private String prodId = "-//Miller Software Solutions LLC//Nadia iCal Calendar//EN";
    private String version = "2.0";
    private String timezone = java.time.ZoneId.systemDefault().getId();
    private final List<IcsEvent> events = new ArrayList<>();
    private final List<String> preservedHeaderLines = new ArrayList<>();

    public void setName(String name) {
        if (name != null && !name.isBlank()) {
            this.name = name.trim();
        }
    }

    public void setProdId(String prodId) {
        if (prodId != null && !prodId.isBlank()) {
            this.prodId = prodId.trim();
        }
    }

    public void setVersion(String version) {
        if (version != null && !version.isBlank()) {
            this.version = version.trim();
        }
    }

    public void setTimezone(String timezone) {
        if (timezone != null && !timezone.isBlank()) {
            this.timezone = timezone.trim();
        }
    }

}
