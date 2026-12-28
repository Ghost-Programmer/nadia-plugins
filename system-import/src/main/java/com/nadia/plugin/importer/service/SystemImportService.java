package com.nadia.plugin.importer.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginSystemTransferBridge;
import com.nadia.plugin.importer.model.SystemImportModels;
import com.nadia.plugin.importer.model.SystemImportModels.ArchiveInspection;
import com.nadia.plugin.importer.model.SystemImportModels.ImportOptions;
import com.nadia.plugin.importer.model.SystemImportModels.ImportResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Core import engine for the Nadia <b>System Import</b> plugin.
 *
 * <p><b>Security &amp; Governance Invariant:</b> Every import request MUST be validated (Zip-Slip
 * containment + manifest schema + SHA-256 checksums) and explicitly approved by a human operator
 * through Nadia's <b>Action Inbox</b> ({@link NadiaPluginContext#requestActionInboxApproval})
 * before any file, database table, plugin, skill, or staff directory is modified.</p>
 *
 * <p><b>Threading Model:</b> Stateless and thread-safe. Validation and post-approval restore steps
 * execute on background virtual threads while streaming live step progress to an
 * {@link ImportProgressListener}.</p>
 */
public class SystemImportService {

    /** Step index 0: Validate archive structure, manifest schema, and SHA-256 checksums. */
    public static final int STEP_VALIDATE = 0;
    /** Step index 1: Await mandatory Human-in-the-Loop approval in Nadia's Action Inbox. */
    public static final int STEP_APPROVAL = 1;
    /** Step index 2: Restore {@code ~/.nadia} configuration files and backgrounds. */
    public static final int STEP_CONFIG = 2;
    /** Step index 3: Restore persistent System Settings ({@code system_setting}). */
    public static final int STEP_SETTINGS = 3;
    /** Step index 4: Populate relational database tables in FK-safe order. */
    public static final int STEP_DATABASE = 4;
    /** Step index 5: Install plugins, restore plugin data, and apply enabled states. */
    public static final int STEP_PLUGINS = 5;
    /** Step index 6: Install procedural skills ({@code ~/.nadia/skills}) and reload registry. */
    public static final int STEP_SKILLS = 6;
    /** Step index 7: Install staff personas ({@code ~/.nadia/staff}) and reconfigure app. */
    public static final int STEP_STAFF_AND_RECONFIGURE = 7;

    /** Total number of ordered import pipeline steps. */
    public static final int TOTAL_STEPS = 8;

    /** Default step labels rendered in the Command-Palette-style progress overlay. */
    public static final List<String> DEFAULT_STEP_TITLES = List.of(
            "Validate Archive & SHA-256 Checksums",
            "Action Inbox Approval (Required)",
            "Restore Configuration Files",
            "Restore System Settings",
            "Populate Relational Database",
            "Install Plugins & Plugin Data",
            "Install Procedural Skills",
            "Install Staff & Reconfigure App"
    );

    /** SLF4J logger for import pipeline diagnostics. */
    private static final Logger logger = LoggerFactory.getLogger(SystemImportService.class);

    /** Jackson JSON mapper for reading manifest, settings, plugin states, and table dumps. */
    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * Listener notified as each import step validates, awaits approval, executes, skips, completes,
     * or fails.
     */
    public interface ImportProgressListener {
        /** Invoked when a step begins executing. */
        default void onStepStarted(int stepIndex, String detail) {}

        /** Invoked when Step 1 pauses waiting for Action Inbox approval. */
        default void onStepAwaitingApproval(int stepIndex, long inboxItemId, String detail) {}

        /** Invoked when a step finishes successfully. */
        default void onStepCompleted(int stepIndex, String detail) {}

        /** Invoked when a step is skipped due to user options. */
        default void onStepSkipped(int stepIndex, String detail) {}

        /** Invoked when a step fails or approval is denied. */
        default void onStepFailed(int stepIndex, String error) {}

        /** Invoked to update overall completion fraction ({@code 0.0..1.0}) and headline. */
        default void onOverallProgress(double fraction, String statusText) {}

        /** Invoked to append a live log line. */
        default void onLog(String line) {}

        /** Invoked when the entire import completes successfully after approval. */
        default void onImportCompleted(ImportResult result) {}

        /** Invoked when the import is denied in the Action Inbox. */
        default void onImportDenied() {}
    }

