package com.nadia.plugin.cleanup.service;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.plugin.cleanup.model.CleanupModels.AccessSortOrder;
import com.nadia.plugin.cleanup.model.CleanupModels.CleanupDirectoryEntry;
import com.nadia.plugin.cleanup.model.CleanupModels.CleanupFileEntry;
import com.nadia.plugin.cleanup.model.CleanupModels.DeletionResult;
import com.nadia.plugin.cleanup.model.CleanupModels.ProjectScanResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Core filesystem scanning and safe deletion service for the <b>Project Cleanup</b> plugin.
 *
 * <p><b>Responsibility:</b> Walks Nadia's Project Files root ({@code ~/.nadia/session} or the
 * active project directory), reads {@link BasicFileAttributes} ({@code creationTime},
 * {@code lastModifiedTime}, {@code lastAccessTime}), sorts directories by date last accessed, and
 * safely deletes user-selected folders and files while enforcing strict path containment inside
 * the allowed root directory.</p>
 *
 * <p><b>Threading Model:</b> Stateless and thread-safe. Intended to run on background virtual
 * threads when invoked from JavaFX UI components.</p>
 */
public class ProjectCleanupService {

    /** SLF4J logger for cleanup scans and deletion audit trail. */
    private static final Logger logger = LoggerFactory.getLogger(ProjectCleanupService.class);

    /**
     * Resolves Nadia's canonical Project Files session root ({@code ~/.nadia/session}).
     *
     * @param context host {@link NadiaPluginContext} (may be {@code null})
     * @return normalized path to {@code ~/.nadia/session}
     */
    public Path resolveSessionProjectsRoot(NadiaPluginContext context) {
        Path home = (context != null && context.getNadiaHomeDir() != null)
                ? context.getNadiaHomeDir()
                : Path.of(System.getProperty("user.home", "."), ".nadia");
        return home.resolve("session").toAbsolutePath().normalize();
    }

    /**
     * Scans {@code rootDir} recursively, collecting all subdirectories (sorted by date last
     * accessed) and all regular files with created, modified, and last-accessed timestamps.
     *
     * @param rootDir   Project Files root directory to scan
     * @param sortOrder sort order applied to directories by {@code lastAccessedAt}
     * @return immutable {@link ProjectScanResult}
     * @throws IOException if walking the directory fails
     */
    public ProjectScanResult scanProjectFiles(Path rootDir, AccessSortOrder sortOrder) throws IOException {
        Path normRoot = rootDir.toAbsolutePath().normalize();
        if (!Files.isDirectory(normRoot)) {
            return new ProjectScanResult(normRoot, List.of(), List.of(), 0L);
        }
        AccessSortOrder order = sortOrder != null ? sortOrder : AccessSortOrder.OLDEST_FIRST;

        Map<Path, BasicFileAttributes> dirAttrs = new HashMap<>();
        Map<Path, Integer> directFileCounts = new HashMap<>();
        Map<Path, Long> dirTotalBytes = new HashMap<>();
        List<CleanupFileEntry> files = new ArrayList<>();
        long[] totalBytes = {0L};

        Files.walkFileTree(normRoot, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                Path normDir = dir.toAbsolutePath().normalize();
                if (!normDir.equals(normRoot)) {
                    dirAttrs.put(normDir, attrs);
                    directFileCounts.putIfAbsent(normDir, 0);
                    dirTotalBytes.putIfAbsent(normDir, 0L);
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                Path normFile = file.toAbsolutePath().normalize();
                String rel = toSlashRel(normRoot, normFile);
                Path parent = normFile.getParent();
                String parentRel = (parent != null && !parent.equals(normRoot))
                        ? toSlashRel(normRoot, parent)
                        : "";
                long size = attrs.size();
                totalBytes[0] += size;

                files.add(new CleanupFileEntry(
                        normFile,
                        rel,
                        normFile.getFileName().toString(),
                        parentRel,
                        size,
                        attrs.creationTime() != null ? attrs.creationTime().toInstant() : Instant.EPOCH,
                        attrs.lastModifiedTime() != null ? attrs.lastModifiedTime().toInstant() : Instant.EPOCH,
                        attrs.lastAccessTime() != null ? attrs.lastAccessTime().toInstant() : Instant.EPOCH
                ));

                // Accumulate direct count on immediate parent and recursive size on all ancestor dirs under root
                if (parent != null && !parent.equals(normRoot)) {
                    directFileCounts.merge(parent, 1, Integer::sum);
                }
                Path cursor = parent;
                while (cursor != null && cursor.startsWith(normRoot) && !cursor.equals(normRoot)) {
                    dirTotalBytes.merge(cursor, size, Long::sum);
                    cursor = cursor.getParent();
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException exc) {
                logger.debug("[project-cleanup] Skipping unreadable path {}: {}", file, exc.getMessage());
                return FileVisitResult.CONTINUE;
            }
        });

        List<CleanupDirectoryEntry> directories = new ArrayList<>(dirAttrs.size());
        for (Map.Entry<Path, BasicFileAttributes> entry : dirAttrs.entrySet()) {
            Path dir = entry.getKey();
            BasicFileAttributes attrs = entry.getValue();
            directories.add(new CleanupDirectoryEntry(
                    dir,
                    toSlashRel(normRoot, dir),
                    dir.getFileName().toString(),
                    directFileCounts.getOrDefault(dir, 0),
                    dirTotalBytes.getOrDefault(dir, 0L),
                    attrs.creationTime() != null ? attrs.creationTime().toInstant() : Instant.EPOCH,
                    attrs.lastModifiedTime() != null ? attrs.lastModifiedTime().toInstant() : Instant.EPOCH,
                    attrs.lastAccessTime() != null ? attrs.lastAccessTime().toInstant() : Instant.EPOCH
            ));
        }

        // Sort directories strictly by date last accessed (tie-breaking alphabetically by relative path)
        Comparator<CleanupDirectoryEntry> dirCmp = Comparator.comparing(CleanupDirectoryEntry::lastAccessedAt);
        if (order == AccessSortOrder.NEWEST_FIRST) {
            dirCmp = dirCmp.reversed();
        }
        directories.sort(dirCmp.thenComparing(CleanupDirectoryEntry::relativePath, String.CASE_INSENSITIVE_ORDER));

        // Sort files alphabetically within their directory for predictable browsing
        files.sort(Comparator.comparing(CleanupFileEntry::relativePath, String.CASE_INSENSITIVE_ORDER));

        return new ProjectScanResult(
                normRoot,
                Collections.unmodifiableList(directories),
                Collections.unmodifiableList(files),
                totalBytes[0]
        );
    }

