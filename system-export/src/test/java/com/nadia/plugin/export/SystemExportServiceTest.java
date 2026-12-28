package com.nadia.plugin.export;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginSystemTransferBridge;
import com.nadia.plugin.export.model.SystemExportManifest;
import com.nadia.plugin.export.model.SystemExportManifest.ExportOptions;
import com.nadia.plugin.export.model.SystemExportManifest.ExportResult;
import com.nadia.plugin.export.service.SystemExportService;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.sql.DataSource;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for {@link SystemExportService} verifying end-to-end packaging of System Settings,
 * configuration files, an H2 relational database with foreign keys, plugins + data, skills,
 * staff, and SHA-256 manifest checksums.
 */
class SystemExportServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void exportsAllSubsystemsWithVerifiedManifestAndFkOrdering() throws Exception {
        Path nadiaHome = tempDir.resolve(".nadia");
        Files.createDirectories(nadiaHome.resolve("backgrounds"));
        Files.createDirectories(nadiaHome.resolve("plugins/data/diary"));
        Files.createDirectories(nadiaHome.resolve("skills/geo/weather"));
        Files.createDirectories(nadiaHome.resolve("staff/Architect/rag"));

        // Populate config, plugins, skills, and staff fixtures
        Files.writeString(nadiaHome.resolve("nadia.properties"), "nadia.prop.test=hello\n", StandardCharsets.UTF_8);
        Files.writeString(nadiaHome.resolve("mcp_config.json"), "{\"mcpServers\":{}}\n", StandardCharsets.UTF_8);
        Files.writeString(nadiaHome.resolve("SOUL.md"), "# Soul\n", StandardCharsets.UTF_8);
        Files.writeString(nadiaHome.resolve("backgrounds/bg.txt"), "stars", StandardCharsets.UTF_8);
        Files.write(nadiaHome.resolve("plugins/sample-plugin-1.0.0.jar"), new byte[]{1, 2, 3, 4});
        Files.writeString(nadiaHome.resolve("plugins/data/diary/entry.md"), "Dear diary", StandardCharsets.UTF_8);
        Files.writeString(nadiaHome.resolve("skills/geo/weather/SKILL.md"), "---\nname: weather\n---\n", StandardCharsets.UTF_8);
        Files.writeString(nadiaHome.resolve("staff/Architect/STAFF.md"), "# Architect\n", StandardCharsets.UTF_8);
        Files.writeString(nadiaHome.resolve("staff/Architect/rag/notes.md"), "Architecture notes", StandardCharsets.UTF_8);

        // Create an in-memory H2 database with parent -> child FK relationship
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:export_test_" + System.nanoTime() + ";DB_CLOSE_DELAY=-1");
        try (Connection c = ds.getConnection(); Statement st = c.createStatement()) {
            st.execute("CREATE TABLE app_user (user_id VARCHAR(64) PRIMARY KEY, user_name VARCHAR(128))");
            st.execute("CREATE TABLE kanban_card (card_id INT PRIMARY KEY, owner_id VARCHAR(64), title VARCHAR(200), "
                    + "FOREIGN KEY (owner_id) REFERENCES app_user(user_id))");
            st.execute("INSERT INTO app_user VALUES ('u1', 'Jeff')");
            st.execute("INSERT INTO kanban_card VALUES (10, 'u1', 'Build Export Plugin')");
        }

        Map<String, String> settings = new LinkedHashMap<>();
        settings.put("theme", "dark");
        settings.put("llm.model", "gemini-2.5-pro");

        Map<String, Boolean> pluginStates = Map.of("sample-plugin", true);
        NadiaPluginContext ctx = stubContext(nadiaHome, ds, settings, pluginStates);

        List<Integer> completedSteps = new ArrayList<>();
        Path outputZip = tempDir.resolve("out/nadia-backup.zip");
        SystemExportService service = new SystemExportService();
        ExportResult result = service.exportSystem(ctx, outputZip, ExportOptions.all(),
                new SystemExportService.ExportProgressListener() {
                    @Override
                    public void onStepCompleted(int stepIndex, String detail) {
                        completedSteps.add(stepIndex);
                    }
                });

        assertTrue(Files.isRegularFile(outputZip));
        assertEquals(SystemExportService.TOTAL_STEPS, completedSteps.size());
        assertEquals(SystemExportManifest.SCHEMA_VERSION, result.manifest().schemaVersion());
        assertEquals(2, result.manifest().settingsCount());
        assertEquals(4, result.manifest().configFileCount());
        assertEquals(2, result.manifest().databaseTables().size());
        assertEquals(2L, result.manifest().databaseRowCount());
        assertEquals(1, result.manifest().pluginCount());
        assertEquals(1, result.manifest().pluginDataFiles());
        assertEquals(1, result.manifest().skillCount());
        assertEquals(1, result.manifest().staffCount());

        // Parent table APP_USER must appear before child table KANBAN_CARD
        List<String> lowerTables = result.manifest().databaseTables().stream().map(String::toLowerCase).toList();
        assertTrue(lowerTables.indexOf("app_user") < lowerTables.indexOf("kanban_card"));

        // Verify archive entries and manifest.json integrity
        ObjectMapper mapper = new ObjectMapper();
        try (ZipFile zf = new ZipFile(outputZip.toFile())) {
            assertNotNull(zf.getEntry("manifest.json"));
            assertNotNull(zf.getEntry("system-settings.json"));
            assertNotNull(zf.getEntry("config/nadia.properties"));
            assertNotNull(zf.getEntry("config/mcp_config.json"));
            assertNotNull(zf.getEntry("config/SOUL.md"));
            assertNotNull(zf.getEntry("config/backgrounds/bg.txt"));
            assertNotNull(zf.getEntry("database/db-manifest.json"));
            assertNotNull(zf.getEntry("database/tables/app_user.json"));
            assertNotNull(zf.getEntry("database/tables/kanban_card.json"));
            assertNotNull(zf.getEntry("plugins/sample-plugin-1.0.0.jar"));
            assertNotNull(zf.getEntry("plugins/plugins-state.json"));
            assertNotNull(zf.getEntry("plugins/data/diary/entry.md"));
            assertNotNull(zf.getEntry("skills/geo/weather/SKILL.md"));
            assertNotNull(zf.getEntry("staff/Architect/STAFF.md"));
            assertNotNull(zf.getEntry("staff/Architect/rag/notes.md"));

            JsonNode manifestNode = mapper.readTree(zf.getInputStream(zf.getEntry("manifest.json")));
            assertEquals("1.0", manifestNode.get("schemaVersion").asText());
            assertTrue(manifestNode.get("checksums").size() >= 14);
        }
    }

    private static NadiaPluginContext stubContext(
            Path nadiaHome,
            DataSource ds,
            Map<String, String> settings,
            Map<String, Boolean> pluginStates) {
        PluginSystemTransferBridge bridge = new PluginSystemTransferBridge() {
            @Override public Optional<DataSource> getDataSource() { return Optional.of(ds); }
            @Override public Map<String, String> getAllSystemSettings() { return settings; }
            @Override public int restoreSystemSettings(Map<String, String> s) { return s.size(); }
            @Override public Map<String, Boolean> getInstalledPluginStates() { return pluginStates; }
            @Override public boolean installPluginArchive(File archiveFile, boolean enableAfterInstall) { return true; }
            @Override public void reloadAllPlugins() {}
            @Override public int reloadSkills() { return 1; }
            @Override public int reloadStaff() { return 1; }
            @Override public void reloadPropertiesAndMcp() {}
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
        };
    }
}