    /**
     * Validates a System Export {@code .zip} archive, guards against Zip-Slip path traversal,
     * parses {@code manifest.json}, and verifies SHA-256 checksums for every recorded entry.
     *
     * @param archivePath path to the {@code .zip} export archive
     * @return verified {@link ArchiveInspection} summary
     * @throws IOException       if the archive cannot be read, is missing {@code manifest.json}, or has a checksum mismatch
     * @throws SecurityException if any ZIP entry attempts path traversal outside its root
     */
    public ArchiveInspection inspectArchive(Path archivePath) throws IOException {
        if (archivePath == null || !Files.isRegularFile(archivePath)) {
            throw new IOException("Export archive not found: " + archivePath);
        }
        Path normArchive = archivePath.toAbsolutePath().normalize();
        long size = Files.size(normArchive);

        try (ZipFile zipFile = new ZipFile(normArchive.toFile(), StandardCharsets.UTF_8)) {
            // Guard every entry against Zip-Slip traversal before reading any payload
            Enumeration<? extends ZipEntry> entries = zipFile.entries();
            while (entries.hasMoreElements()) {
                ZipEntry e = entries.nextElement();
                validateSafeEntryName(e.getName());
            }

            ZipEntry manifestEntry = zipFile.getEntry("manifest.json");
            if (manifestEntry == null) {
                throw new IOException("Invalid Nadia export archive: missing manifest.json");
            }
            JsonNode root = objectMapper.readTree(zipFile.getInputStream(manifestEntry));
            String schemaVersion = root.path("schemaVersion").asText("");
            if (!SystemImportModels.SUPPORTED_SCHEMA_VERSION.equals(schemaVersion)) {
                throw new IOException("Unsupported export archive schemaVersion: '" + schemaVersion
                        + "' (expected '" + SystemImportModels.SUPPORTED_SCHEMA_VERSION + "')");
            }

            // Verify SHA-256 checksums for every entry listed in manifest.json
            int verifiedCount = 0;
            JsonNode checksumsNode = root.path("checksums");
            if (checksumsNode.isObject()) {
                Iterator<Map.Entry<String, JsonNode>> fields = checksumsNode.fields();
                while (fields.hasNext()) {
                    Map.Entry<String, JsonNode> field = fields.next();
                    String entryPath = field.getKey();
                    String expectedHex = field.getValue().asText("");
                    validateSafeEntryName(entryPath);
                    ZipEntry target = zipFile.getEntry(entryPath);
                    if (target == null) {
                        throw new IOException("Archive integrity error: missing entry '" + entryPath + "'");
                    }
                    String actualHex = computeEntrySha256(zipFile, target);
                    if (!expectedHex.equalsIgnoreCase(actualHex)) {
                        throw new IOException("SHA-256 checksum mismatch for '" + entryPath + "'");
                    }
                    verifiedCount++;
                }
            }

            List<String> dbTables = new ArrayList<>();
            JsonNode tablesNode = root.path("databaseTables");
            if (tablesNode.isArray()) {
                for (JsonNode t : tablesNode) {
                    dbTables.add(t.asText());
                }
            }

            return new ArchiveInspection(
                    normArchive.toString(),
                    size,
                    schemaVersion,
                    root.path("exportedAt").asText("unknown"),
                    root.path("nadiaVersion").asText("unknown"),
                    root.path("databaseProduct").asText("unknown"),
                    root.path("settingsCount").asInt(0),
                    root.path("configFileCount").asInt(0),
                    Collections.unmodifiableList(dbTables),
                    root.path("databaseRowCount").asLong(0L),
                    root.path("pluginCount").asInt(0),
                    root.path("pluginDataFiles").asInt(0),
                    root.path("skillCount").asInt(0),
                    root.path("staffCount").asInt(0),
                    verifiedCount
            );
        }
    }

