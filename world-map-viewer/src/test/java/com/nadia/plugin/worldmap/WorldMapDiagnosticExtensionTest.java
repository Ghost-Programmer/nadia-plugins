package com.nadia.plugin.worldmap;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import com.nadia.app.plugin.api.PluginDiagnosticStatus;
import com.nadia.plugin.worldmap.service.SatelliteService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link WorldMapDiagnosticExtension}.
 */
class WorldMapDiagnosticExtensionTest {

    @AfterEach
    void cleanup() {
        WorldMapRuntime.shutdownCurrent();
    }

    @Test
    void probesRuntimeAndTelemetryCredentials(@TempDir Path tempDir) {
        NadiaPluginContext ctx = mock(NadiaPluginContext.class);
        when(ctx.getProperty(anyString(), anyString())).thenAnswer(inv -> inv.getArgument(1));
        when(ctx.getPluginDataDir(WorldMapRuntime.PLUGIN_ID)).thenReturn(tempDir);

        WorldMapDiagnosticExtension ext = new WorldMapDiagnosticExtension();
        List<PluginDiagnosticProbe> probes = ext.getDiagnosticProbes(ctx);
        assertEquals(2, probes.size());

        PluginDiagnosticResult runtimeRes = probes.get(0).execute(ctx);
        assertTrue(runtimeRes.status() == PluginDiagnosticStatus.PASSED
                || runtimeRes.status() == PluginDiagnosticStatus.WARNING);

        PluginDiagnosticResult keylessRes = probes.get(1).execute(ctx);
        assertEquals(PluginDiagnosticStatus.WARNING, keylessRes.status());

        when(ctx.getProperty(eq(SatelliteService.PROP_N2YO_API_KEY), anyString())).thenReturn("test-n2yo-key");
        PluginDiagnosticResult keyedRes = probes.get(1).execute(ctx);
        assertEquals(PluginDiagnosticStatus.PASSED, keyedRes.status());
    }
}
