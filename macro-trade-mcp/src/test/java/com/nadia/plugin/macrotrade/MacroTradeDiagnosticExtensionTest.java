package com.nadia.plugin.macrotrade;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import com.nadia.app.plugin.api.PluginDiagnosticStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MacroTradeDiagnosticExtensionTest {

    @Test
    void reportsWarningWithoutKeysAndPassedWithFredKey() {
        NadiaPluginContext ctx = mock(NadiaPluginContext.class);
        when(ctx.getProperty(anyString(), anyString())).thenAnswer(inv -> inv.getArgument(1));

        MacroTradeDiagnosticExtension ext = new MacroTradeDiagnosticExtension();
        assertEquals(1, ext.getDiagnosticProbes(ctx).size());

        PluginDiagnosticResult warn = ext.getDiagnosticProbes(ctx).get(0).execute(ctx);
        assertEquals(PluginDiagnosticStatus.WARNING, warn.status());

        when(ctx.getProperty(eq(MacroTradePlugin.PROP_FRED_API_KEY), anyString())).thenReturn("fred-key");
        PluginDiagnosticResult pass = ext.getDiagnosticProbes(ctx).get(0).execute(ctx);
        assertEquals(PluginDiagnosticStatus.PASSED, pass.status());
    }
}