    /**
     * Validates the archive and submits a mandatory Human-in-the-Loop approval request to Nadia's
     * <b>Action Inbox</b>. When the user approves the request, the full restore pipeline executes
     * asynchronously and completes the returned {@link CompletableFuture}. If the user denies the
     * request, no system state is modified and the future completes exceptionally with
     * {@link ImportDeniedException}.
     *
     * @param context     host {@link NadiaPluginContext}
     * @param archivePath path to the {@code .zip} export archive
     * @param options     subsystem restore options (defaults to {@link ImportOptions#all()} when {@code null})
     * @param listener    optional live progress listener
     * @return {@link CompletableFuture} resolving to {@link ImportResult} after approval and restore
     */
    public CompletableFuture<ImportResult> requestApprovalAndImport(
            NadiaPluginContext context,
            Path archivePath,
            ImportOptions options,
            ImportProgressListener listener) {

        ImportOptions opts = options != null ? options : ImportOptions.all();
        ImportProgressListener cb = listener != null ? listener : new ImportProgressListener() {};
        CompletableFuture<ImportResult> future = new CompletableFuture<>();

        if (context == null) {
            String msg = "NadiaPluginContext is unavailable; Action Inbox approval cannot be requested.";
            cb.onStepFailed(STEP_APPROVAL, msg);
            future.completeExceptionally(new IllegalStateException(msg));
            return future;
        }

        // Step 1: Validate archive & SHA-256 checksums before requesting approval
        cb.onStepStarted(STEP_VALIDATE, "Validating archive and verifying SHA-256 checksums…");
        cb.onOverallProgress(0.08, "Validating export archive…");
        ArchiveInspection inspection;
        try {
            inspection = inspectArchive(archivePath);
            cb.onLog("[Import] Verified archive: " + inspection.archivePath());
            cb.onLog("[Import] Checksums verified: " + inspection.checksumsVerified() + " entries.");
            cb.onStepCompleted(STEP_VALIDATE,
                    inspection.checksumsVerified() + " checksums OK · Nadia v" + inspection.nadiaVersion());
        } catch (Exception ex) {
            cb.onStepFailed(STEP_VALIDATE, ex.getMessage());
            cb.onLog("[Import] Validation failed: " + ex.getMessage());
            future.completeExceptionally(ex);
            return future;
        }

        // Step 2: Mandatory Action Inbox HITL Approval Gate
        String title = "Approve System Import: " + archivePath.getFileName();
        String details = inspection.toSummaryText()
                + "\nApproving will overwrite matching configuration files, database rows, plugins, skills, and staff.";

        Runnable onApprove = () -> {
            cb.onStepCompleted(STEP_APPROVAL, "Approved in Action Inbox");
            cb.onLog("[Import] Approved by user in Action Inbox. Starting restore…");
            Thread.ofVirtual().name("nadia-system-import").start(() -> {
                try {
                    ImportResult result = executeApprovedImport(context, archivePath, opts, cb);
                    cb.onImportCompleted(result);
                    future.complete(result);
                } catch (Exception ex) {
                    cb.onLog("[Import] Restore failed: " + ex.getMessage());
                    future.completeExceptionally(ex);
                }
            });
        };

        Runnable onDeny = () -> {
            cb.onStepFailed(STEP_APPROVAL, "Denied in Action Inbox");
            cb.onOverallProgress(0.0, "System Import Denied — no changes were made.");
            cb.onLog("[Import] Denied by user in Action Inbox. Aborting with zero changes.");
            cb.onImportDenied();
            context.publishActionInboxNotification(
                    "INFO",
                    "System Import",
                    "System Import Cancelled",
                    "Import of " + archivePath.getFileName() + " was denied. No changes were applied.",
                    "system-import"
            );
            future.completeExceptionally(new ImportDeniedException("System Import was denied in the Action Inbox."));
        };

        long inboxId = context.requestActionInboxApproval(
                "System Import",
                title,
                details,
                "system-import",
                onApprove,
                onDeny
        );

        if (inboxId < 0L) {
            String msg = "Action Inbox is unavailable; System Import requires Action Inbox approval.";
            cb.onStepFailed(STEP_APPROVAL, msg);
            cb.onLog("[Import] ERROR: " + msg);
            future.completeExceptionally(new IllegalStateException(msg));
            return future;
        }

        cb.onStepAwaitingApproval(STEP_APPROVAL, inboxId,
                "Waiting for approval in Action Inbox (Request #" + inboxId + ")…");
        cb.onOverallProgress(0.18, "Awaiting Action Inbox Approval…");
        cb.onLog("[Import] Submitted Action Inbox approval request #" + inboxId + ". Waiting for user decision…");
        return future;
    }

