package com.nadia.plugin.lang.enus;

import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import com.nadia.app.plugin.api.PluginDiagnosticStatus;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class EnglishUsDiagnosticExtensionTest {

    @Test
    void languagePackDiagnosticPasses() {
        EnglishUsLanguageExtension ext = new EnglishUsLanguageExtension();
        List<PluginDiagnosticProbe> probes = ext.getDiagnosticProbes(null);
        assertEquals(1, probes.size());
        PluginDiagnosticResult result = probes.get(0).execute(null);
        assertEquals(PluginDiagnosticStatus.PASSED, result.status());
        assertTrue(result.message().contains("en-US"));
    }
}
