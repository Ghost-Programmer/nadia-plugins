package com.nadia.plugin.importer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginSystemTransferBridge;
import com.nadia.plugin.importer.model.SystemImportModels.ImportOptions;
import com.nadia.plugin.importer.model.SystemImportModels.ImportResult;
import com.nadia.plugin.importer.service.SystemImportService;
import com.nadia.plugin.importer.service.SystemImportService.ImportDeniedException;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.sql.DataSource;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for {@link SystemImportService} verifying mandatory Action Inbox approval gating,
 * clean cancellation on denial, full end-to-end restoration on approval (config, settings, H2 DB
 * with FKs, plugins, skills, staff), and SHA-256 checksum tamper detection.
 */
class SystemImportServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void blocksUntilApprovedAndRestoresEverythingOnApprove() throws Exception {
        Path archive = buildSampleExportArchive(tempDir.resolve("backup.zip"), false);
        Path targetHome = tempDir.resolve("target-nadia");
        Files.createDirectories(targetHome);
        Files.writeString(targetHome.resolve("nadia.properties"), "old.key=old\n", StandardCharsets.UTF_8);

        JdbcDataSource targetDs = createTargetH2Db();
        Map<String, String> restoredSettings = new LinkedHashMap<>();
        List<String> installedPlugins = new ArrayList<>();
        AtomicBoolean reloadedPlugins = new AtomicBoolean();
        AtomicBoolean reloadedSkills = new AtomicBoolean();
        AtomicBoolean reloadedStaff = new AtomicBoolean();
        AtomicBoolean reloadedPropsMcp = new AtomicBoolean();

        AtomicReference<Runnable> approveCallback = new AtomicReference<>();
        AtomicReference<Runnable> denyCallback = new AtomicReference<>();

        NadiaPluginContext ctx = stubContext(targetHome, targetDs, restoredSettings, installedPlugins,
                reloadedPlugins, reloadedSkills, reloadedStaff, reloadedPropsMcp, approveCallback, denyCallback);

        SystemImportService service = new SystemImportService();
        CompletableFuture<ImportResult> future = service.requestApprovalAndImport(ctx, archive, ImportOptions.all(), null);

        // Before approval: nothing may be modified
        assertNotNull(approveCallback.get(), "Action Inbox approval callback must be registered");
        assertFalse(future.isDone(), "Import must pause waiting for Action Inbox approval");
        assertTrue(restoredSettings.isEmpty(), "Settings must not be restored before approval");
        assertTrue(installedPlugins.isEmpty(), "Plugins must not be installed before approval");
        assertFalse(Files.exists(targetHome.resolve("SOUL.md")), "Config files must not be written before approval");

        // Trigger Action Inbox Approve
        approveCallback.get().run();
        ImportResult result = future.get(10, TimeUnit.SECONDS);

        assertEquals(2, result.configFilesRestored());
        assertEquals(2, result.settingsRestored());
        assertEquals(2, result.databaseTablesLoaded());
        assertEquals(2L, result.databaseRowsLoaded());
        assertEquals(1, result.pluginsInstalled());
        assertEquals(1, result.pluginDataRestored());
        assertEquals(1, result.skillFilesRestored());
        assertEquals(1, result.staffFilesRestored());

        // Verify files restored + pre-import backup created
        assertTrue(Files.exists(targetHome.resolve("nadia.properties.pre-import.bak")));
        assertTrue(Files.readString(targetHome.resolve("nadia.properties")).contains("nadia.prop.test=restored"));
        assertEquals("# Restored Soul\n", Files.readString(targetHome.resolve("SOUL.md")));
        assertEquals("Restored diary", Files.readString(targetHome.resolve("plugins/data/diary/entry.md")));
        assertTrue(Files.exists(targetHome.resolve("skills/geo/weather/SKILL.md")));
        assertTrue(Files.exists(targetHome.resolve("staff/Architect/STAFF.md")));

        // Verify settings & reload hooks invoked
        assertEquals("dark", restoredSettings.get("theme"));
        assertEquals(List.of("sample-plugin-1.0.0.jar:true"), installedPlugins);
        assertTrue(reloadedPlugins.get());
        assertTrue(reloadedSkills.get());
        assertTrue(reloadedStaff.get());
        assertTrue(reloadedPropsMcp.get());

