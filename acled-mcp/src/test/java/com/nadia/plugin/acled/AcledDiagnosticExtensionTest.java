package com.nadia.plugin.acled;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import com.nadia.app.plugin.api.PluginDiagnosticStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AcledDiagnosticExtensionTest {

    @Test
    void reportsWarningWhenUnconfiguredAndPassedWhenConfigured() {
        NadiaPluginContext ctx = mock(NadiaPluginContext.class);
        when(ctx.getProperty(anyString(), anyString())).thenAnswer(inv -> inv.getArgument(1));
        AcledRuntime.getInstance().initialize(ctx);

        AcledDiagnosticExtension ext = new AcledDiagnosticExtension();
        assertEquals(1, ext.getDiagnosticProbes(ctx).size());

        PluginDiagnosticResult warn = ext.getDiagnosticProbes(ctx).get(0).execute(ctx);
        assertEquals(PluginDiagnosticStatus.WARNING, warn.status());

        when(ctx.getProperty(eq(AcledPlugin.PROP_EMAIL), anyString())).thenReturn("user@example.com");
        when(ctx.getProperty(eq(AcledPlugin.PROP_PASSWORD), anyString())).thenReturn("secret");
        PluginDiagnosticResult pass = ext.getDiagnosticProbes(ctx).get(0).execute(ctx);
        assertEquals(PluginDiagnosticStatus.PASSED, pass.status());
    }
}
