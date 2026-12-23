package com.nadia.plugin.ical;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.plugin.ical.model.IcsCalendar;
import com.nadia.plugin.ical.model.IcsEvent;
import com.nadia.plugin.ical.service.IcsFileService;
import com.nadia.plugin.ical.tool.IcsCalendarTool;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class IcsCalendarPluginTest {

    @Test
    void roundTripParseSerializeAndRecurrenceExpansion(@TempDir Path tempDir) throws Exception {
        NadiaPluginContext ctx = mock(NadiaPluginContext.class);
        when(ctx.getActiveProjectDir()).thenReturn(Optional.of(tempDir));
        IcsFileService service = new IcsFileService(ctx);

        File file = service.createCalendarFile(tempDir.toFile(), "Project_Schedule");
        assertTrue(file.exists());
        assertEquals("Project_Schedule.ics", file.getName());

        IcsEvent standup = new IcsEvent(
                "standup-1@nadia.local",
                "Daily Standup, Team",
                "Sync on sprint goals\nReview blockers",
                "Room A; Floor 2",
                LocalDateTime.of(2026, 12, 21, 9, 0),
                LocalDateTime.of(2026, 12, 21, 9, 30),
                false,
                "FREQ=DAILY;COUNT=5",
                "CONFIRMED",
                "Engineering",
                "#4f46e5"
        );
        IcsEvent holiday = new IcsEvent(
                "holiday-1@nadia.local",
                "Release Freeze",
                "No production deploys",
                "",
                LocalDateTime.of(2026, 12, 24, 0, 0),
                LocalDateTime.of(2026, 12, 26, 0, 0),
                true,
                "",
                "CONFIRMED",
                "Release",
                "#059669"
        );

        service.addEvent(file, standup);
        service.addEvent(file, holiday);

        IcsCalendar reloaded = service.loadCalendar(file);
        assertEquals(2, reloaded.getEvents().size());

        IcsEvent loadedStandup = reloaded.getEvents().stream()
                .filter(e -> "standup-1@nadia.local".equals(e.getUid()))
                .findFirst().orElseThrow();
        assertEquals("Daily Standup, Team", loadedStandup.getSummary());
        assertEquals("Sync on sprint goals\nReview blockers", loadedStandup.getDescription());
        assertEquals("Room A; Floor 2", loadedStandup.getLocation());
        assertEquals("FREQ=DAILY;COUNT=5", loadedStandup.getRrule());

        // Expand recurring standup across Dec 21 - Dec 25 (5 occurrences) + holiday (1 occurrence)
        List<IcsEvent> expanded = service.getOccurrencesInRange(reloaded,
                LocalDate.of(2026, 12, 21), LocalDate.of(2026, 12, 25));
        assertEquals(6, expanded.size());
    }

    @Test
    void aiToolsCreateAddListAndRemoveEventsInActiveProject(@TempDir Path tempDir) {
        NadiaPluginContext ctx = mock(NadiaPluginContext.class);
        when(ctx.getActiveProjectDir()).thenReturn(Optional.of(tempDir));
        IcsFileService service = new IcsFileService(ctx);
        IcsCalendarTool tool = new IcsCalendarTool(service, ctx);

        AtomicInteger changeNotifications = new AtomicInteger();
        service.addFileChangeListener(f -> changeNotifications.incrementAndGet());

        String createRes = tool.createIcsCalendarFile("milestones", "Q1 Milestones");
        assertTrue(createRes.contains("milestones.ics"));
        assertTrue(tempDir.resolve("milestones.ics").toFile().exists());

        String addRes = tool.addIcsCalendarEvent(
                "milestones.ics",
                "Architecture Review",
                "2026-12-23T14:00",
                "2026-12-23T15:00",
                false,
                "Zoom",
                "Review calendar plugin",
                "",
                "Design",
                "#0284c7"
        );
        assertTrue(addRes.contains("Architecture Review"));

        String listRes = tool.listIcsCalendarEvents("milestones.ics", null, null);
        assertTrue(listRes.contains("Architecture Review"));
        assertTrue(listRes.contains("Zoom"));

        String removeRes = tool.removeIcsCalendarEvent("milestones.ics", null, "Architecture Review", "2026-12-23");
        assertTrue(removeRes.contains("Removed 1 event"));

        String listAfter = tool.listIcsCalendarEvents("milestones.ics", null, null);
        assertTrue(listAfter.contains("No events found"));
        assertTrue(changeNotifications.get() >= 3);
    }

    @Test
    void extensionRegistersFileHandlerAndTools() {
        NadiaPluginContext ctx = mock(NadiaPluginContext.class);
        IcsCalendarExtensions ext = new IcsCalendarExtensions();
        var handlers = ext.createFileHandlers(ctx);
        assertEquals(1, handlers.size());
        assertTrue(handlers.get(0).matches(new File("team.ics")));
        assertTrue(handlers.get(0).matches(new File("team.ICAL")));
        assertFalse(handlers.get(0).matches(new File("notes.md")));
        assertNotNull(handlers.get(0).fileCreator());
        assertNotNull(handlers.get(0).viewerFactory());
        assertTrue(ext.createDockableWindow(ctx).isPresent());
    }
}
