package com.nadia.plugin.bambu;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.plugin.bambu.model.BambuPrinterEntity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BambuPluginTest {

    @AfterEach
    void tearDown() {
        BambuRuntime.shutdownCurrent();
    }

    @Test
    void persistsPrintersAndDiagnosticsLocally(@TempDir Path tempDir) {
        NadiaPluginContext ctx = mock(NadiaPluginContext.class);
        when(ctx.getPluginDataDir(BambuPlugin.PLUGIN_ID)).thenReturn(tempDir);
        when(ctx.getNadiaHomeDir()).thenReturn(tempDir);

        BambuRuntime rt = BambuRuntime.getOrCreate(ctx);
        BambuPrinterEntity p = new BambuPrinterEntity();
        p.setHostname("192.168.1.99");
        p.setName("X1C-Lab");
        p.setSerial("00M09A123456");
        rt.getPrinterStore().save(p);

        assertEquals(1, rt.getPrinterStore().findByIgnoredFalse().size());
        BambuExtensions ext = new BambuExtensions();
        var probes = ext.getDiagnosticProbes(ctx);
        assertEquals(1, probes.size());
        assertEquals("PASSED", probes.get(0).execute(ctx).status().name());
    }
}
