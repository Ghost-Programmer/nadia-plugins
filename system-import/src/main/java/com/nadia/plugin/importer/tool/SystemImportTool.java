package com.nadia.plugin.importer.tool;

import com.nadia.app.annotation.NadiaTool;
import com.nadia.app.annotation.NadiaToolParam;
import com.nadia.app.annotation.ToolRiskLevel;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaToolExtension;
import com.nadia.plugin.importer.SystemImportPlugin;
import com.nadia.plugin.importer.model.SystemImportModels.ArchiveInspection;
import com.nadia.plugin.importer.model.SystemImportModels.ImportOptions;
import com.nadia.plugin.importer.service.SystemImportService;
import org.pf4j.Extension;

import java.nio.file.Path;

/**
 * PF4J {@link NadiaToolExtension} exposing declarative {@code inspectSystemExportArchive} and
 * {@code importSystemBackup} agent tools.
 *
 * <p><b>Governance:</b> {@code importSystemBackup} ALWAYS routes through Nadia's Action Inbox HITL
 * approval gate and never mutates system state until the user clicks <b>Approve</b>.</p>
 */
@Extension
public class SystemImportTool implements NadiaToolExtension {

    /** Shared import service instance. */
    private final SystemImportService importService = new SystemImportService();

    /**
     * Inspects a Nadia System Export {@code .zip} archive and verifies all SHA-256 checksums
     * without making any changes to the system.
     *
     * @param archivePath path to the {@code .zip} export archive
     * @return human-readable archive summary or validation error
     */
    @NadiaTool(
            name = "inspectSystemExportArchive",
            description = "Inspect and verify SHA-256 checksums of a Nadia System Export archive (.zip) without modifying any system state.",
            riskLevel = ToolRiskLevel.READ_ONLY
    )
    public String inspectSystemExportArchive(
            @NadiaToolParam(description = "Absolute path to the Nadia System Export .zip file.", required = true)
            String archivePath) {
        if (archivePath == null || archivePath.isBlank()) {
            return "Error: archivePath is required.";
        }
        try {
            ArchiveInspection info = importService.inspectArchive(Path.of(archivePath.trim()));
            return "Archive verified successfully:\n" + info.toSummaryText();
        } catch (Exception e) {
            return "Archive validation failed: " + e.getMessage();
        }
    }

    /**
     * Validates a Nadia System Export archive and submits an Action Inbox approval request to
     * restore System Settings, configuration files, database, plugins, skills, and staff.
     *
     * @param archivePath path to the {@code .zip} export archive
     * @return confirmation that the Action Inbox approval request was queued
     */
    @NadiaTool(
            name = "importSystemBackup",
            description = "Validate a Nadia System Export archive (.zip) and submit a mandatory Action Inbox approval request to restore configuration, database, plugins, skills, and staff.",
            riskLevel = ToolRiskLevel.LOCAL_MUTATION
    )
    public String importSystemBackup(
            @NadiaToolParam(description = "Absolute path to the Nadia System Export .zip file.", required = true)
            String archivePath) {
        if (archivePath == null || archivePath.isBlank()) {
            return "Error: archivePath is required.";
        }
        NadiaPluginContext ctx = SystemImportPlugin.getActiveContext();
        if (ctx == null) {
            return "Error: System Import plugin context is not active.";
        }
        try {
            Path path = Path.of(archivePath.trim());
            ArchiveInspection info = importService.inspectArchive(path);
            importService.requestApprovalAndImport(ctx, path, ImportOptions.all(), null);
            ctx.openActionInbox();
            return "System Import approval request submitted to the Action Inbox.\n"
                    + info.toSummaryText() + "\n"
                    + "Please click Approve or Deny in Nadia's Action Inbox to proceed.";
        } catch (Exception e) {
            return "System Import request failed: " + e.getMessage();
        }
    }
}
