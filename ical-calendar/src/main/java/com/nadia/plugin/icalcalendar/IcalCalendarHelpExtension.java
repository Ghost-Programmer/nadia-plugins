package com.nadia.plugin.icalcalendar;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code ical-calendar} plugin into {@code ~/.nadia/help/ical-calendar/}.
 */
@Extension
public class IcalCalendarHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "ICAL Calendar";
    }

    @Override
    public String getHelpSummary() {
        return "Interactive iCalendar (.ics/.ical) file viewer, editor, and AI scheduling tools PF4J plugin for Nadia with Day, Week, Month, and Year views and Project Files...";
    }

    @Override
    public String getHelpCategory() {
        return "Productivity & Content";
    }
}
