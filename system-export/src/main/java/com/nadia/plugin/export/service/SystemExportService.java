package com.nadia.plugin.export.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginSystemTransferBridge;
import com.nadia.plugin.export.model.SystemExportManifest;
import com.nadia.plugin.export.model.SystemExportManifest.ExportOptions;
import com.nadia.plugin.export.model.SystemExportManifest.ExportResult;
import com.nadia.plugin.export.model.SystemExportManifest.Manifest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Blob;
import java.sql.Clob;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Core export engine for the Nadia <b>System Export</b> plugin.
 *
 * <p><b>Responsibility:</b> Executes a deterministic 7-step export pipeline that packages
 * System Settings, {@code ~/.nadia} configuration files, all relational database tables,
 * installed plugins (and plugin persistent data), procedural skills, and specialist staff personas
 * into a single checksum-verified {@code .zip} archive.</p>
 *
 * <p><b>Threading Model:</b> Stateless and thread-safe per invocation. Designed to run on a
 * background virtual/worker thread while reporting granular step updates to an
 * {@link ExportProgressListener}.</p>
 */
public class SystemExportService {

    /** Step index 0: Inspect host environment and initialize archive. */
    public static final int STEP_INSPECT = 0;
    /** Step index 1: Export persistent System Settings. */
    public static final int STEP_SETTINGS = 1;
    /** Step index 2: Export {@code ~/.nadia} configuration files and backgrounds. */
    public static final int STEP_CONFIG = 2;
    /** Step index 3: Export relational database schema metadata and table rows. */
    public static final int STEP_DATABASE = 3;
    /** Step index 4: Export installed plugins, enabled state, and plugin data. */
    public static final int STEP_PLUGINS = 4;
    /** Step index 5: Export procedural skills ({@code ~/.nadia/skills}). */
    public static final int STEP_SKILLS = 5;
    /** Step index 6: Export specialist staff ({@code ~/.nadia/staff}) and write manifest. */
    public static final int STEP_STAFF_AND_FINALIZE = 6;

    /** Total number of ordered pipeline steps. */
    public static final int TOTAL_STEPS = 7;

    /** Default step labels rendered in the Command-Palette-style progress overlay. */
    public static final List<String> DEFAULT_STEP_TITLES = List.of(
            "Inspect System & Prepare Archive",
            "Export System Settings",
            "Export Configuration Files",
            "Export Relational Database",
            "Export Plugins & Plugin Data",
            "Export Procedural Skills",
            "Export Staff & Finalize Manifest"
    );

    /** SLF4J logger for export pipeline diagnostics. */
    private static final Logger logger = LoggerFactory.getLogger(SystemExportService.class);

    /** Timestamp formatter for default export archive filenames. */
    private static final DateTimeFormatter FILE_TS = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    /** Internal database tables excluded from portable logical dumps. */
    private static final Set<String> EXCLUDED_TABLES = Set.of(
            "flyway_schema_history"
    );

    /** Subdirectories directly under {@code ~/.nadia} excluded from the {@code config/} copy. */
    private static final Set<String> NON_CONFIG_TOP_DIRS = Set.of(
            "plugins", "skills", "staff", "session", "captures", "exports", "tmp", "logs"
    );

    /** JSON serializer configured with pretty printing for readable manifest &amp; table dumps. */
    private final ObjectMapper objectMapper;

    /**
     * Listener notified as each export step starts, progresses, skips, completes, or fails.
     */
    public interface ExportProgressListener {
        /**
         * Invoked when a pipeline step begins execution.
         *
         * @param stepIndex 0-based step index
         * @param detail    initial descriptive status
         */
        default void onStepStarted(int stepIndex, String detail) {}

        /**
         * Invoked when a pipeline step completes successfully.
         *
         * @param stepIndex 0-based step index
         * @param detail    completion summary (e.g., counts and sizes)
         */
        default void onStepCompleted(int stepIndex, String detail) {}

        /**
         * Invoked when a pipeline step is skipped due to user options.
         *
         * @param stepIndex 0-based step index
         * @param detail    reason the step was skipped
         */
        default void onStepSkipped(int stepIndex, String detail) {}

        /**
         * Invoked when a pipeline step encounters an error.
         *
         * @param stepIndex 0-based step index
         * @param error     human-readable error description
         */
        default void onStepFailed(int stepIndex, String error) {}

