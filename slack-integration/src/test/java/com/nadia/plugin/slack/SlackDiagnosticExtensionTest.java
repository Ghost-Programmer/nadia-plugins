package com.nadia.plugin.slack;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import com.nadia.app.plugin.api.PluginDiagnosticStatus;
import com.nadia.plugin.slack.config.SlackConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link SlackDiagnosticExtension}.
 */
class SlackDiagnosticExtensionTest {

    @BeforeEach
    @AfterEach
    void resetRuntime() {
        SlackRuntime.getInstance().shutdown();
    }

    @Test
    void reportsSkippedWhenDisabledAndPassesMarkdownConverter() {
        NadiaPluginContext ctx = mock(NadiaPluginContext.class);
        when(ctx.getProperty(anyString(), nullable(String.class))).thenAnswer(inv -> inv.getArgument(1));

        SlackDiagnosticExtension ext = new SlackDiagnosticExtension();
        List<PluginDiagnosticProbe> probes = ext.getDiagnosticProbes(ctx);
        assertEquals(2, probes.size());

        PluginDiagnosticResult socketRes = probes.get(0).execute(ctx);
        assertEquals(PluginDiagnosticStatus.SKIPPED, socketRes.status());

        PluginDiagnosticResult mdRes = probes.get(1).execute(ctx);
        assertEquals(PluginDiagnosticStatus.PASSED, mdRes.status());
    }

    @Test
    void reportsWarningWhenEnabledWithoutTokens() {
        NadiaPluginContext ctx = mock(NadiaPluginContext.class);
        when(ctx.getProperty(anyString(), nullable(String.class))).thenAnswer(inv -> inv.getArgument(1));
        when(ctx.getProperty(eq(SlackConfig.PROP_ENABLED), nullable(String.class))).thenReturn("true");

        SlackDiagnosticExtension ext = new SlackDiagnosticExtension();
        PluginDiagnosticResult socketRes = ext.getDiagnosticProbes(ctx).get(0).execute(ctx);
        assertEquals(PluginDiagnosticStatus.WARNING, socketRes.status());
        assertTrue(socketRes.message().contains("tokens"));
    }
}
