package com.nadia.plugin.aviation;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import com.nadia.app.plugin.api.PluginDiagnosticStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AviationNotamDiagnosticExtensionTest {

    @Test
    void reportsWarningWithoutFaaKeysAndPassedWithKeys() {
        NadiaPluginContext ctx = mock(NadiaPluginContext.class);
        when(ctx.getProperty(anyString(), anyString())).thenAnswer(inv -> inv.getArgument(1));

        AviationNotamDiagnosticExtension ext = new AviationNotamDiagnosticExtension();
        assertEquals(1, ext.getDiagnosticProbes(ctx).size());

        PluginDiagnosticResult warn = ext.getDiagnosticProbes(ctx).get(0).execute(ctx);
        assertEquals(PluginDiagnosticStatus.WARNING, warn.status());

        when(ctx.getProperty(eq(AviationNotamPlugin.PROP_NOTAM_CLIENT_ID), anyString())).thenReturn("faa-id");
        when(ctx.getProperty(eq(AviationNotamPlugin.PROP_NOTAM_CLIENT_SECRET), anyString())).thenReturn("faa-secret");
        PluginDiagnosticResult pass = ext.getDiagnosticProbes(ctx).get(0).execute(ctx);
        assertEquals(PluginDiagnosticStatus.PASSED, pass.status());
    }
}
