package com.nadia.plugin.network;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.plugin.network.model.ApprovedNetworkEntity;
import com.nadia.plugin.network.model.MacVendorEntity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NetworkOpsPluginTest {

    @AfterEach
    void tearDown() {
        NetworkOpsRuntime.shutdownCurrent();
    }

    @Test
    void persistsApprovedNetworksAndMacVendorsLocally(@TempDir Path tempDir) {
        NadiaPluginContext ctx = mock(NadiaPluginContext.class);
        when(ctx.getPluginDataDir(NetworkOpsPlugin.PLUGIN_ID)).thenReturn(tempDir);

        NetworkOpsRuntime rt = NetworkOpsRuntime.getOrCreate(ctx);
        rt.getApprovedNetworkStore().save(new ApprovedNetworkEntity(
                "Home Lab", "192.168.10.0/24", "192.168.10.1", "AA:BB:CC:DD:EE:FF",
                "eth0", true, "tester", LocalDateTime.now(), "test"));
        assertTrue(rt.getApprovedNetworkStore().existsBySubnetAndApprovedTrue("192.168.10.0/24"));

        rt.getMacVendorStore().save(new MacVendorEntity("001788", "Philips Lighting BV"));
        assertTrue(rt.getMacVendorStore().findByPrefix("001788").isPresent());
        assertEquals("Philips Lighting BV", rt.getMacVendorStore().findByPrefix("001788").get().getVendor());
    }
}