    /**
     * Executes Steps 3..8 of the System Import pipeline after Action Inbox approval has been granted.
     */
    private ImportResult executeApprovedImport(
            NadiaPluginContext context,
            Path archivePath,
            ImportOptions opts,
            ImportProgressListener cb) throws IOException {

        long startNanos = System.nanoTime();
        Path nadiaHome = context.getNadiaHomeDir() != null
                ? context.getNadiaHomeDir().toAbsolutePath().normalize()
                : Path.of(System.getProperty("user.home", "."), ".nadia").toAbsolutePath().normalize();
        Files.createDirectories(nadiaHome);

        PluginSystemTransferBridge bridge = context.getSystemTransferBridge().orElse(null);

        int configFilesRestored = 0;
        int settingsRestored = 0;
        int dbTablesLoaded = 0;
        long dbRowsLoaded = 0L;
        int pluginsInstalled = 0;
        int pluginDataRestored = 0;
        int skillFilesRestored = 0;
        int staffFilesRestored = 0;

        int currentStep = STEP_CONFIG;
        try (ZipFile zipFile = new ZipFile(archivePath.toFile(), StandardCharsets.UTF_8)) {
            // -----------------------------------------------------------------
            // Step 3: Restore Configuration Files
            // -----------------------------------------------------------------
            currentStep = STEP_CONFIG;
            if (opts.restoreConfigFiles()) {
                cb.onStepStarted(STEP_CONFIG, "Restoring ~/.nadia configuration files…");
                cb.onOverallProgress(0.30, "Restoring Configuration Files…");
                // Preserve a safety backup of existing nadia.properties before overwriting
                Path existingProps = nadiaHome.resolve("nadia.properties");
                if (Files.isRegularFile(existingProps)) {
                    Files.copy(existingProps, nadiaHome.resolve("nadia.properties.pre-import.bak"),
                            StandardCopyOption.REPLACE_EXISTING);
                }
                configFilesRestored = extractPrefix(zipFile, "config/", nadiaHome);
                cb.onLog("[Config] Restored " + configFilesRestored + " configuration file(s).");
                cb.onStepCompleted(STEP_CONFIG, configFilesRestored + " config file(s)");
            } else {
                cb.onStepSkipped(STEP_CONFIG, "Excluded by user option");
            }

            // -----------------------------------------------------------------
            // Step 4: Restore System Settings
            // -----------------------------------------------------------------
            currentStep = STEP_SETTINGS;
            if (opts.restoreSystemSettings()) {
                cb.onStepStarted(STEP_SETTINGS, "Restoring system_setting entries…");
                cb.onOverallProgress(0.42, "Restoring System Settings…");
                ZipEntry settingsEntry = zipFile.getEntry("system-settings.json");
                if (settingsEntry != null && bridge != null) {
                    Map<String, String> settings = objectMapper.readValue(
                            zipFile.getInputStream(settingsEntry),
                            new TypeReference<LinkedHashMap<String, String>>() {});
                    settingsRestored = bridge.restoreSystemSettings(settings);
                }
                cb.onLog("[Settings] Restored " + settingsRestored + " system setting(s).");
                cb.onStepCompleted(STEP_SETTINGS, settingsRestored + " setting(s)");
            } else {
                cb.onStepSkipped(STEP_SETTINGS, "Excluded by user option");
            }

            // -----------------------------------------------------------------
            // Step 5: Populate Relational Database
            // -----------------------------------------------------------------
            currentStep = STEP_DATABASE;
            if (opts.restoreDatabase()) {
                cb.onStepStarted(STEP_DATABASE, "Populating relational database tables…");
                cb.onOverallProgress(0.56, "Populating Relational Database…");
                Optional<DataSource> dsOpt = bridge != null ? bridge.getDataSource() : Optional.empty();
                ZipEntry dbManifestEntry = zipFile.getEntry("database/db-manifest.json");
                if (dsOpt.isPresent() && dbManifestEntry != null) {
                    DbRestoreSummary summary = restoreDatabase(zipFile, dbManifestEntry, dsOpt.get(),
                            opts.clearExistingDbRows(), cb);
                    dbTablesLoaded = summary.tablesLoaded();
                    dbRowsLoaded = summary.rowsLoaded();
                    cb.onLog("[Database] Populated " + dbTablesLoaded + " table(s), " + dbRowsLoaded + " row(s).");
                    cb.onStepCompleted(STEP_DATABASE, dbTablesLoaded + " table(s) · " + dbRowsLoaded + " row(s)");
                } else {
                    cb.onLog("[Database] No DataSource or database dump present; skipped.");
                    cb.onStepCompleted(STEP_DATABASE, "No database dump to restore");
                }
            } else {
                cb.onStepSkipped(STEP_DATABASE, "Excluded by user option");
            }

            // -----------------------------------------------------------------
            // Step 6: Install Plugins & Plugin Data
            // -----------------------------------------------------------------
            currentStep = STEP_PLUGINS;
            if (opts.restorePlugins()) {
                cb.onStepStarted(STEP_PLUGINS, "Installing plugins and restoring plugin data…");
                cb.onOverallProgress(0.72, "Installing Plugins & Plugin Data…");
                Path pluginsDir = nadiaHome.resolve("plugins");
                Files.createDirectories(pluginsDir);

                // Restore persistent plugin data first so starting plugins see their restored state
                pluginDataRestored = extractPrefix(zipFile, "plugins/data/", pluginsDir.resolve("data"));

                Map<String, Boolean> pluginStates = readPluginStates(zipFile);
                Path stagingDir = Files.createTempDirectory("nadia-plugin-import-");
                try {
                    Enumeration<? extends ZipEntry> entries = zipFile.entries();
                    while (entries.hasMoreElements()) {
                        ZipEntry entry = entries.nextElement();
                        String name = entry.getName();
                        if (entry.isDirectory() || !name.startsWith("plugins/") || name.startsWith("plugins/data/")) {
                            continue;
                        }
                        String fileName = name.substring("plugins/".length());
                        if (fileName.contains("/") || fileName.equals("plugins-state.json")) {
                            continue;
                        }
                        String lower = fileName.toLowerCase(Locale.ROOT);
                        if (!lower.endsWith(".jar") && !lower.endsWith(".zip")) {
                            continue;
                        }
                        String derivedPluginId = derivePluginId(fileName);
                        boolean enableAfter = pluginStates.getOrDefault(derivedPluginId, true);

                        Path stagedFile = stagingDir.resolve(fileName);
                        try (InputStream in = zipFile.getInputStream(entry)) {
                            Files.copy(in, stagedFile, StandardCopyOption.REPLACE_EXISTING);
                        }
                        if (bridge != null) {
                            if (bridge.installPluginArchive(stagedFile.toFile(), enableAfter)) {
                                pluginsInstalled++;
                            }
                        } else {
                            Files.copy(stagedFile, pluginsDir.resolve(fileName), StandardCopyOption.REPLACE_EXISTING);
                            pluginsInstalled++;
                        }
                    }
                } finally {
                    deleteDirectoryQuietly(stagingDir);
                }

                if (bridge != null && pluginsInstalled > 0) {
                    bridge.reloadAllPlugins();
                }
                cb.onLog("[Plugins] Installed " + pluginsInstalled + " plugin(s) and restored "
                        + pluginDataRestored + " plugin data file(s).");
                cb.onStepCompleted(STEP_PLUGINS,
                        pluginsInstalled + " plugin(s) · " + pluginDataRestored + " data file(s)");
            } else {
                cb.onStepSkipped(STEP_PLUGINS, "Excluded by user option");
            }

            // -----------------------------------------------------------------
            // Step 7: Install Procedural Skills
            // -----------------------------------------------------------------
            currentStep = STEP_SKILLS;
            if (opts.restoreSkills()) {
                cb.onStepStarted(STEP_SKILLS, "Extracting ~/.nadia/skills and reloading SkillRegistry…");
                cb.onOverallProgress(0.84, "Installing Procedural Skills…");
                Path skillsDir = nadiaHome.resolve("skills");
                Files.createDirectories(skillsDir);
                skillFilesRestored = extractPrefix(zipFile, "skills/", skillsDir);
                int activeSkills = bridge != null ? bridge.reloadSkills() : 0;
                cb.onLog("[Skills] Restored " + skillFilesRestored + " skill file(s) ("
                        + activeSkills + " registered).");
                cb.onStepCompleted(STEP_SKILLS, skillFilesRestored + " skill file(s)");
            } else {
                cb.onStepSkipped(STEP_SKILLS, "Excluded by user option");
            }

            // -----------------------------------------------------------------
            // Step 8: Install Staff & Reconfigure App
            // -----------------------------------------------------------------
            currentStep = STEP_STAFF_AND_RECONFIGURE;
            cb.onStepStarted(STEP_STAFF_AND_RECONFIGURE, "Restoring staff personas and reconfiguring Nadia…");
            cb.onOverallProgress(0.94, "Installing Staff & Reconfiguring App…");
            if (opts.restoreStaff()) {
                Path staffDir = nadiaHome.resolve("staff");
                Files.createDirectories(staffDir);
                staffFilesRestored = extractPrefix(zipFile, "staff/", staffDir);
                if (bridge != null) {
                    bridge.reloadStaff();
                }
                cb.onLog("[Staff] Restored " + staffFilesRestored + " staff file(s).");
            }
            if (bridge != null) {
                bridge.reloadPropertiesAndMcp();
            }

            long durationMs = Math.max(1L, (System.nanoTime() - startNanos) / 1_000_000L);
            cb.onStepCompleted(STEP_STAFF_AND_RECONFIGURE,
                    staffFilesRestored + " staff file(s) · App reconfigured");
            cb.onOverallProgress(1.0, "System Import Complete (" + durationMs + " ms)");
            cb.onLog("[Import] System Import completed in " + durationMs + " ms.");

            context.publishActionInboxNotification(
                    "SUCCESS",
                    "System Import",
                    "System Import Completed",
                    "Restored " + configFilesRestored + " config files, " + settingsRestored + " settings, "
                            + dbTablesLoaded + " DB tables (" + dbRowsLoaded + " rows), "
                            + pluginsInstalled + " plugins, " + skillFilesRestored + " skill files, and "
                            + staffFilesRestored + " staff files.",
                    "system-import"
            );

            return new ImportResult(
                    archivePath.toAbsolutePath().normalize().toString(),
                    configFilesRestored,
                    settingsRestored,
                    dbTablesLoaded,
                    dbRowsLoaded,
                    pluginsInstalled,
                    pluginDataRestored,
                    skillFilesRestored,
                    staffFilesRestored,
                    durationMs
            );
        } catch (Exception ex) {
            cb.onStepFailed(currentStep, ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName());
            if (ex instanceof IOException ioe) {
                throw ioe;
            }
            throw new IOException("System Import failed: " + ex.getMessage(), ex);
        }
    }

