package com.nadia.plugin.wordpress;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDockableDescriptor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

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
        when(ctx.getNadiaHomeDir()).thenReturn(tempDir);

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

    @Test
    void supportsMcpBindingEditorialMetadataDiagnosticsAndDockable(@TempDir Path tempDir) throws Exception {
        // Seed mock mcp_config.json in temp Nadia home
        Files.writeString(tempDir.resolve("mcp_config.json"), """
                {
                  "mcpServers": {
                    "wordpress-main": {
                      "command": "npx",
                      "args": ["-y", "@automattic/mcp-wordpress-remote"],
                      "enabled": true,
                      "description": "Main WordPress MCP"
                    }
                  }
                }
                """);

        NadiaPluginContext ctx = mock(NadiaPluginContext.class);
        when(ctx.getPluginDataDir(WordpressPlugin.PLUGIN_ID)).thenReturn(tempDir);
        when(ctx.getNadiaHomeDir()).thenReturn(tempDir);

        WordpressConnectionService svc = WordpressRuntime.getOrCreate(ctx).getConnectionService();
        svc.saveConnection(new WordpressConnectionService.WordpressConnection(
                "Main Blog",
                "https://blog.example.com",
                "", "",
                "Primary news site",
                "wordpress-main",
                "draft",
                "Tech, AI",
                "AP style, executive tone",
                "1200x630 landscape, dark-navy editorial banner",
                WordpressConnectionService.POLICY_REPORT_ONLY
        ));

        // 1. MCP discovery & binding lookup
        assertTrue(svc.discoverConfiguredMcpServers().stream().anyMatch(s -> "wordpress-main".equals(s.name())));
        assertTrue(svc.findMcpServer("wordpress-main").isPresent());
        assertTrue(svc.findMcpServer("wordpress-main").get().enabled());

        // 2. Tool exposes full editorial profile & MCP binding without requiring REST credentials
        WordpressConnectionTool tool = new WordpressConnectionTool(ctx);
        String profileJson = tool.getWordpressSiteProfile("Main Blog");
        assertTrue(profileJson.contains("wordpress-main"));
        assertTrue(profileJson.contains("\"mcpServerConfigured\":true"));
        assertTrue(profileJson.contains("\"mcpServerEnabled\":true"));
        assertTrue(profileJson.contains("\"defaultStatus\":\"draft\""));
        assertTrue(profileJson.contains("1200x630 landscape, dark-navy editorial banner"));
        assertTrue(profileJson.contains("REPORT_ONLY"));

        // 3. Diagnostics include summary probe + dynamic per-site probe
        WordpressExtensions ext = new WordpressExtensions();
        List<PluginDiagnosticProbe> probes = ext.getDiagnosticProbes(ctx);
        assertEquals(2, probes.size());
        assertEquals("wordpress_profiles", probes.get(0).getId());
        assertEquals("site_main_blog", probes.get(1).getId());

        // 4. Dedicated WordPress Sites dockable descriptor is registered
        Optional<PluginDockableDescriptor> dockable = ext.createDockableWindow(ctx);
        assertTrue(dockable.isPresent());
        assertEquals("wordpress-sites", dockable.get().id());
    }
}
