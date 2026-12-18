package com.nadia.plugin.maritime;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import com.nadia.app.plugin.api.PluginDiagnosticStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MaritimeChokepointDiagnosticExtensionTest {

    @Test
    void reportsPassedForKeylessNgaMsiClient() {
        NadiaPluginContext ctx = mock(NadiaPluginContext.class);
        when(ctx.getProperty(anyString(), anyString())).thenAnswer(inv -> inv.getArgument(1));

        MaritimeChokepointDiagnosticExtension ext = new MaritimeChokepointDiagnosticExtension();
        assertEquals(1, ext.getDiagnosticProbes(ctx).size());

        PluginDiagnosticResult res = ext.getDiagnosticProbes(ctx).get(0).execute(ctx);
        assertEquals(PluginDiagnosticStatus.PASSED, res.status());
    }
}