        /**
         * Invoked to update overall completion fraction ({@code 0.0..1.0}) and headline text.
         *
         * @param fraction   overall completion fraction
         * @param statusText overall status headline
         */
        default void onOverallProgress(double fraction, String statusText) {}

        /**
         * Invoked to emit a live log line into the progress overlay.
         *
         * @param line log text
         */
        default void onLog(String line) {}
    }

    /**
     * Constructs a new {@code SystemExportService}.
     */
    public SystemExportService() {
        this.objectMapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    }

    /**
     * Generates a default timestamped export archive path inside {@code <nadiaHome>/exports/}.
     *
     * @param context host plugin context used to resolve {@code ~/.nadia} and optional override dir
     * @return default output archive {@link Path}
     */
    public static Path buildDefaultExportPath(NadiaPluginContext context) {
        Path baseDir;
        String customDir = context != null
                ? context.getProperty(com.nadia.plugin.export.SystemExportPlugin.PROP_DEFAULT_EXPORT_DIR, "")
                : "";
        if (customDir != null && !customDir.isBlank()) {
            baseDir = Path.of(customDir.trim());
        } else if (context != null && context.getNadiaHomeDir() != null) {
            baseDir = context.getNadiaHomeDir().resolve("exports");
        } else {
            baseDir = Path.of(System.getProperty("user.home", "."), ".nadia", "exports");
        }
        String fileName = "nadia-system-export-" + LocalDateTime.now().format(FILE_TS) + ".zip";
        return baseDir.resolve(fileName);
    }

