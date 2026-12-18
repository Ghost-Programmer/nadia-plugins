package com.nadia.plugin.cloudflare;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import com.nadia.app.plugin.api.PluginDiagnosticStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CloudflareRadarDiagnosticExtensionTest {

    @Test
    void reportsWarningWithoutTokenAndPassedWithToken() {
        NadiaPluginContext ctx = mock(NadiaPluginContext.class);
        when(ctx.getProperty(anyString(), anyString())).thenAnswer(inv -> inv.getArgument(1));
        CloudflareRadarRuntime.getInstance().initialize(ctx);

        CloudflareRadarDiagnosticExtension ext = new CloudflareRadarDiagnosticExtension();
        assertEquals(1, ext.getDiagnosticProbes(ctx).size());

        PluginDiagnosticResult warn = ext.getDiagnosticProbes(ctx).get(0).execute(ctx);
        assertEquals(PluginDiagnosticStatus.WARNING, warn.status());

        when(ctx.getProperty(eq(CloudflareRadarPlugin.PROP_API_TOKEN), anyString())).thenReturn("cf-token");
        PluginDiagnosticResult pass = ext.getDiagnosticProbes(ctx).get(0).execute(ctx);
        assertEquals(PluginDiagnosticStatus.PASSED, pass.status());
    }
}
