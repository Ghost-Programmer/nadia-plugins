package com.nadia.plugin.cdp;

import com.nadia.app.plugin.api.NadiaPluginContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ChromeDevToolsPluginTest {

    @AfterEach
    void tearDown() {
        ChromeDevToolsRuntime.shutdownCurrent();
    }

    @Test
    void toolboxValidatesEmptyScrapeUrlAndConsoleEmpty() {
        NadiaPluginContext ctx = mock(NadiaPluginContext.class);
        ChromeDevToolsToolbox toolbox = new ChromeDevToolsToolbox(ctx);
        assertTrue(toolbox.webScrapeTool("").contains("error"));
        assertEquals("No console logs recorded.", toolbox.browserConsole());
    }
}
