package com.nadia.plugin.wordpress;

import com.nadia.app.plugin.api.NadiaPluginContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WordpressPluginTest {

    @AfterEach
    void tearDown() {
        WordpressRuntime.shutdownCurrent();
    }

    @Test
    void persistsAndMasksWordpressConnectionsLocally(@TempDir Path tempDir) {
        NadiaPluginContext ctx = mock(NadiaPluginContext.class);
        when(ctx.getPluginDataDir(WordpressPlugin.PLUGIN_ID)).thenReturn(tempDir);

        WordpressConnectionService svc = WordpressRuntime.getOrCreate(ctx).getConnectionService();
        svc.saveConnection(new WordpressConnectionService.WordpressConnection(
                "TechBlog", "https://blog.example.com", "editor", "super-secret-pass", "Company blog"));

        assertEquals(1, svc.getAllConnections().size());
        WordpressConnectionTool tool = new WordpressConnectionTool(ctx);
        String json = tool.getWordpressSitesList();
        assertTrue(json.contains("TechBlog"));
        assertTrue(json.contains("********"));
        assertFalse(json.contains("super-secret-pass"));

        svc.deleteConnection("TechBlog");
        assertTrue(svc.getAllConnections().isEmpty());
    }
}