    /**
     * Executes the full 7-step System Export pipeline into {@code outputZipPath}.
     *
     * @param context       host {@link NadiaPluginContext}
     * @param outputZipPath destination {@code .zip} file path
     * @param options       subsystem inclusion toggles (defaults to {@link ExportOptions#all()} if {@code null})
     * @param listener      optional progress listener (may be {@code null})
     * @return {@link ExportResult} containing archive path, size, duration, and manifest
     * @throws IOException if creating or writing the export archive fails
     */
    public ExportResult exportSystem(
            NadiaPluginContext context,
            Path outputZipPath,
            ExportOptions options,
            ExportProgressListener listener) throws IOException {

        ExportOptions opts = options != null ? options : ExportOptions.all();
        ExportProgressListener cb = listener != null ? listener : new ExportProgressListener() {};
        long startNanos = System.nanoTime();

        Path nadiaHome = (context != null && context.getNadiaHomeDir() != null)
                ? context.getNadiaHomeDir().toAbsolutePath().normalize()
                : Path.of(System.getProperty("user.home", "."), ".nadia").toAbsolutePath().normalize();

        Path targetZip = outputZipPath.toAbsolutePath().normalize();
        if (targetZip.getParent() != null) {
            Files.createDirectories(targetZip.getParent());
        }

        // Write to a sibling temporary file first so failed exports never corrupt an existing archive
        Path tempZip = targetZip.resolveSibling(targetZip.getFileName() + ".tmp");

        PluginSystemTransferBridge bridge = (context != null)
                ? context.getSystemTransferBridge().orElse(null)
                : null;

        Map<String, String> checksums = new LinkedHashMap<>();
        String nadiaVersion = bridge != null ? bridge.getNadiaVersion() : "unknown";
        String dbProduct = "none";
        String dbVersion = "";
        int settingsCount = 0;
        int configFileCount = 0;
        List<String> exportedTables = new ArrayList<>();
        long totalDbRows = 0L;
        int pluginCount = 0;
        int pluginDataFileCount = 0;
        int skillFileCount = 0;
        int staffDirCount = 0;

        int currentStep = STEP_INSPECT;
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(tempZip), StandardCharsets.UTF_8)) {
            // -----------------------------------------------------------------
            // Step 1: Inspect System & Prepare Archive
            // -----------------------------------------------------------------
            cb.onStepStarted(STEP_INSPECT, "Inspecting " + nadiaHome);
            cb.onOverallProgress(0.05, "Inspecting Nadia environment…");
            cb.onLog("[Export] Nadia home: " + nadiaHome);
            cb.onLog("[Export] Target archive: " + targetZip);
            cb.onStepCompleted(STEP_INSPECT, "Nadia v" + nadiaVersion + " · Java " + System.getProperty("java.version"));

            // -----------------------------------------------------------------
            // Step 2: Export System Settings
            // -----------------------------------------------------------------
            currentStep = STEP_SETTINGS;
            if (opts.includeSystemSettings()) {
                cb.onStepStarted(STEP_SETTINGS, "Reading system_setting entries…");
                cb.onOverallProgress(0.18, "Exporting System Settings…");
                Map<String, String> settings = bridge != null
                        ? bridge.getAllSystemSettings()
                        : Collections.emptyMap();
                settingsCount = settings.size();
                byte[] jsonBytes = objectMapper.writeValueAsBytes(settings);
                writeZipBytes(zos, "system-settings.json", jsonBytes, checksums);
                cb.onLog("[Settings] Exported " + settingsCount + " system setting(s).");
                cb.onStepCompleted(STEP_SETTINGS, settingsCount + " setting(s)");
            } else {
                cb.onStepSkipped(STEP_SETTINGS, "Excluded by user option");
            }

            // -----------------------------------------------------------------
            // Step 3: Export Configuration Files
            // -----------------------------------------------------------------
            currentStep = STEP_CONFIG;
            if (opts.includeConfigFiles()) {
                cb.onStepStarted(STEP_CONFIG, "Packaging ~/.nadia configuration files…");
                cb.onOverallProgress(0.32, "Exporting Configuration Files…");
                configFileCount = exportConfigFiles(nadiaHome, tempZip, targetZip, zos, checksums, cb);
                cb.onLog("[Config] Exported " + configFileCount + " configuration file(s).");
                cb.onStepCompleted(STEP_CONFIG, configFileCount + " config file(s)");
            } else {
                cb.onStepSkipped(STEP_CONFIG, "Excluded by user option");
            }

            // -----------------------------------------------------------------
            // Step 4: Export Relational Database
            // -----------------------------------------------------------------
            currentStep = STEP_DATABASE;
            if (opts.includeDatabase()) {
                cb.onStepStarted(STEP_DATABASE, "Connecting to Nadia DataSource…");
                cb.onOverallProgress(0.48, "Exporting Relational Database…");
                Optional<DataSource> dsOpt = bridge != null ? bridge.getDataSource() : Optional.empty();
                if (dsOpt.isPresent()) {
                    DatabaseExportSummary dbSummary = exportDatabase(dsOpt.get(), zos, checksums, cb);
                    dbProduct = dbSummary.productName();
                    dbVersion = dbSummary.productVersion();
                    exportedTables.addAll(dbSummary.tables());
                    totalDbRows = dbSummary.totalRows();
                    cb.onLog("[Database] Exported " + exportedTables.size() + " table(s), "
                            + totalDbRows + " row(s) from " + dbProduct + ".");
                    cb.onStepCompleted(STEP_DATABASE,
                            exportedTables.size() + " table(s) · " + totalDbRows + " row(s) (" + dbProduct + ")");
                } else {
                    cb.onLog("[Database] No active DataSource available; skipping DB dump.");
                    cb.onStepCompleted(STEP_DATABASE, "No active DataSource (0 tables)");
                }
            } else {
                cb.onStepSkipped(STEP_DATABASE, "Excluded by user option");
            }

            // -----------------------------------------------------------------
            // Step 5: Export Plugins & Plugin Data
            // -----------------------------------------------------------------
            currentStep = STEP_PLUGINS;
            if (opts.includePlugins()) {
                cb.onStepStarted(STEP_PLUGINS, "Packaging plugin archives, states, and data…");
                cb.onOverallProgress(0.66, "Exporting Plugins & Plugin Data…");
                Path pluginsDir = nadiaHome.resolve("plugins");
                Map<String, Boolean> pluginStates = bridge != null
                        ? bridge.getInstalledPluginStates()
                        : Collections.emptyMap();
                writeZipBytes(zos, "plugins/plugins-state.json",
                        objectMapper.writeValueAsBytes(pluginStates), checksums);

                if (Files.isDirectory(pluginsDir)) {
                    try (var stream = Files.list(pluginsDir)) {
                        List<Path> archives = stream
                                .filter(Files::isRegularFile)
                                .filter(p -> {
                                    String lower = p.getFileName().toString().toLowerCase(Locale.ROOT);
                                    return lower.endsWith(".jar") || lower.endsWith(".zip");
                                })
                                .sorted()
                                .toList();
                        for (Path archive : archives) {
                            String entryPath = "plugins/" + archive.getFileName();
                            writeZipFile(zos, entryPath, archive, checksums);
                            pluginCount++;
                        }
                    }
                    Path pluginDataDir = pluginsDir.resolve("data");
                    if (Files.isDirectory(pluginDataDir)) {
                        pluginDataFileCount = writeDirectoryRecursive(
                                pluginDataDir, "plugins/data", zos, checksums, Set.of(tempZip, targetZip));
                    }
                }
                cb.onLog("[Plugins] Exported " + pluginCount + " plugin archive(s) and "
                        + pluginDataFileCount + " plugin data file(s).");
                cb.onStepCompleted(STEP_PLUGINS,
                        pluginCount + " plugin(s) · " + pluginDataFileCount + " data file(s)");
            } else {
                cb.onStepSkipped(STEP_PLUGINS, "Excluded by user option");
            }

            // -----------------------------------------------------------------
            // Step 6: Export Procedural Skills
            // -----------------------------------------------------------------
            currentStep = STEP_SKILLS;
            if (opts.includeSkills()) {
                cb.onStepStarted(STEP_SKILLS, "Packaging ~/.nadia/skills…");
                cb.onOverallProgress(0.80, "Exporting Procedural Skills…");
                Path skillsDir = nadiaHome.resolve("skills");
                if (Files.isDirectory(skillsDir)) {
                    skillFileCount = writeDirectoryRecursive(
                            skillsDir, "skills", zos, checksums, Set.of(tempZip, targetZip));
                }
                cb.onLog("[Skills] Exported " + skillFileCount + " skill file(s).");
                cb.onStepCompleted(STEP_SKILLS, skillFileCount + " skill file(s)");
            } else {
                cb.onStepSkipped(STEP_SKILLS, "Excluded by user option");
            }

            // -----------------------------------------------------------------
            // Step 7: Export Staff & Finalize Manifest
            // -----------------------------------------------------------------
            currentStep = STEP_STAFF_AND_FINALIZE;
            cb.onStepStarted(STEP_STAFF_AND_FINALIZE, "Packaging ~/.nadia/staff and writing manifest…");
            cb.onOverallProgress(0.92, "Exporting Staff & Finalizing Archive…");
            int staffFileCount = 0;
            if (opts.includeStaff()) {
                Path staffDir = nadiaHome.resolve("staff");
                if (Files.isDirectory(staffDir)) {
                    try (var stream = Files.list(staffDir)) {
                        staffDirCount = (int) stream.filter(Files::isDirectory).count();
                    }
                    staffFileCount = writeDirectoryRecursive(
                            staffDir, "staff", zos, checksums, Set.of(tempZip, targetZip));
                }
                cb.onLog("[Staff] Exported " + staffDirCount + " staff persona(s) ("
                        + staffFileCount + " file(s)).");
            }

            Manifest manifest = new Manifest(
                    SystemExportManifest.SCHEMA_VERSION,
                    Instant.now().toString(),
                    nadiaVersion,
                    System.getProperty("java.version", "unknown"),
                    System.getProperty("os.name", "unknown"),
                    dbProduct,
                    dbVersion,
                    opts,
                    settingsCount,
                    configFileCount,
                    List.copyOf(exportedTables),
                    totalDbRows,
                    pluginCount,
                    pluginDataFileCount,
                    skillFileCount,
                    staffDirCount,
                    Collections.unmodifiableMap(checksums)
            );
            // Write manifest.json last so it contains SHA-256 checksums for every preceding entry
            byte[] manifestBytes = objectMapper.writeValueAsBytes(manifest);
            ZipEntry manifestEntry = new ZipEntry("manifest.json");
            zos.putNextEntry(manifestEntry);
            zos.write(manifestBytes);
            zos.closeEntry();
            zos.finish();

            // Atomically replace target archive once the ZIP stream has flushed cleanly
            Files.move(tempZip, targetZip, StandardCopyOption.REPLACE_EXISTING);

            long archiveSize = Files.size(targetZip);
            long elapsedMs = Math.max(1L, (System.nanoTime() - startNanos) / 1_000_000L);
            cb.onStepCompleted(STEP_STAFF_AND_FINALIZE,
                    staffDirCount + " staff · " + checksums.size() + " checksums · " + formatBytes(archiveSize));
            cb.onOverallProgress(1.0, "System Export Complete (" + formatBytes(archiveSize) + ")");
            cb.onLog("[Export] Archive saved: " + targetZip + " (" + formatBytes(archiveSize) + ", " + elapsedMs + " ms)");

            if (context != null) {
                context.publishActionInboxNotification(
                        "SUCCESS",
                        "System Export",
                        "System Export Completed",
                        "Saved " + targetZip.getFileName() + " (" + formatBytes(archiveSize)
                                + "): " + settingsCount + " settings, " + configFileCount + " config files, "
                                + exportedTables.size() + " DB tables (" + totalDbRows + " rows), "
                                + pluginCount + " plugins, " + skillFileCount + " skill files, "
                                + staffDirCount + " staff personas.",
                        "system-export"
                );
            }

            return new ExportResult(targetZip.toString(), archiveSize, elapsedMs, manifest);
        } catch (Exception e) {
            cb.onStepFailed(currentStep, e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
            cb.onLog("[Export] ERROR: " + e.getMessage());
            try {
                Files.deleteIfExists(tempZip);
            } catch (IOException ignored) {
                // Best-effort cleanup of incomplete temporary archive
            }
            if (e instanceof IOException ioe) {
                throw ioe;
            }
            throw new IOException("System Export failed: " + e.getMessage(), e);
        }
    }

    /**
     * Exports top-level configuration files under {@code ~/.nadia} (e.g., {@code nadia.properties},
     * {@code mcp_config.json}, {@code mcp_oauth_tokens.json}, {@code SOUL.md}, {@code typography.css},
     * {@code screen_targets.json}) and custom {@code backgrounds/} assets into {@code config/}.
     *
     * @param nadiaHome  root {@code ~/.nadia} directory
     * @param tempZip    in-progress temporary zip path to exclude
     * @param targetZip  final target zip path to exclude
     * @param zos        active zip output stream
     * @param checksums  checksum accumulator
     * @param cb         progress listener
     * @return total number of configuration files written
     * @throws IOException if reading any config file fails
     */
    private int exportConfigFiles(
            Path nadiaHome,
            Path tempZip,
            Path targetZip,
            ZipOutputStream zos,
            Map<String, String> checksums,
            ExportProgressListener cb) throws IOException {
        if (!Files.isDirectory(nadiaHome)) {
            return 0;
        }
        int count = 0;
        Set<Path> excluded = Set.of(tempZip, targetZip);
        try (var stream = Files.list(nadiaHome)) {
            List<Path> entries = stream.sorted().toList();
            for (Path p : entries) {
                Path norm = p.toAbsolutePath().normalize();
                if (excluded.contains(norm)) {
                    continue;
                }
                String name = p.getFileName().toString();
                // Skip transient live typography CSS files regenerated on each launch
                if (name.startsWith("typography_live_") && name.endsWith(".css")) {
                    continue;
                }
                if (Files.isRegularFile(p)) {
                    writeZipFile(zos, "config/" + name, p, checksums);
                    count++;
                } else if (Files.isDirectory(p) && !NON_CONFIG_TOP_DIRS.contains(name.toLowerCase(Locale.ROOT))) {
                    // Include config subdirectories such as backgrounds/
                    count += writeDirectoryRecursive(p, "config/" + name, zos, checksums, excluded);
                }
            }
        }
        return count;
    }

    /**
     * Summary returned by {@link #exportDatabase}.
     */
    private record DatabaseExportSummary(
            String productName,
            String productVersion,
            List<String> tables,
            long totalRows
    ) {}

    /**
     * Dynamically enumerates all user/application tables in {@code dataSource}, orders them in
     * foreign-key parent-first order, and writes {@code database/db-manifest.json} plus per-table
     * JSON files under {@code database/tables/<table>.json}.
     *
     * @param dataSource active JDBC {@link DataSource}
     * @param zos        zip output stream
     * @param checksums  checksum accumulator
     * @param cb         progress listener
     * @return database export summary
     * @throws IOException  if writing JSON entries fails
     * @throws SQLException if JDBC metadata or query execution fails
     */
    private DatabaseExportSummary exportDatabase(
            DataSource dataSource,
            ZipOutputStream zos,
            Map<String, String> checksums,
            ExportProgressListener cb) throws IOException, SQLException {

        try (Connection conn = dataSource.getConnection()) {
            DatabaseMetaData meta = conn.getMetaData();
            String productName = safeStr(meta.getDatabaseProductName(), "UnknownDB");
            String productVersion = safeStr(meta.getDatabaseProductVersion(), "");
            String catalog = conn.getCatalog();
            String schema = resolveDefaultSchema(conn, productName);

            List<String> discoveredTables = new ArrayList<>();
            try (ResultSet rs = meta.getTables(catalog, schema, "%", new String[]{"TABLE"})) {
                while (rs.next()) {
                    String tableSchema = rs.getString("TABLE_SCHEM");
                    String tableName = rs.getString("TABLE_NAME");
                    if (tableName == null || tableName.isBlank()) {
                        continue;
                    }
                    if (isSystemSchema(tableSchema) || EXCLUDED_TABLES.contains(tableName.toLowerCase(Locale.ROOT))) {
                        continue;
                    }
                    discoveredTables.add(tableName);
                }
            }

            List<String> orderedTables = sortTablesByForeignKeys(meta, catalog, schema, discoveredTables);
            List<Map<String, Object>> tableSummaries = new ArrayList<>();
            long totalRows = 0L;

            for (String tableName : orderedTables) {
                Map<String, Object> tableDump = dumpTable(conn, meta, catalog, schema, tableName);
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> rows = (List<Map<String, Object>>) tableDump.get("rows");
                int rowCount = rows != null ? rows.size() : 0;
                totalRows += rowCount;

                String entryName = "database/tables/" + tableName.toLowerCase(Locale.ROOT) + ".json";
                writeZipBytes(zos, entryName, objectMapper.writeValueAsBytes(tableDump), checksums);

                Map<String, Object> summary = new LinkedHashMap<>();
                summary.put("tableName", tableName);
                summary.put("entryPath", entryName);
                summary.put("rowCount", rowCount);
                tableSummaries.add(summary);
                cb.onLog("[Database]   • " + tableName + ": " + rowCount + " row(s)");
            }

            Map<String, Object> dbManifest = new LinkedHashMap<>();
            dbManifest.put("databaseProduct", productName);
            dbManifest.put("databaseVersion", productVersion);
            dbManifest.put("tableOrder", orderedTables);
            dbManifest.put("tables", tableSummaries);
            dbManifest.put("totalRows", totalRows);
            writeZipBytes(zos, "database/db-manifest.json",
                    objectMapper.writeValueAsBytes(dbManifest), checksums);

            return new DatabaseExportSummary(productName, productVersion, orderedTables, totalRows);
        }
    }

    /**
     * Dumps column metadata, primary keys, and typed rows for a single relational table.
     */
    private Map<String, Object> dumpTable(
            Connection conn,
            DatabaseMetaData meta,
            String catalog,
            String schema,
            String tableName) throws SQLException {

        List<String> primaryKeys = new ArrayList<>();
        try (ResultSet pkRs = meta.getPrimaryKeys(catalog, schema, tableName)) {
            while (pkRs.next()) {
                String col = pkRs.getString("COLUMN_NAME");
                if (col != null) {
                    primaryKeys.add(col);
                }
            }
        } catch (SQLException ignored) {
            // Some embedded drivers omit PK metadata for certain views/tables
        }

        List<Map<String, Object>> columns = new ArrayList<>();
        List<Map<String, Object>> rows = new ArrayList<>();
        String quotedTable = quoteIdentifier(meta, tableName);

        try (Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT * FROM " + quotedTable)) {
            ResultSetMetaData rsMeta = rs.getMetaData();
            int colCount = rsMeta.getColumnCount();
            for (int i = 1; i <= colCount; i++) {
                Map<String, Object> colDef = new LinkedHashMap<>();
                colDef.put("name", rsMeta.getColumnName(i));
                colDef.put("jdbcType", rsMeta.getColumnType(i));
                colDef.put("typeName", rsMeta.getColumnTypeName(i));
                columns.add(colDef);
            }
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                for (int i = 1; i <= colCount; i++) {
                    String colName = rsMeta.getColumnName(i);
                    Object raw = rs.getObject(i);
                    row.put(colName, encodeJdbcValue(raw));
                }
                rows.add(row);
            }
        }

        Map<String, Object> tableDump = new LinkedHashMap<>();
        tableDump.put("tableName", tableName);
        tableDump.put("primaryKeys", primaryKeys);
        tableDump.put("columns", columns);
        tableDump.put("rowCount", rows.size());
        tableDump.put("rows", rows);
        return tableDump;
    }

    /**
     * Converts a JDBC column value into a portable JSON-serializable representation, tagging
     * binary, temporal, and UUID values so {@code system-import} can faithfully reconstruct them.
     */
    private Object encodeJdbcValue(Object raw) throws SQLException {
        if (raw == null) {
            return null;
        }
        if (raw instanceof byte[] bytes) {
            Map<String, Object> tagged = new LinkedHashMap<>();
            tagged.put("__type", "bytes");
            tagged.put("base64", Base64.getEncoder().encodeToString(bytes));
            return tagged;
        }
        if (raw instanceof Blob blob) {
            byte[] bytes = blob.getBytes(1L, (int) blob.length());
            Map<String, Object> tagged = new LinkedHashMap<>();
            tagged.put("__type", "bytes");
            tagged.put("base64", Base64.getEncoder().encodeToString(bytes));
            return tagged;
        }
        if (raw instanceof Clob clob) {
            return clob.getSubString(1L, (int) clob.length());
        }
        if (raw instanceof Timestamp ts) {
            Map<String, Object> tagged = new LinkedHashMap<>();
            tagged.put("__type", "timestamp");
            tagged.put("value", ts.toInstant().toString());
            return tagged;
        }
        if (raw instanceof java.sql.Date sqlDate) {
            Map<String, Object> tagged = new LinkedHashMap<>();
            tagged.put("__type", "date");
            tagged.put("value", sqlDate.toString());
            return tagged;
        }
        if (raw instanceof java.sql.Time sqlTime) {
            Map<String, Object> tagged = new LinkedHashMap<>();
            tagged.put("__type", "time");
            tagged.put("value", sqlTime.toString());
            return tagged;
        }
        if (raw instanceof UUID uuid) {
            Map<String, Object> tagged = new LinkedHashMap<>();
            tagged.put("__type", "uuid");
            tagged.put("value", uuid.toString());
            return tagged;
        }
        if (raw instanceof Number || raw instanceof Boolean || raw instanceof String) {
            return raw;
        }
        // Fallback for vendor-specific types (e.g. PGobject / pgvector) serialized cleanly as strings
        return raw.toString();
    }

    /**
     * Computes a parent-first topological ordering of {@code tables} using JDBC foreign-key metadata
     * so importing rows respects referential integrity constraints.
     */
    private List<String> sortTablesByForeignKeys(
            DatabaseMetaData meta,
            String catalog,
            String schema,
            List<String> tables) {
        Map<String, String> canonicalByLower = new LinkedHashMap<>();
        for (String t : tables) {
            canonicalByLower.put(t.toLowerCase(Locale.ROOT), t);
        }
        Map<String, Set<String>> parentsOf = new LinkedHashMap<>();
        Map<String, Set<String>> childrenOf = new LinkedHashMap<>();
        for (String t : tables) {
            parentsOf.put(t, new LinkedHashSet<>());
            childrenOf.put(t, new LinkedHashSet<>());
        }
        for (String child : tables) {
            try (ResultSet fkRs = meta.getImportedKeys(catalog, schema, child)) {
                while (fkRs.next()) {
                    String pkTable = fkRs.getString("PKTABLE_NAME");
                    if (pkTable == null) {
                        continue;
                    }
                    String parent = canonicalByLower.get(pkTable.toLowerCase(Locale.ROOT));
                    if (parent != null && !parent.equals(child)) {
                        parentsOf.get(child).add(parent);
                        childrenOf.get(parent).add(child);
                    }
                }
            } catch (SQLException ignored) {
                // Proceed with best-effort ordering if driver lacks FK metadata
            }
        }

        // Kahn's algorithm for topological sort; breaks cycles deterministically in alphabetical order
        Map<String, Integer> inDegree = new HashMap<>();
        Deque<String> ready = new ArrayDeque<>();
        for (String t : tables) {
            int deg = parentsOf.get(t).size();
            inDegree.put(t, deg);
            if (deg == 0) {
                ready.add(t);
            }
        }
        List<String> ordered = new ArrayList<>(tables.size());
        while (!ready.isEmpty()) {
            String cur = ready.poll();
            ordered.add(cur);
            for (String child : childrenOf.get(cur)) {
                int next = inDegree.get(child) - 1;
                inDegree.put(child, next);
                if (next == 0) {
                    ready.add(child);
                }
            }
        }
        // Append any remaining cyclic tables so nothing is ever dropped
        for (String t : tables) {
            if (!ordered.contains(t)) {
                ordered.add(t);
            }
        }
        return ordered;
    }

    /**
     * Resolves the default application schema for the active JDBC connection.
     */
    private static String resolveDefaultSchema(Connection conn, String productName) {
        try {
            String current = conn.getSchema();
            if (current != null && !current.isBlank()) {
                return current;
            }
        } catch (SQLException | AbstractMethodError ignored) {
            // Fall back to vendor conventions below
        }
        String lower = productName.toLowerCase(Locale.ROOT);
        if (lower.contains("postgres")) {
            return "public";
        }
        if (lower.contains("h2")) {
            return "PUBLIC";
        }
        return null;
    }

    /**
     * Checks whether a JDBC schema name belongs to a built-in database system catalog.
     */
    private static boolean isSystemSchema(String schemaName) {
        if (schemaName == null || schemaName.isBlank()) {
            return false;
        }
        String lower = schemaName.toLowerCase(Locale.ROOT);
        return lower.equals("information_schema")
                || lower.equals("pg_catalog")
                || lower.equals("pg_toast")
                || lower.equals("sys")
                || lower.equals("mysql")
                || lower.equals("performance_schema");
    }

    /**
     * Quotes a SQL table identifier using the JDBC driver's identifier quote string.
     */
    private static String quoteIdentifier(DatabaseMetaData meta, String ident) throws SQLException {
        String q = meta.getIdentifierQuoteString();
        if (q == null || q.isBlank()) {
            return ident;
        }
        return q + ident.replace(q, q + q) + q;
    }

    /**
     * Recursively copies all files under {@code sourceDir} into {@code zos} prefixed with
     * {@code zipPrefix}, recording SHA-256 checksums for every entry.
     */
    private int writeDirectoryRecursive(
            Path sourceDir,
            String zipPrefix,
            ZipOutputStream zos,
            Map<String, String> checksums,
            Set<Path> excludedPaths) throws IOException {
        int[] count = {0};
        Path root = sourceDir.toAbsolutePath().normalize();
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Path norm = file.toAbsolutePath().normalize();
                if (excludedPaths.contains(norm)) {
                    return FileVisitResult.CONTINUE;
                }
                String rel = root.relativize(norm).toString().replace('\\', '/');
                String entryName = zipPrefix + "/" + rel;
                writeZipFile(zos, entryName, norm, checksums);
                count[0]++;
                return FileVisitResult.CONTINUE;
            }
        });
        return count[0];
    }

    /**
     * Writes an in-memory byte array into {@code zos} and stores its SHA-256 hex checksum.
     */
    private void writeZipBytes(
            ZipOutputStream zos,
            String entryName,
            byte[] content,
            Map<String, String> checksums) throws IOException {
        ZipEntry entry = new ZipEntry(entryName);
        zos.putNextEntry(entry);
        zos.write(content);
        zos.closeEntry();
        checksums.put(entryName, sha256Hex(content));
    }

    /**
     * Streams a local file into {@code zos} while computing its SHA-256 hex checksum on the fly.
     */
    private void writeZipFile(
            ZipOutputStream zos,
            String entryName,
            Path file,
            Map<String, String> checksums) throws IOException {
        MessageDigest digest = newSha256();
        ZipEntry entry = new ZipEntry(entryName);
        zos.putNextEntry(entry);
        byte[] buffer = new byte[16384];
        try (InputStream in = Files.newInputStream(file)) {
            int read;
            while ((read = in.read(buffer)) != -1) {
                zos.write(buffer, 0, read);
                digest.update(buffer, 0, read);
            }
        }
        zos.closeEntry();
        checksums.put(entryName, HexFormat.of().formatHex(digest.digest()));
    }

    /** Computes lowercase hex SHA-256 digest for a byte array. */
    private static String sha256Hex(byte[] bytes) {
        MessageDigest md = newSha256();
        md.update(bytes);
        return HexFormat.of().formatHex(md.digest());
    }

    /** Instantiates a SHA-256 {@link MessageDigest}. */
    private static MessageDigest newSha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable in JVM", e);
        }
    }

    /** Returns {@code value} when non-blank, otherwise {@code fallback}. */
    private static String safeStr(String value, String fallback) {
        return (value != null && !value.isBlank()) ? value : fallback;
    }

    /** Formats a byte count into a human-readable B / KB / MB / GB string. */
    public static String formatBytes(long bytes) {
        if (bytes < 1024L) {
            return bytes + " B";
        }
        double kb = bytes / 1024.0;
        if (kb < 1024.0) {
            return String.format(Locale.US, "%.1f KB", kb);
        }
        double mb = kb / 1024.0;
        if (mb < 1024.0) {
            return String.format(Locale.US, "%.2f MB", mb);
        }
        return String.format(Locale.US, "%.2f GB", mb / 1024.0);
    }
}
