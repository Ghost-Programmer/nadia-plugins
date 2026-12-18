package com.nadia.plugin.hue;

import com.nadia.app.plugin.api.NadiaPluginContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PhilipsHuePluginTest {

    @AfterEach
    void tearDown() {
        PhilipsHueRuntime.shutdownCurrent();
    }

    @Test
    void colorConversionRoundTripAndNamedPresets() {
        double[] redXy = PhilipsHueService.resolveColorToXy("red");
        assertNotNull(redXy);
        assertEquals(2, redXy.length);
        assertTrue(redXy[0] > 0.5);

        double[] hexXy = PhilipsHueService.resolveColorToXy("#00FF00");
        assertNotNull(hexXy);
        assertTrue(hexXy[1] > 0.5);

        String hex = PhilipsHueService.xyToRgbHex(0.3127, 0.3290, 254);
        assertNotNull(hex);
        assertTrue(hex.startsWith("#"));
        assertEquals("#000000", PhilipsHueService.xyToRgbHex(0.3127, 0.3290, 0));
    }

    @Test
    void roomTypeIconsMatchArchetypes() {
        assertEquals("🛋️", PhilipsHuePanel.getRoomTypeIcon("Living room", "Main"));
        assertEquals("🖥️", PhilipsHuePanel.getRoomTypeIcon(null, "Jeff Office"));
        assertEquals("🏠", PhilipsHuePanel.getRoomTypeIcon(null, null));
    }

    @Test
    void toolGuidesPairingWhenUnconfigured() {
        NadiaPluginContext ctx = mock(NadiaPluginContext.class);
        when(ctx.getProperty(anyString(), anyString())).thenReturn("");
        PhilipsHueTool tool = new PhilipsHueTool(ctx);
        assertTrue(tool.listHueLights().contains("not yet configured"));
        assertTrue(tool.listHueRooms().contains("not yet configured"));
        assertTrue(tool.flashHueAlert("all", "short").contains("not yet configured"));
    }

    @Test
    void diagnosticReportsWarningWhenUnpaired() {
        NadiaPluginContext ctx = mock(NadiaPluginContext.class);
        when(ctx.getProperty(anyString(), anyString())).thenReturn("");
        PhilipsHueDiagnosticExtension ext = new PhilipsHueDiagnosticExtension();
        var probes = ext.getDiagnosticProbes(ctx);
        assertEquals(1, probes.size());
        var res = probes.get(0).execute(ctx);
        assertEquals("WARNING", res.status().name());
    }
}