    /** Summary returned by {@link #restoreDatabase}. */
    private record DbRestoreSummary(int tablesLoaded, long rowsLoaded) {}

    /**
     * Populates relational database tables from {@code database/tables/*.json} in FK parent-first
     * order, optionally clearing existing rows in reverse (child-first) order beforehand.
     */
    private DbRestoreSummary restoreDatabase(
            ZipFile zipFile,
            ZipEntry dbManifestEntry,
            DataSource dataSource,
            boolean clearExistingRows,
            ImportProgressListener cb) throws IOException, SQLException {

        JsonNode dbManifest = objectMapper.readTree(zipFile.getInputStream(dbManifestEntry));
        List<JsonNode> tableEntries = new ArrayList<>();
        JsonNode tablesArr = dbManifest.path("tables");
        if (tablesArr.isArray()) {
            for (JsonNode t : tablesArr) {
                tableEntries.add(t);
            }
        }

        int tablesLoaded = 0;
        long totalRowsLoaded = 0L;

        try (Connection conn = dataSource.getConnection()) {
            DatabaseMetaData meta = conn.getMetaData();
            boolean prevAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try {
                // Step A: Delete existing rows in reverse (child-first) order to satisfy FK constraints
                if (clearExistingRows) {
                    for (int i = tableEntries.size() - 1; i >= 0; i--) {
                        String tableName = tableEntries.get(i).path("tableName").asText("");
                        if (tableName.isBlank()) {
                            continue;
                        }
                        try (Statement st = conn.createStatement()) {
                            st.executeUpdate("DELETE FROM " + quoteIdentifier(meta, tableName));
                        } catch (SQLException e) {
                            // Table may not exist yet in target DB; log and continue
                            logger.debug("[system-import] Skipping DELETE on '{}': {}", tableName, e.getMessage());
                        }
                    }
                }

                // Step B: Insert rows in forward (parent-first) order
                for (JsonNode tableMeta : tableEntries) {
                    String entryPath = tableMeta.path("entryPath").asText("");
                    ZipEntry dumpEntry = zipFile.getEntry(entryPath);
                    if (dumpEntry == null) {
                        continue;
                    }
                    JsonNode dump = objectMapper.readTree(zipFile.getInputStream(dumpEntry));
                    String tableName = dump.path("tableName").asText("");
                    JsonNode columnsNode = dump.path("columns");
                    JsonNode rowsNode = dump.path("rows");
                    if (tableName.isBlank() || !columnsNode.isArray() || !rowsNode.isArray() || rowsNode.isEmpty()) {
                        tablesLoaded++;
                        continue;
                    }

                    List<String> colNames = new ArrayList<>();
                    List<Integer> colTypes = new ArrayList<>();
                    for (JsonNode c : columnsNode) {
                        colNames.add(c.path("name").asText());
                        colTypes.add(c.path("jdbcType").asInt(Types.VARCHAR));
                    }

                    StringBuilder sql = new StringBuilder("INSERT INTO ")
                            .append(quoteIdentifier(meta, tableName)).append(" (");
                    StringBuilder placeholders = new StringBuilder();
                    for (int i = 0; i < colNames.size(); i++) {
                        if (i > 0) {
                            sql.append(", ");
                            placeholders.append(", ");
                        }
                        sql.append(quoteIdentifier(meta, colNames.get(i)));
                        placeholders.append("?");
                    }
                    sql.append(") VALUES (").append(placeholders).append(")");

                    long tableRowCount = 0L;
                    try (PreparedStatement ps = conn.prepareStatement(sql.toString())) {
                        for (JsonNode rowNode : rowsNode) {
                            for (int i = 0; i < colNames.size(); i++) {
                                JsonNode valNode = rowNode.get(colNames.get(i));
                                bindJdbcValue(ps, i + 1, valNode, colTypes.get(i));
                            }
                            ps.addBatch();
                            tableRowCount++;
                        }
                        ps.executeBatch();
                    }
                    tablesLoaded++;
                    totalRowsLoaded += tableRowCount;
                    cb.onLog("[Database]   • " + tableName + ": " + tableRowCount + " row(s) restored");
                }
                conn.commit();
            } catch (Exception ex) {
                try {
                    conn.rollback();
                } catch (SQLException ignored) {
                    // Preserve original exception
                }
                throw ex;
            } finally {
                conn.setAutoCommit(prevAutoCommit);
            }
        }
        return new DbRestoreSummary(tablesLoaded, totalRowsLoaded);
    }

