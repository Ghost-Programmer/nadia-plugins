package com.nadia.plugin.importer.model;

import java.util.List;

/**
 * Immutable data records for inspecting Nadia System Export archives, configuring import options,
 * tracking pending Action Inbox approval requests, and summarizing completed imports.
 */
public final class SystemImportModels {

    /** Supported export archive schema version. */
    public static final String SUPPORTED_SCHEMA_VERSION = "1.0";

    /** Prevents instantiation of this namespace container class. */
    private SystemImportModels() {
    }

    /**
     * User-configurable toggles controlling which subsystems are restored during System Import.
     *
     * @param restoreConfigFiles     whether to restore {@code config/**} into {@code ~/.nadia}
     * @param restoreSystemSettings  whether to restore {@code system-settings.json}
     * @param restoreDatabase        whether to populate relational database tables from {@code database/tables/**}
     * @param clearExistingDbRows    whether to delete existing rows in exported tables before repopulating
     * @param restorePlugins         whether to install plugin archives, apply enabled states, and restore {@code plugins/data}
     * @param restoreSkills          whether to extract {@code skills/**} into {@code ~/.nadia/skills}
     * @param restoreStaff           whether to extract {@code staff/**} into {@code ~/.nadia/staff}
     */
    public record ImportOptions(
            boolean restoreConfigFiles,
            boolean restoreSystemSettings,
            boolean restoreDatabase,
            boolean clearExistingDbRows,
            boolean restorePlugins,
            boolean restoreSkills,
            boolean restoreStaff
    ) {
        /**
         * Returns an {@link ImportOptions} instance with all subsystems enabled.
         *
         * @return full-system import options
         */
        public static ImportOptions all() {
            return new ImportOptions(true, true, true, true, true, true, true);
        }
    }

    /**
     * Summary returned after inspecting and verifying a Nadia System Export {@code .zip} archive.
     *
     * @param archivePath       absolute path to the inspected archive
     * @param archiveBytes      archive file size in bytes
     * @param schemaVersion     archive manifest schema version
     * @param exportedAt        ISO-8601 timestamp when the archive was generated
     * @param nadiaVersion      source Nadia application version
     * @param databaseProduct   source JDBC database product name
     * @param settingsCount     number of system settings in archive
     * @param configFileCount   number of config files in archive
     * @param databaseTables    ordered list of database table names in archive
     * @param databaseRowCount  total database rows in archive
     * @param pluginCount       number of plugin archives in archive
     * @param pluginDataFiles   number of plugin data files in archive
     * @param skillCount        number of skill files in archive
     * @param staffCount        number of staff personas in archive
     * @param checksumsVerified number of archive entries whose SHA-256 checksums passed verification
     */
    public record ArchiveInspection(
            String archivePath,
            long archiveBytes,
            String schemaVersion,
            String exportedAt,
            String nadiaVersion,
            String databaseProduct,
            int settingsCount,
            int configFileCount,
            List<String> databaseTables,
            long databaseRowCount,
            int pluginCount,
            int pluginDataFiles,
            int skillCount,
            int staffCount,
            int checksumsVerified
    ) {
        /**
         * Formats a concise multi-line human-readable summary suitable for Action Inbox approval cards.
         *
         * @return summary text
         */
        public String toSummaryText() {
            return "Archive: " + archivePath + "\n"
                    + "Exported: " + exportedAt + " (Nadia v" + nadiaVersion + ", DB: " + databaseProduct + ")\n"
                    + "Contents: " + settingsCount + " settings, " + configFileCount + " config files, "
                    + databaseTables.size() + " DB tables (" + databaseRowCount + " rows), "
                    + pluginCount + " plugins (" + pluginDataFiles + " data files), "
                    + skillCount + " skill files, " + staffCount + " staff personas\n"
                    + "Integrity: " + checksumsVerified + " SHA-256 checksums verified.";
        }
    }

    /**
     * Final summary produced after an approved System Import completes.
     *
     * @param archivePath          imported archive path
     * @param configFilesRestored  number of configuration files restored
     * @param settingsRestored     number of system settings restored
     * @param databaseTablesLoaded number of database tables populated
     * @param databaseRowsLoaded   total database rows inserted
     * @param pluginsInstalled     number of plugin archives installed
     * @param pluginDataRestored   number of plugin data files restored
     * @param skillFilesRestored   number of skill files restored
     * @param staffFilesRestored   number of staff files restored
     * @param durationMs           total restore execution duration in milliseconds
     */
    public record ImportResult(
            String archivePath,
            int configFilesRestored,
            int settingsRestored,
            int databaseTablesLoaded,
            long databaseRowsLoaded,
            int pluginsInstalled,
            int pluginDataRestored,
            int skillFilesRestored,
            int staffFilesRestored,
            long durationMs
    ) {}
}
