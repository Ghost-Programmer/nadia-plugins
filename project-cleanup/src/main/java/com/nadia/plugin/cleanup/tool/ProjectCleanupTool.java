package com.nadia.plugin.cleanup.tool;

import com.nadia.app.annotation.NadiaTool;
import com.nadia.app.annotation.NadiaToolParam;
import com.nadia.app.annotation.ToolRiskLevel;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaToolExtension;
import com.nadia.plugin.cleanup.ProjectCleanupPlugin;
import com.nadia.plugin.cleanup.model.CleanupModels.AccessSortOrder;
import com.nadia.plugin.cleanup.model.CleanupModels.CleanupDirectoryEntry;
import com.nadia.plugin.cleanup.model.CleanupModels.CleanupFileEntry;
import com.nadia.plugin.cleanup.model.CleanupModels.DeletionResult;
import com.nadia.plugin.cleanup.model.CleanupModels.ProjectScanResult;
import com.nadia.plugin.cleanup.service.ProjectCleanupService;
import org.pf4j.Extension;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * PF4J {@link NadiaToolExtension} exposing declarative {@code listProjectFilesForCleanup} and
 * {@code deleteProjectCleanupItems} agent tools.
 */
@Extension
public class ProjectCleanupTool implements NadiaToolExtension {

    /** Shared cleanup service instance. */
    private final ProjectCleanupService cleanupService = new ProjectCleanupService();

    /**
     * Scans Nadia's Project Files ({@code ~/.nadia/session}), returning directories sorted by date
     * last accessed and files with their created, modified, and last-accessed timestamps.
     *
     * @param newestFirst whether to sort directories newest-accessed-first (defaults to oldest-first)
     * @return formatted report of project directories and files
     */
    @NadiaTool(
            name = "listProjectFilesForCleanup",
            description = "List directories and files in Nadia Project Files (~/.nadia/session), sorting directories by date last accessed and displaying created and modified timestamps for files.",
            riskLevel = ToolRiskLevel.READ_ONLY
    )
    public String listProjectFilesForCleanup(
            @NadiaToolParam(description = "Set true to sort directories newest-accessed-first; false (default) sorts oldest-accessed-first.", required = false)
            Boolean newestFirst) {
        NadiaPluginContext ctx = ProjectCleanupPlugin.getActiveContext();
        Path root = cleanupService.resolveSessionProjectsRoot(ctx);
        AccessSortOrder order = Boolean.TRUE.equals(newestFirst)
                ? AccessSortOrder.NEWEST_FIRST
                : AccessSortOrder.OLDEST_FIRST;
        try {
            ProjectScanResult scan = cleanupService.scanProjectFiles(root, order);
            StringBuilder sb = new StringBuilder();
            sb.append("Project Files Root: ").append(scan.rootDir())
                    .append(" (").append(scan.directories().size()).append(" folders, ")
                    .append(scan.files().size()).append(" files, ")
                    .append(ProjectCleanupService.formatBytes(scan.totalBytes())).append(")\n\n");
            sb.append("Directories (sorted by last accessed - ").append(order).append("):\n");
            for (CleanupDirectoryEntry d : scan.directories()) {
                sb.append(" - ").append(d.relativePath())
                        .append(" | lastAccessed=").append(d.lastAccessedAt())
                        .append(" | files=").append(d.directFileCount())
                        .append(" | size=").append(ProjectCleanupService.formatBytes(d.totalBytes())).append("\n");
            }
            sb.append("\nFiles (showing up to 50):\n");
            int limit = Math.min(50, scan.files().size());
            for (int i = 0; i < limit; i++) {
                CleanupFileEntry f = scan.files().get(i);
                sb.append(" - ").append(f.relativePath())
                        .append(" | created=").append(f.createdAt())
                        .append(" | modified=").append(f.modifiedAt())
                        .append(" | size=").append(ProjectCleanupService.formatBytes(f.sizeBytes())).append("\n");
            }
            return sb.toString();
        } catch (Exception e) {
            return "Failed to scan Project Files: " + e.getMessage();
        }
    }

    /**
     * Deletes one or more relative folder or file paths strictly contained within Nadia's Project
     * Files root ({@code ~/.nadia/session}).
     *
     * @param relativePathsCsv comma-separated relative paths inside {@code ~/.nadia/session} to delete
     * @return summary of deleted directories, files, reclaimed bytes, and any errors
     */
    @NadiaTool(
            name = "deleteProjectCleanupItems",
            description = "Safely delete selected relative folders and files inside Nadia Project Files (~/.nadia/session).",
            riskLevel = ToolRiskLevel.LOCAL_MUTATION
    )
    public String deleteProjectCleanupItems(
            @NadiaToolParam(description = "Comma-separated relative paths inside ~/.nadia/session to delete (e.g. 'projects/old-demo,snapshots/tmp.txt').", required = true)
            String relativePathsCsv) {
        if (relativePathsCsv == null || relativePathsCsv.isBlank()) {
            return "Error: relativePathsCsv is required.";
        }
        NadiaPluginContext ctx = ProjectCleanupPlugin.getActiveContext();
        Path root = cleanupService.resolveSessionProjectsRoot(ctx);
        List<Path> targets = new ArrayList<>();
        for (String part : relativePathsCsv.split(",")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                targets.add(root.resolve(trimmed));
            }
        }
        DeletionResult res = cleanupService.deleteSelected(root, targets);
        return "Deleted " + res.deletedDirectories() + " folder(s) and " + res.deletedFiles()
                + " file(s), reclaiming " + ProjectCleanupService.formatBytes(res.reclaimedBytes())
                + (res.errors().isEmpty() ? "." : " | Errors: " + String.join("; ", res.errors()));
    }
}
