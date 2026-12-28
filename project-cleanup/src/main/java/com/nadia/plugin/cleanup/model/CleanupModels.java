package com.nadia.plugin.cleanup.model;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

/**
 * Immutable data records representing scanned Project Files directories, file metadata entries
 * (created, modified, and last-accessed timestamps), and batch deletion summaries.
 */
public final class CleanupModels {

    /** Prevents instantiation of this namespace container class. */
    private CleanupModels() {
    }

    /**
     * Sort order applied to scanned project directories by {@code lastAccessedAt}.
     */
    public enum AccessSortOrder {
        /** Least-recently accessed directories first (surfaces stale folders at the top). */
        OLDEST_FIRST,
        /** Most-recently accessed directories first. */
        NEWEST_FIRST
    }

    /**
     * Metadata snapshot for a single file inside a Project Files directory.
     *
     * @param path           normalized absolute file path
     * @param relativePath   slash-normalized path relative to the scanned root
     * @param name           file basename
     * @param parentRelPath  slash-normalized parent directory path relative to root (empty string for root)
     * @param sizeBytes      file size in bytes
     * @param createdAt      file creation timestamp from {@code BasicFileAttributes.creationTime()}
     * @param modifiedAt     last modified timestamp from {@code BasicFileAttributes.lastModifiedTime()}
     * @param lastAccessedAt last accessed timestamp from {@code BasicFileAttributes.lastAccessTime()}
     */
    public record CleanupFileEntry(
            Path path,
            String relativePath,
            String name,
            String parentRelPath,
            long sizeBytes,
            Instant createdAt,
            Instant modifiedAt,
            Instant lastAccessedAt
    ) {}

    /**
     * Metadata snapshot for a directory inside Project Files, including its recursive size and
     * direct child file count.
     *
     * @param path            normalized absolute directory path
     * @param relativePath    slash-normalized path relative to the scanned root
     * @param name            directory basename
     * @param directFileCount number of regular files directly inside this directory
     * @param totalBytes      total recursive size in bytes of all files under this directory
     * @param createdAt       directory creation timestamp
     * @param modifiedAt      directory last modified timestamp
     * @param lastAccessedAt  directory last accessed timestamp (used for sorting)
     */
    public record CleanupDirectoryEntry(
            Path path,
            String relativePath,
            String name,
            int directFileCount,
            long totalBytes,
            Instant createdAt,
            Instant modifiedAt,
            Instant lastAccessedAt
    ) {}

    /**
     * Complete scan result for a Project Files root directory.
     *
     * @param rootDir     normalized absolute root directory scanned
     * @param directories all subdirectories sorted by {@link AccessSortOrder} on {@code lastAccessedAt}
     * @param files       all regular files discovered under {@code rootDir}
     * @param totalBytes  combined size in bytes across all discovered files
     */
    public record ProjectScanResult(
            Path rootDir,
            List<CleanupDirectoryEntry> directories,
            List<CleanupFileEntry> files,
            long totalBytes
    ) {}

    /**
     * Result summary returned after deleting selected folders and files.
     *
     * @param deletedDirectories number of directories removed
     * @param deletedFiles       number of regular files removed
     * @param reclaimedBytes     total bytes freed by the deletion
     * @param errors             list of any per-path error messages encountered (empty on full success)
     */
    public record DeletionResult(
            int deletedDirectories,
            int deletedFiles,
            long reclaimedBytes,
            List<String> errors
    ) {}
}
