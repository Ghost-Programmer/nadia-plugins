package com.nadia.plugin.pa;

import com.nadia.app.plugin.api.NadiaPluginContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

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
}
