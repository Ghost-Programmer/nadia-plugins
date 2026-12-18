package com.nadia.plugin.lang.es;

import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import com.nadia.app.plugin.api.PluginDiagnosticStatus;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SpanishDiagnosticExtensionTest {

    @Test
    void languagePackDiagnosticPasses() {
        SpanishLanguageExtension ext = new SpanishLanguageExtension();
        List<PluginDiagnosticProbe> probes = ext.getDiagnosticProbes(null);
        assertEquals(1, probes.size());
        PluginDiagnosticResult result = probes.get(0).execute(null);
        assertEquals(PluginDiagnosticStatus.PASSED, result.status());
        assertTrue(result.message().contains("es"));
    }
}
