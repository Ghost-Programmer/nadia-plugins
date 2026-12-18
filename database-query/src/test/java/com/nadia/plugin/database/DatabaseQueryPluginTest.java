package com.nadia.plugin.database;

import com.nadia.app.plugin.api.NadiaPluginContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DatabaseQueryPluginTest {

    @AfterEach
    void tearDown() {
        DatabaseQueryRuntime.shutdownCurrent();
    }

    @Test
    void executesH2QueriesAndEnforcesSqlGuardrails(@TempDir Path tempDir) {
        NadiaPluginContext ctx = mock(NadiaPluginContext.class);
        when(ctx.getPluginDataDir(DatabaseQueryPlugin.PLUGIN_ID)).thenReturn(tempDir);

        DatabaseConnectionService svc = DatabaseQueryRuntime.getOrCreate(ctx).getConnectionService();
        svc.saveConnection(new DatabaseConnectionService.DatabaseConnection(
                "memdb", "h2", "localhost", "", "mem:plugintest;DB_CLOSE_DELAY=-1", "sa", "", "In-memory test DB"));

        DatabaseQueryTool tool = new DatabaseQueryTool(ctx);
        assertTrue(tool.getDatabaseConnectionsList().contains("memdb"));
        assertTrue(tool.executeDatabaseQuery("memdb", "DROP TABLE users").contains("Guardrail"));
        assertTrue(tool.executeDatabaseQuery("memdb", "DELETE FROM users").contains("Guardrail"));

        tool.setReadOnlyMode(true);
        assertTrue(tool.executeDatabaseQuery("memdb", "INSERT INTO t VALUES (1)").contains("read-only"));
        tool.setReadOnlyMode(false);

        String createRes = tool.executeDatabaseQuery("memdb", "CREATE TABLE items (id INT, name VARCHAR(50))");
        assertTrue(createRes.contains("success"));
        tool.executeDatabaseQuery("memdb", "INSERT INTO items VALUES (1, 'Widget')");
        String selectRes = tool.executeDatabaseQuery("memdb", "SELECT * FROM items");
        assertTrue(selectRes.contains("Widget"));
        String schema = tool.getDatabaseSchema("memdb");
        assertTrue(schema.contains("ITEMS"));
    }
}