        // Verify H2 relational database rows restored in FK order
        try (Connection c = targetDs.getConnection(); Statement st = c.createStatement()) {
            try (ResultSet rs = st.executeQuery("SELECT user_name FROM app_user WHERE user_id = 'u1'")) {
                assertTrue(rs.next());
                assertEquals("Jeff", rs.getString(1));
            }
            try (ResultSet rs = st.executeQuery("SELECT title FROM kanban_card WHERE card_id = 10")) {
                assertTrue(rs.next());
                assertEquals("Imported Card", rs.getString(1));
            }
        }
    }

    @Test
    void abortsWithZeroChangesWhenDeniedInActionInbox() throws Exception {
        Path archive = buildSampleExportArchive(tempDir.resolve("backup-deny.zip"), false);
        Path targetHome = tempDir.resolve("target-deny");
        Files.createDirectories(targetHome);
        JdbcDataSource targetDs = createTargetH2Db();
        Map<String, String> restoredSettings = new LinkedHashMap<>();
        List<String> installedPlugins = new ArrayList<>();
        AtomicReference<Runnable> approveCallback = new AtomicReference<>();
        AtomicReference<Runnable> denyCallback = new AtomicReference<>();

        NadiaPluginContext ctx = stubContext(targetHome, targetDs, restoredSettings, installedPlugins,
                new AtomicBoolean(), new AtomicBoolean(), new AtomicBoolean(), new AtomicBoolean(),
                approveCallback, denyCallback);

        SystemImportService service = new SystemImportService();
        CompletableFuture<ImportResult> future = service.requestApprovalAndImport(ctx, archive, ImportOptions.all(), null);

        assertNotNull(denyCallback.get());
        denyCallback.get().run();

        ExecutionException ex = assertThrows(ExecutionException.class, () -> future.get(5, TimeUnit.SECONDS));
        assertInstanceOf(ImportDeniedException.class, ex.getCause());
        assertTrue(restoredSettings.isEmpty());
        assertTrue(installedPlugins.isEmpty());
        assertFalse(Files.exists(targetHome.resolve("SOUL.md")));
    }

    @Test
    void rejectsTamperedArchiveChecksum() throws Exception {
        Path badArchive = buildSampleExportArchive(tempDir.resolve("tampered.zip"), true);
        SystemImportService service = new SystemImportService();
        IOException ex = assertThrows(IOException.class, () -> service.inspectArchive(badArchive));
        assertTrue(ex.getMessage().contains("checksum mismatch"), "Expected checksum mismatch error, got: " + ex.getMessage());
    }

    private JdbcDataSource createTargetH2Db() throws Exception {
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:import_test_" + System.nanoTime() + ";DB_CLOSE_DELAY=-1");
        try (Connection c = ds.getConnection(); Statement st = c.createStatement()) {
            st.execute("CREATE TABLE app_user (user_id VARCHAR(64) PRIMARY KEY, user_name VARCHAR(128))");
            st.execute("CREATE TABLE kanban_card (card_id INT PRIMARY KEY, owner_id VARCHAR(64), title VARCHAR(200), "
                    + "FOREIGN KEY (owner_id) REFERENCES app_user(user_id))");
        }
        return ds;
    }

    private Path buildSampleExportArchive(Path zipPath, boolean tamperChecksum) throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        Map<String, String> checksums = new LinkedHashMap<>();

        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(zipPath), StandardCharsets.UTF_8)) {
            writeEntry(zos, "system-settings.json",
                    "{\"theme\":\"dark\",\"llm.model\":\"gemini-2.5-pro\"}".getBytes(StandardCharsets.UTF_8), checksums);
            writeEntry(zos, "config/nadia.properties",
                    "nadia.prop.test=restored\n".getBytes(StandardCharsets.UTF_8), checksums);
            writeEntry(zos, "config/SOUL.md",
                    "# Restored Soul\n".getBytes(StandardCharsets.UTF_8), checksums);

            String dbManifest = """
                    {
                      "databaseProduct": "H2",
                      "tableOrder": ["APP_USER", "KANBAN_CARD"],
                      "tables": [
                        {"tableName": "APP_USER", "entryPath": "database/tables/app_user.json", "rowCount": 1},
                        {"tableName": "KANBAN_CARD", "entryPath": "database/tables/kanban_card.json", "rowCount": 1}
                      ],
                      "totalRows": 2
                    }
                    """;
            writeEntry(zos, "database/db-manifest.json", dbManifest.getBytes(StandardCharsets.UTF_8), checksums);

            String userDump = """
                    {
                      "tableName": "APP_USER",
                      "columns": [
                        {"name": "USER_ID", "jdbcType": 12},
                        {"name": "USER_NAME", "jdbcType": 12}
                      ],
                      "rows": [{"USER_ID": "u1", "USER_NAME": "Jeff"}]
                    }
                    """;
            writeEntry(zos, "database/tables/app_user.json", userDump.getBytes(StandardCharsets.UTF_8), checksums);

            String cardDump = """
                    {
                      "tableName": "KANBAN_CARD",
                      "columns": [
                        {"name": "CARD_ID", "jdbcType": 4},
                        {"name": "OWNER_ID", "jdbcType": 12},
                        {"name": "TITLE", "jdbcType": 12}
                      ],
                      "rows": [{"CARD_ID": 10, "OWNER_ID": "u1", "TITLE": "Imported Card"}]
                    }
                    """;
            writeEntry(zos, "database/tables/kanban_card.json", cardDump.getBytes(StandardCharsets.UTF_8), checksums);

            writeEntry(zos, "plugins/plugins-state.json",
                    "{\"sample-plugin\":true}".getBytes(StandardCharsets.UTF_8), checksums);
            writeEntry(zos, "plugins/sample-plugin-1.0.0.jar", new byte[]{1, 2, 3, 4}, checksums);
            writeEntry(zos, "plugins/data/diary/entry.md",
                    "Restored diary".getBytes(StandardCharsets.UTF_8), checksums);
            writeEntry(zos, "skills/geo/weather/SKILL.md",
                    "---\nname: weather\n---\n".getBytes(StandardCharsets.UTF_8), checksums);
            writeEntry(zos, "staff/Architect/STAFF.md",
                    "# Architect\n".getBytes(StandardCharsets.UTF_8), checksums);

            if (tamperChecksum) {
                checksums.put("config/SOUL.md", "0000000000000000000000000000000000000000000000000000000000000000");
            }

            Map<String, Object> manifest = new LinkedHashMap<>();
            manifest.put("schemaVersion", "1.0");
            manifest.put("exportedAt", "2026-12-28T00:00:00Z");
            manifest.put("nadiaVersion", "1.0.22");
            manifest.put("databaseProduct", "H2");
            manifest.put("settingsCount", 2);
            manifest.put("configFileCount", 2);
            manifest.put("databaseTables", List.of("APP_USER", "KANBAN_CARD"));
            manifest.put("databaseRowCount", 2);
            manifest.put("pluginCount", 1);
            manifest.put("pluginDataFiles", 1);
            manifest.put("skillCount", 1);
            manifest.put("staffCount", 1);
            manifest.put("checksums", checksums);

            zos.putNextEntry(new ZipEntry("manifest.json"));
            zos.write(mapper.writeValueAsBytes(manifest));
            zos.closeEntry();
        }
        return zipPath;
    }

    private static void writeEntry(ZipOutputStream zos, String name, byte[] data, Map<String, String> checksums)
            throws Exception {
        zos.putNextEntry(new ZipEntry(name));
        zos.write(data);
        zos.closeEntry();
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        md.update(data);
        checksums.put(name, HexFormat.of().formatHex(md.digest()));
    }

    private static NadiaPluginContext stubContext(
            Path nadiaHome,
            DataSource ds,
            Map<String, String> restoredSettings,
            List<String> installedPlugins,
            AtomicBoolean reloadedPlugins,
            AtomicBoolean reloadedSkills,
            AtomicBoolean reloadedStaff,
            AtomicBoolean reloadedPropsMcp,
            AtomicReference<Runnable> approveCallback,
            AtomicReference<Runnable> denyCallback) {

        PluginSystemTransferBridge bridge = new PluginSystemTransferBridge() {
            @Override public Optional<DataSource> getDataSource() { return Optional.of(ds); }
            @Override public Map<String, String> getAllSystemSettings() { return restoredSettings; }
            @Override public int restoreSystemSettings(Map<String, String> settings) {
                restoredSettings.putAll(settings);
                return settings.size();
            }
            @Override public Map<String, Boolean> getInstalledPluginStates() { return Map.of(); }
            @Override public boolean installPluginArchive(File archiveFile, boolean enableAfterInstall) {
                installedPlugins.add(archiveFile.getName() + ":" + enableAfterInstall);
                return true;
            }
            @Override public void reloadAllPlugins() { reloadedPlugins.set(true); }
            @Override public int reloadSkills() { reloadedSkills.set(true); return 1; }
            @Override public int reloadStaff() { reloadedStaff.set(true); return 1; }
            @Override public void reloadPropertiesAndMcp() { reloadedPropsMcp.set(true); }
            @Override public String getNadiaVersion() { return "1.0.22-test"; }
        };

        return new NadiaPluginContext() {
            @Override public String getProperty(String key, String defaultValue) { return defaultValue; }
            @Override public void setProperty(String key, String value) {}
            @Override public void registerProperties(List<String> keys, String source) {}
            @Override public void publishEvent(String source, String eventType, String target, String details) {}
            @Override public void storeBrief(String category, String staffName, String code, String content) {}
            @Override public void saveMemory(String content, String category, String tags) {}
            @Override public List<String> searchMemory(String query, int topK) { return List.of(); }
            @Override public Path getPluginDataDir(String pluginId) { return nadiaHome.resolve("plugins/data/" + pluginId); }
            @Override public Path getNadiaHomeDir() { return nadiaHome; }
            @Override public <T> Optional<T> getSpringBean(Class<T> beanClass) { return Optional.empty(); }
            @Override public Optional<PluginSystemTransferBridge> getSystemTransferBridge() { return Optional.of(bridge); }
            @Override public long requestActionInboxApproval(
                    String source, String title, String details, String targetViewId,
                    Runnable onApprove, Runnable onDeny) {
                approveCallback.set(onApprove);
                denyCallback.set(onDeny);
                return 42L;
            }
        };
    }
}
