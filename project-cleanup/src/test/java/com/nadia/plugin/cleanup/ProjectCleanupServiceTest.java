package com.nadia.plugin.cleanup;

import com.nadia.plugin.cleanup.model.CleanupModels.AccessSortOrder;
import com.nadia.plugin.cleanup.model.CleanupModels.CleanupDirectoryEntry;
import com.nadia.plugin.cleanup.model.CleanupModels.CleanupFileEntry;
import com.nadia.plugin.cleanup.model.CleanupModels.DeletionResult;
import com.nadia.plugin.cleanup.model.CleanupModels.ProjectScanResult;
import com.nadia.plugin.cleanup.service.ProjectCleanupService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for {@link ProjectCleanupService} verifying directory sorting by date last accessed,
 * file created/modified/accessed metadata extraction, multi-folder/file batch deletion, and
 * path-containment security enforcement.
 */
class ProjectCleanupServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void sortsDirectoriesByLastAccessedAndExtractsFileTimestamps() throws Exception {
        Path root = tempDir.resolve("session");
        Path olderDir = root.resolve("projects/old-project");
        Path newerDir = root.resolve("projects/recent-project");
        Files.createDirectories(olderDir);
        Files.createDirectories(newerDir);

        Path oldFile = olderDir.resolve("notes.txt");
        Path newFile = newerDir.resolve("readme.md");
        Files.writeString(oldFile, "old content", StandardCharsets.UTF_8);
        Files.writeString(newFile, "recent content here", StandardCharsets.UTF_8);

        // Set explicit deterministic last-access times on both project directories
        Instant tOld = Instant.parse("2025-01-10T10:00:00Z");
        Instant tNew = Instant.parse("2026-11-20T15:30:00Z");
        Files.getFileAttributeView(olderDir, BasicFileAttributeView.class)
                .setTimes(FileTime.from(tOld), FileTime.from(tOld), FileTime.from(tOld));
        Files.getFileAttributeView(newerDir, BasicFileAttributeView.class)
                .setTimes(FileTime.from(tNew), FileTime.from(tNew), FileTime.from(tNew));

        ProjectCleanupService service = new ProjectCleanupService();

        // Oldest-accessed-first
        ProjectScanResult oldestFirst = service.scanProjectFiles(root, AccessSortOrder.OLDEST_FIRST);
        List<String> oldestRelDirs = oldestFirst.directories().stream()
                .map(CleanupDirectoryEntry::relativePath).toList();
        assertTrue(oldestRelDirs.indexOf("projects/old-project") < oldestRelDirs.indexOf("projects/recent-project"),
                "Expected old-project before recent-project in OLDEST_FIRST order: " + oldestRelDirs);

        // Re-apply explicit access times because traversing a directory can update OS last-access timestamps
        Files.getFileAttributeView(olderDir, BasicFileAttributeView.class)
                .setTimes(FileTime.from(tOld), FileTime.from(tOld), FileTime.from(tOld));
        Files.getFileAttributeView(newerDir, BasicFileAttributeView.class)
                .setTimes(FileTime.from(tNew), FileTime.from(tNew), FileTime.from(tNew));

        // Newest-accessed-first
        ProjectScanResult newestFirst = service.scanProjectFiles(root, AccessSortOrder.NEWEST_FIRST);
        List<String> newestRelDirs = newestFirst.directories().stream()
                .map(CleanupDirectoryEntry::relativePath).toList();
        assertTrue(newestRelDirs.indexOf("projects/recent-project") < newestRelDirs.indexOf("projects/old-project"),
                "Expected recent-project before old-project in NEWEST_FIRST order: " + newestRelDirs);

        // Verify file created & modified timestamps are populated
        assertEquals(2, oldestFirst.files().size());
        for (CleanupFileEntry f : oldestFirst.files()) {
            assertNotNull(f.createdAt());
            assertNotNull(f.modifiedAt());
            assertNotNull(f.lastAccessedAt());
            assertTrue(f.sizeBytes() > 0);
        }
    }

    @Test
    void deletesSelectedFoldersAndFilesAndBlocksPathsOutsideRoot() throws Exception {
        Path root = tempDir.resolve("session");
        Path dirA = root.resolve("projects/alpha");
        Path dirB = root.resolve("projects/beta");
        Files.createDirectories(dirA);
        Files.createDirectories(dirB);

        Path fileA = dirA.resolve("a.txt");
        Path fileB1 = dirB.resolve("b1.txt");
        Path fileB2 = dirB.resolve("b2.txt");
        Files.writeString(fileA, "12345", StandardCharsets.UTF_8);
        Files.writeString(fileB1, "1234567890", StandardCharsets.UTF_8);
        Files.writeString(fileB2, "keep me", StandardCharsets.UTF_8);

        // Outside file that must never be deleted
        Path outside = tempDir.resolve("outside-secret.txt");
        Files.writeString(outside, "do not delete", StandardCharsets.UTF_8);

        ProjectCleanupService service = new ProjectCleanupService();
        // Select folder dirA (plus its child fileA to test deduplication), fileB1, root itself, and outside
        DeletionResult res = service.deleteSelected(root, List.of(dirA, fileA, fileB1, root, outside));

        assertFalse(Files.exists(dirA), "Selected folder alpha should be deleted");
        assertFalse(Files.exists(fileA), "Child file inside alpha should be deleted");
        assertFalse(Files.exists(fileB1), "Selected file b1.txt should be deleted");
        assertTrue(Files.exists(fileB2), "Unselected file b2.txt must remain");
        assertTrue(Files.exists(root), "Project root itself must never be deleted");
        assertTrue(Files.exists(outside), "File outside root must never be deleted");

        assertEquals(1, res.deletedDirectories());
        assertEquals(2, res.deletedFiles());
        assertEquals(15L, res.reclaimedBytes());
        assertEquals(2, res.errors().size(), "Expected containment errors for root and outside path");
    }
}