    /**
     * Binds a JSON-encoded JDBC value from an export table dump onto a {@link PreparedStatement}.
     */
    private static void bindJdbcValue(PreparedStatement ps, int index, JsonNode valNode, int jdbcType)
            throws SQLException {
        if (valNode == null || valNode.isNull()) {
            ps.setNull(index, jdbcType);
            return;
        }
        if (valNode.isObject() && valNode.has("__type")) {
            String typeTag = valNode.path("__type").asText("");
            switch (typeTag) {
                case "bytes" -> {
                    byte[] bytes = Base64.getDecoder().decode(valNode.path("base64").asText(""));
                    ps.setBytes(index, bytes);
                    return;
                }
                case "timestamp" -> {
                    Instant inst = Instant.parse(valNode.path("value").asText());
                    ps.setTimestamp(index, Timestamp.from(inst));
                    return;
                }
                case "date" -> {
                    ps.setDate(index, java.sql.Date.valueOf(valNode.path("value").asText()));
                    return;
                }
                case "time" -> {
                    ps.setTime(index, java.sql.Time.valueOf(valNode.path("value").asText()));
                    return;
                }
                case "uuid" -> {
                    ps.setObject(index, UUID.fromString(valNode.path("value").asText()));
                    return;
                }
                default -> {
                    ps.setString(index, valNode.toString());
                    return;
                }
            }
        }
        if (valNode.isBoolean()) {
            ps.setBoolean(index, valNode.asBoolean());
        } else if (valNode.isInt()) {
            ps.setInt(index, valNode.asInt());
        } else if (valNode.isLong()) {
            ps.setLong(index, valNode.asLong());
        } else if (valNode.isFloatingPointNumber()) {
            ps.setDouble(index, valNode.asDouble());
        } else {
            ps.setString(index, valNode.asText());
        }
    }

