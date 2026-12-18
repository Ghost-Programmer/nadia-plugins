package com.nadia.plugin.docker;

import com.nadia.app.plugin.api.NadiaPluginContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DockerPluginTest {

    @Test
    void guardrailsBlockFlagInjectionAndEscapeMounts(@TempDir Path tempDir) throws Exception {
        NadiaPluginContext ctx = mock(NadiaPluginContext.class);
        when(ctx.getNadiaHomeDir()).thenReturn(tempDir);
        Files.createDirectories(tempDir.resolve("session"));

        DockerTool tool = new DockerTool(ctx);
        assertTrue(tool.dockerRemoveContainer("--force", false).contains("Guardrail"));
        assertTrue(tool.dockerRunContainer("-it", null, null, null, null).contains("Guardrail"));
        assertTrue(tool.dockerRunContainer("alpine", "-bad", null, null, null).contains("Guardrail"));
        assertTrue(tool.dockerRunContainer("alpine", "ok", null, null, "/etc:/mnt").contains("Guardrail"));
        assertTrue(tool.dockerRunContainer("alpine", "ok", null, null, "../secret:/mnt").contains("Guardrail"));
        assertNull(tool.validateDockerVolumeMapping("named_vol:/data"));
    }
}
