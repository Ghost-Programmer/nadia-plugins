package com.nadia.plugin.pa;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginBriefEntry;
import com.nadia.plugin.pa.service.PersonalAssistantService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PersonalAssistantPluginTest {

    @AfterEach
    void tearDown() {
        PersonalAssistantRuntime.shutdownCurrent();
    }

    @Test
    void runtimeAndDiagnosticsInitializeCleanly(@TempDir Path tempDir) {
        NadiaPluginContext ctx = mock(NadiaPluginContext.class);
        when(ctx.getPluginDataDir(PersonalAssistantPlugin.PLUGIN_ID)).thenReturn(tempDir);
        when(ctx.getNadiaHomeDir()).thenReturn(tempDir);
        when(ctx.getProperty(anyString(), anyString())).thenReturn("");

        PersonalAssistantRuntime rt = PersonalAssistantRuntime.getOrCreate(ctx);
        assertNotNull(rt.getPersonalAssistantService());
        assertNotNull(rt.getGoogleDriveService());
        assertNotNull(rt.getGmailPushListenerService());
        assertNotNull(rt.getCalendarAlarmSchedulerService());

        PersonalAssistantExtensions ext = new PersonalAssistantExtensions();
        var probes = ext.getDiagnosticProbes(ctx);
        assertEquals(1, probes.size());
        assertEquals("PASSED", probes.get(0).execute(ctx).status().name());
    }

    @Test
    void staffBriefEntriesCanBeReadAndDismissed(@TempDir Path tempDir) {
        NadiaPluginContext ctx = mock(NadiaPluginContext.class);
        when(ctx.getPluginDataDir(PersonalAssistantPlugin.PLUGIN_ID)).thenReturn(tempDir);
        when(ctx.getNadiaHomeDir()).thenReturn(tempDir);
        when(ctx.getProperty(anyString(), anyString())).thenReturn("");
        when(ctx.getBriefEntries("all")).thenReturn(List.of(
                new PluginBriefEntry(101L, LocalDateTime.now(), "market", "S&P 500 up 1.2%", "Stock Broker", "mkt_1"),
                new PluginBriefEntry(102L, LocalDateTime.now(), "network", "All switches healthy", "Network Engineer", "net_1")
        ));
        when(ctx.deleteBrief(101L)).thenReturn(true);

        PersonalAssistantRuntime rt = PersonalAssistantRuntime.getOrCreate(ctx);
        PersonalAssistantService svc = rt.getPersonalAssistantService();

        List<PersonalAssistantService.StaffBriefItem> briefs = svc.getStaffBriefEntries();
        assertEquals(2, briefs.size());
        assertEquals("Stock Broker", briefs.get(0).staffName());
        assertEquals("market", briefs.get(0).category());
        assertEquals("S&P 500 up 1.2%", briefs.get(0).text());

        assertTrue(svc.dismissBriefEntry(101L));
        verify(ctx).deleteBrief(101L);

        svc.clearAllBriefEntries();
        verify(ctx).clearBriefs("all");
    }
}