    /**
     * Reads {@code plugins/plugins-state.json} from the archive if present.
     */
    private Map<String, Boolean> readPluginStates(ZipFile zipFile) throws IOException {
        ZipEntry stateEntry = zipFile.getEntry("plugins/plugins-state.json");
        if (stateEntry == null) {
            return Collections.emptyMap();
        }
        return objectMapper.readValue(
                zipFile.getInputStream(stateEntry),
                new TypeReference<LinkedHashMap<String, Boolean>>() {});
    }

    /**
     * Extracts all regular files under {@code zipPrefix} inside {@code zipFile} into {@code targetDir},
     * enforcing strict normalized path containment against Zip-Slip traversal.
     */
    private int extractPrefix(ZipFile zipFile, String zipPrefix, Path targetDir) throws IOException {
        Path normRoot = targetDir.toAbsolutePath().normalize();
        Files.createDirectories(normRoot);
        int count = 0;
        Enumeration<? extends ZipEntry> entries = zipFile.entries();
        while (entries.hasMoreElements()) {
            ZipEntry entry = entries.nextElement();
            String name = entry.getName();
            if (entry.isDirectory() || !name.startsWith(zipPrefix)) {
                continue;
            }
            validateSafeEntryName(name);
            String rel = name.substring(zipPrefix.length());
            if (rel.isBlank()) {
                continue;
            }
            Path dest = normRoot.resolve(rel).toAbsolutePath().normalize();
            if (!dest.startsWith(normRoot)) {
                throw new SecurityException("Zip-Slip traversal blocked for entry: " + name);
            }
            if (dest.getParent() != null) {
                Files.createDirectories(dest.getParent());
            }
            try (InputStream in = zipFile.getInputStream(entry)) {
                Files.copy(in, dest, StandardCopyOption.REPLACE_EXISTING);
            }
            count++;
        }
        return count;
    }

