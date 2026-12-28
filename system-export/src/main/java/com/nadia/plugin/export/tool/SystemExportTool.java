package com.nadia.plugin.export.tool;

import com.nadia.app.annotation.NadiaTool;
import com.nadia.app.annotation.NadiaToolParam;
import com.nadia.app.annotation.ToolRiskLevel;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaToolExtension;
import com.nadia.plugin.export.SystemExportPlugin;
import com.nadia.plugin.export.model.SystemExportManifest.ExportOptions;
import com.nadia.plugin.export.model.SystemExportManifest.ExportResult;
import com.nadia.plugin.export.service.SystemExportService;
import org.pf4j.Extension;

import java.nio.file.Path;

/**
 * PF4J {@link NadiaToolExtension} exposing the declarative {@code exportSystemBackup} agent tool
 * so Nadia and specialist staff can trigger a full verified System Export programmatically.
 *
 * <p><b>Threading Model:</b> Tool methods are invoked on Spring AI / agent worker threads.</p>
 */
@Extension
public class SystemExportTool implements NadiaToolExtension {

    /** Shared export engine instance. */
    private final SystemExportService exportService = new SystemExportService();

    /**
     * Generates a complete Nadia System Export archive containing System Settings, configuration
     * files, relational database tables, plugins, skills, and staff personas.
     *
     * @param outputPath optional target {@code .zip} file path (uses {@code ~/.nadia/exports/} when blank)
     * @return human-readable export summary including archive path, size, and item counts
     */
    @NadiaTool(
            name = "exportSystemBackup",
            description = "Generate a complete SHA-256 verified Nadia System Export archive (.zip) "
                    + "containing all System Settings, ~/.nadia configuration files, relational database tables, "
                    + "installed plugins and plugin data, procedural skills, and specialist staff personas.",
            riskLevel = ToolRiskLevel.LOCAL_MUTATION
    )
    public String exportSystemBackup(
            @NadiaToolParam(
                    description = "Optional output .zip file path. Leave blank to use the default timestamped archive in ~/.nadia/exports/.",
                    required = false)
            String outputPath) {
        NadiaPluginContext ctx = SystemExportPlugin.getActiveContext();
        Path target = (outputPath != null && !outputPath.isBlank())
                ? Path.of(outputPath.trim())
                : SystemExportService.buildDefaultExportPath(ctx);
        try {
            ExportResult res = exportService.exportSystem(ctx, target, ExportOptions.all(), null);
            var m = res.manifest();
            return "System Export succeeded: " + res.outputFilePath()
                    + " (" + SystemExportService.formatBytes(res.archiveBytes()) + ", " + res.durationMs() + " ms)\n"
                    + "- Settings: " + m.settingsCount() + "\n"
                    + "- Config files: " + m.configFileCount() + "\n"
                    + "- Database: " + m.databaseTables().size() + " table(s), " + m.databaseRowCount() + " row(s) (" + m.databaseProduct() + ")\n"
                    + "- Plugins: " + m.pluginCount() + " archive(s), " + m.pluginDataFiles() + " data file(s)\n"
                    + "- Skills: " + m.skillCount() + " file(s)\n"
                    + "- Staff: " + m.staffCount() + " persona(s)";
        } catch (Exception e) {
            return "System Export failed: " + e.getMessage();
        }
    }
}
