package com.nadia.plugin.camera;

import com.nadia.app.plugin.api.NadiaPluginContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class UniversalCameraPluginTest {

    @AfterEach
    void tearDown() {
        UniversalCameraRuntime.shutdownCurrent();
    }

    @Test
    void runtimeAndDiagnosticsInitializeCleanly(@TempDir Path tempDir) {
        NadiaPluginContext ctx = mock(NadiaPluginContext.class);
        when(ctx.getPluginDataDir(UniversalCameraPlugin.PLUGIN_ID)).thenReturn(tempDir);
        when(ctx.getNadiaHomeDir()).thenReturn(tempDir);
        when(ctx.getProperty(anyString(), anyString())).thenReturn("");

        UniversalCameraRuntime rt = UniversalCameraRuntime.getOrCreate(ctx);
        assertNotNull(rt.getCameraService());
        assertNotNull(rt.getEmeetPixyService());

        UniversalCameraExtensions ext = new UniversalCameraExtensions();
        assertTrue(ext.createDockableWindow(ctx).isEmpty());
        var probes = ext.getDiagnosticProbes(ctx);
        assertEquals(1, probes.size());
        assertEquals("PASSED", probes.get(0).execute(ctx).status().name());
    }
}