    /** Rejects absolute paths, drive prefixes, NUL bytes, or parent traversal segments in ZIP entry names. */
    private static void validateSafeEntryName(String entryName) {
        if (entryName == null || entryName.isBlank() || entryName.indexOf('\0') >= 0) {
            throw new SecurityException("Invalid ZIP entry name: " + entryName);
        }
        String normalized = entryName.replace('\\', '/');
        if (normalized.startsWith("/") || normalized.contains(":") || normalized.startsWith("../")
                || normalized.contains("/../") || normalized.equals("..")) {
            throw new SecurityException("Unsafe ZIP entry path blocked: " + entryName);
        }
    }

    /** Computes lowercase hex SHA-256 checksum of a ZIP entry stream. */
    private static String computeEntrySha256(ZipFile zipFile, ZipEntry entry) throws IOException {
        MessageDigest md;
        try {
            md = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable in JVM", e);
        }
        byte[] buf = new byte[16384];
        try (InputStream in = zipFile.getInputStream(entry)) {
            int r;
            while ((r = in.read(buf)) != -1) {
                md.update(buf, 0, r);
            }
        }
        return HexFormat.of().formatHex(md.digest());
    }

    /** Derives the canonical plugin ID from a versioned archive filename like {@code diary-1.0.16.jar}. */
    private static String derivePluginId(String fileName) {
        String base = fileName.replaceFirst("(?i)\\.(jar|zip)$", "");
        return base.replaceFirst("-\\d+(?:\\.\\d+)*(?:-[A-Za-z0-9_.-]+)?$", "");
    }

    /** Quotes a SQL identifier using the JDBC driver's quote character. */
    private static String quoteIdentifier(DatabaseMetaData meta, String ident) throws SQLException {
        String q = meta.getIdentifierQuoteString();
        if (q == null || q.isBlank()) {
            return ident;
        }
        return q + ident.replace(q, q + q) + q;
    }

    /** Best-effort recursive deletion of a temporary staging directory. */
    private static void deleteDirectoryQuietly(Path dir) {
        if (dir == null || !Files.exists(dir)) {
            return;
        }
        try (var walk = Files.walk(dir)) {
            walk.sorted((a, b) -> b.compareTo(a)).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                    // Best-effort cleanup
                }
            });
        } catch (IOException ignored) {
            // Best-effort cleanup
        }
    }

    /**
     * Exception completing the import future when the user explicitly denies the import request
     * inside Nadia's Action Inbox.
     */
    public static final class ImportDeniedException extends RuntimeException {
        /**
         * Constructs a new {@code ImportDeniedException}.
         *
         * @param message explanation message
         */
        public ImportDeniedException(String message) {
            super(message);
        }
    }
}
