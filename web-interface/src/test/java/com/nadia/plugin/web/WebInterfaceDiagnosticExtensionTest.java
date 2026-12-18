package com.nadia.plugin.web;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import com.nadia.app.plugin.api.PluginDiagnosticStatus;
import com.nadia.plugin.web.config.WebInterfaceConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link WebInterfaceDiagnosticExtension}.
 */
class WebInterfaceDiagnosticExtensionTest {

    @Test
    void reportsSkippedWhenDisabledAndVerifiesExtractedAssets(@TempDir Path tempDir) throws Exception {
        Path webDir = tempDir.resolve("web");
        Files.createDirectories(webDir);
        Files.writeString(webDir.resolve("index.html"), "<html></html>");
        Files.writeString(webDir.resolve("app.css"), "body {}");
        Files.writeString(webDir.resolve("app.js"), "console.log('ok');");

        NadiaPluginContext ctx = mock(NadiaPluginContext.class);
        when(ctx.getProperty(anyString(), anyString())).thenAnswer(inv -> inv.getArgument(1));
        when(ctx.getProperty(eq(WebInterfaceConfig.PROP_ENABLED), anyString())).thenReturn("false");
        when(ctx.getPluginDataDir(WebInterfaceRuntime.PLUGIN_ID)).thenReturn(tempDir);

        WebInterfaceDiagnosticExtension ext = new WebInterfaceDiagnosticExtension();
        List<PluginDiagnosticProbe> probes = ext.getDiagnosticProbes(ctx);
        assertEquals(2, probes.size());

        PluginDiagnosticResult serverRes = probes.get(0).execute(ctx);
        assertEquals(PluginDiagnosticStatus.SKIPPED, serverRes.status());

        PluginDiagnosticResult assetsRes = probes.get(1).execute(ctx);
        assertEquals(PluginDiagnosticStatus.PASSED, assetsRes.status());
    }
}