    /**
     * Safely deletes the selected directories (recursively) and files, strictly enforcing that
     * every target lies inside {@code allowedRoot} and is never {@code allowedRoot} itself.
     *
     * @param allowedRoot   trusted Project Files root directory; paths outside are rejected
     * @param selectedPaths collection of selected folder and/or file paths to delete
     * @return {@link DeletionResult} summarizing removed directories, files, reclaimed bytes, and any errors
     */
    public DeletionResult deleteSelected(Path allowedRoot, Collection<Path> selectedPaths) {
        if (allowedRoot == null) {
            throw new IllegalArgumentException("allowedRoot must not be null");
        }
        Path normRoot = allowedRoot.toAbsolutePath().normalize();
        if (selectedPaths == null || selectedPaths.isEmpty()) {
            return new DeletionResult(0, 0, 0L, List.of());
        }

        // Normalize, validate containment, and deduplicate overlapping selections (e.g., file inside selected folder)
        List<Path> validated = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        Set<Path> unique = new LinkedHashSet<>();
        for (Path raw : selectedPaths) {
            if (raw == null) {
                continue;
            }
            Path norm = raw.toAbsolutePath().normalize();
            if (!norm.startsWith(normRoot) || norm.equals(normRoot)) {
                errors.add("Blocked unsafe path outside Project Files root: " + raw);
                continue;
            }
            unique.add(norm);
        }

        // Sort shallowest paths first so parent directories subsume any redundantly selected descendants
        List<Path> sorted = new ArrayList<>(unique);
        sorted.sort(Comparator.comparingInt(Path::getNameCount));
        for (Path candidate : sorted) {
            boolean coveredByAncestor = false;
            for (Path kept : validated) {
                if (candidate.startsWith(kept)) {
                    coveredByAncestor = true;
                    break;
                }
            }
            if (!coveredByAncestor) {
                validated.add(candidate);
            }
        }

        int[] deletedDirs = {0};
        int[] deletedFiles = {0};
        long[] reclaimedBytes = {0L};

        for (Path target : validated) {
            if (!Files.exists(target)) {
                continue;
            }
            try {
                if (Files.isDirectory(target)) {
                    Files.walkFileTree(target, new SimpleFileVisitor<>() {
                        @Override
                        public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                            long sz = attrs.size();
                            Files.deleteIfExists(file);
                            deletedFiles[0]++;
                            reclaimedBytes[0] += sz;
                            return FileVisitResult.CONTINUE;
                        }

                        @Override
                        public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                            if (exc != null) {
                                throw exc;
                            }
                            Files.deleteIfExists(dir);
                            deletedDirs[0]++;
                            return FileVisitResult.CONTINUE;
                        }
                    });
                } else {
                    long sz = Files.size(target);
                    if (Files.deleteIfExists(target)) {
                        deletedFiles[0]++;
                        reclaimedBytes[0] += sz;
                    }
                }
            } catch (IOException ex) {
                logger.warn("[project-cleanup] Failed to delete {}: {}", target, ex.getMessage());
                errors.add("Failed to delete " + target.getFileName() + ": " + ex.getMessage());
            }
        }

        return new DeletionResult(deletedDirs[0], deletedFiles[0], reclaimedBytes[0], List.copyOf(errors));
    }

    /** Formats a byte count into B / KB / MB / GB. */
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

    /** Computes a forward-slash normalized relative path from {@code root} to {@code target}. */
    private static String toSlashRel(Path root, Path target) {
        return root.relativize(target).toString().replace('\\', '/');
    }
}
