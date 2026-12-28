package com.nadia.plugin.export.model;

import java.util.List;
import java.util.Map;

/**
 * Immutable data records describing a Nadia System Export archive ({@code manifest.json}),
 * export selection options, and final execution summaries.
 *
 * <p><b>Format Version:</b> Schema version {@value #SCHEMA_VERSION} is written to the root
 * {@code manifest.json} entry of every generated {@code .zip} archive and validated by the
 * companion {@code system-import} plugin before any restore step executes.</p>
 */
public final class SystemExportManifest {

    /** Current archive schema version written to {@code manifest.json}. */
    public static final String SCHEMA_VERSION = "1.0";

    /** Prevents instantiation of this namespace container class. */
    private SystemExportManifest() {
    }

    /**
     * User-configurable toggles controlling which subsystems are included in an export archive.
     *
     * @param includeSystemSettings whether to export {@code system_setting} entries
     * @param includeConfigFiles    whether to export {@code ~/.nadia} configuration files
     * @param includeDatabase       whether to export all relational database tables
     * @param includePlugins        whether to export plugin archives, enabled states, and {@code plugins/data}
     * @param includeSkills         whether to export {@code ~/.nadia/skills/**}
     * @param includeStaff          whether to export {@code ~/.nadia/staff/**}
     */
    public record ExportOptions(
            boolean includeSystemSettings,
            boolean includeConfigFiles,
            boolean includeDatabase,
            boolean includePlugins,
            boolean includeSkills,
            boolean includeStaff
    ) {
        /**
         * Returns an {@link ExportOptions} instance with every subsystem enabled.
         *
         * @return full-system export options
         */
        public static ExportOptions all() {
            return new ExportOptions(true, true, true, true, true, true);
        }
    }

    /**
     * Root manifest structure serialized to {@code manifest.json} inside the export archive.
     *
     * @param schemaVersion    archive format version (e.g., {@code "1.0"})
     * @param exportedAt       ISO-8601 UTC timestamp when the export was generated
     * @param nadiaVersion     host Nadia application version
     * @param javaVersion      JVM runtime version used during export
     * @param osName           operating system name
     * @param databaseProduct  JDBC database product name (e.g., {@code "PostgreSQL"}, {@code "H2"})
     * @param databaseVersion  JDBC database product version
     * @param options          subsystem inclusion flags used for this export
     * @param settingsCount    number of {@code system_setting} entries exported
     * @param configFileCount  number of configuration files exported under {@code config/}
     * @param databaseTables   ordered list of exported database table names (FK parent-first order)
     * @param databaseRowCount total relational database rows exported across all tables
     * @param pluginCount      number of plugin archives exported under {@code plugins/}
     * @param pluginDataFiles  number of persistent plugin data files exported under {@code plugins/data/}
     * @param skillCount       number of skill directories/files exported under {@code skills/}
     * @param staffCount       number of staff persona directories exported under {@code staff/}
     * @param checksums        map of relative archive entry path to lowercase hex SHA-256 digest
     */
    public record Manifest(
            String schemaVersion,
            String exportedAt,
            String nadiaVersion,
            String javaVersion,
            String osName,
            String databaseProduct,
            String databaseVersion,
            ExportOptions options,
            int settingsCount,
            int configFileCount,
            List<String> databaseTables,
            long databaseRowCount,
            int pluginCount,
            int pluginDataFiles,
            int skillCount,
            int staffCount,
            Map<String, String> checksums
    ) {}

    /**
     * Result returned upon completing a System Export run.
     *
     * @param outputFilePath absolute path to the generated {@code .zip} export archive
     * @param archiveBytes   total size of the generated archive in bytes
     * @param durationMs     total elapsed duration in milliseconds
     * @param manifest       written {@link Manifest} snapshot
     */
    public record ExportResult(
            String outputFilePath,
            long archiveBytes,
            long durationMs,
            Manifest manifest
    ) {}
}
