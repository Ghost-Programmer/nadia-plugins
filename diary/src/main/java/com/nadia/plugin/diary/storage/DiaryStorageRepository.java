package com.nadia.plugin.diary.storage;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.nadia.plugin.diary.model.DiaryConversationTurn;
import com.nadia.plugin.diary.model.DiaryEntry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Thread-safe filesystem repository storing per-user daily diary entries as structured JSON
 * alongside human-readable Markdown mirrors.
 *
 * <p>Storage layout under the plugin data directory ({@code ~/.nadia/plugins/data/diary}):
 * <pre>{@code
 * users/
 *   <sanitized-user-id>/
 *     2026-12-27.json   (authoritative structured entry: personal thoughts + full Therapist transcript)
 *     2026-12-27.md     (combined Markdown mirror for portability and inspection)
 * }</pre>
 * All file mutations synchronize on an internal monitor to guarantee consistency when the JavaFX UI,
 * AI tool invocations, and nightly Therapist cron jobs access the same diary concurrently.</p>
 */
public class DiaryStorageRepository {

    /** SLF4J logger for storage diagnostics and I/O warnings. */
    private static final Logger logger = LoggerFactory.getLogger(DiaryStorageRepository.class);

    /** Pattern matching valid ISO local dates ({@code YYYY-MM-DD}) for safe filename validation. */
    private static final Pattern ISO_DATE_PATTERN = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}$");

    /** Pattern replacing unsafe filesystem characters when mapping user IDs to directory names. */
    private static final Pattern UNSAFE_ID_CHARS = Pattern.compile("[^a-zA-Z0-9._-]");

    /** Root directory containing per-user diary subdirectories. */
    private final Path usersRootDir;

    /** Jackson mapper configured for readable, pretty-printed JSON serialization. */
    private final ObjectMapper objectMapper;

    /** Internal monitor guarding concurrent read-modify-write file operations. */
    private final Object ioLock = new Object();

    /**
     * Creates a {@code DiaryStorageRepository} rooted at the given plugin data directory.
     *
     * @param pluginDataDir base directory for the diary plugin (e.g., {@code ~/.nadia/plugins/data/diary})
     */
    public DiaryStorageRepository(Path pluginDataDir) {
        this.usersRootDir = pluginDataDir.resolve("users");
        this.objectMapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
        try {
            Files.createDirectories(this.usersRootDir);
        } catch (IOException e) {
            logger.warn("[DiaryStorage] Unable to create users root directory {}: {}", usersRootDir, e.getMessage());
        }
    }

    /**
     * Returns the root {@code users/} directory path used by this repository.
     *
     * @return path to the per-user diary storage root
     */
    public Path getUsersRootDir() {
        return usersRootDir;
    }

    /**
     * Sanitizes a Nadia user ID into a safe, deterministic directory name without path separators.
     *
     * @param userId raw user identifier (defaults to {@code "default-user"} when null or blank)
     * @return filesystem-safe user directory name
     */
    public static String sanitizeUserId(String userId) {
        if (userId == null || userId.isBlank()) {
            return "default-user";
        }
        String sanitized = UNSAFE_ID_CHARS.matcher(userId.trim()).replaceAll("_");
        // Guard against relative directory traversal tokens such as "." or ".."
        if (sanitized.equals(".") || sanitized.equals("..") || sanitized.isBlank()) {
            return "default-user";
        }
        return sanitized;
    }

    /**
     * Normalizes a date parameter accepting {@code "today"}, {@code "yesterday"}, or {@code YYYY-MM-DD}.
     *
     * @param dateInput raw date string (null or blank resolves to today's date)
     * @return validated {@code YYYY-MM-DD} date string
     * @throws IllegalArgumentException if {@code dateInput} is not a recognized date format
     */
    public static String normalizeDate(String dateInput) {
        if (dateInput == null || dateInput.isBlank() || "today".equalsIgnoreCase(dateInput.trim())) {
            return LocalDate.now().toString();
        }
        String trimmed = dateInput.trim();
        if ("yesterday".equalsIgnoreCase(trimmed)) {
            return LocalDate.now().minusDays(1).toString();
        }
        if (!ISO_DATE_PATTERN.matcher(trimmed).matches()) {
            throw new IllegalArgumentException("Invalid date format '" + dateInput + "'. Expected YYYY-MM-DD, 'today', or 'yesterday'.");
        }
        // Parse with LocalDate to reject impossible calendar dates like 2026-02-31
        return LocalDate.parse(trimmed).toString();
    }

    /**
     * Loads the daily diary entry for a specific user and date, returning {@code null} if none exists.
     *
     * @param userId owning user identifier
     * @param date   calendar date ({@code YYYY-MM-DD}, {@code "today"}, or {@code "yesterday"})
     * @return loaded {@link DiaryEntry}, or {@code null} if no entry has been saved for that date
     */
    public DiaryEntry loadEntry(String userId, String date) {
        String normalizedDate = normalizeDate(date);
        Path jsonFile = resolveJsonFile(userId, normalizedDate);
        synchronized (ioLock) {
            if (!Files.isRegularFile(jsonFile)) {
                return null;
            }
            try {
                DiaryEntry entry = objectMapper.readValue(jsonFile.toFile(), DiaryEntry.class);
                if (entry.conversationTurns == null) {
                    entry.conversationTurns = new ArrayList<>();
                }
                if (entry.personalMarkdown == null) {
                    entry.personalMarkdown = "";
                }
                return entry;
            } catch (IOException e) {
                logger.warn("[DiaryStorage] Failed to read diary entry {}: {}", jsonFile, e.getMessage());
                return null;
            }
        }
    }

    /**
     * Loads an existing daily diary entry or creates an unsaved in-memory template if none exists yet.
     *
     * @param userId   owning user identifier
     * @param userName owning user display name
     * @param date     calendar date ({@code YYYY-MM-DD}, {@code "today"}, or {@code "yesterday"})
     * @return existing or freshly initialized {@link DiaryEntry}
     */
    public DiaryEntry loadOrCreateEntry(String userId, String userName, String date) {
        String normalizedDate = normalizeDate(date);
        DiaryEntry existing = loadEntry(userId, normalizedDate);
        if (existing != null) {
            if ((existing.userName == null || existing.userName.isBlank()) && userName != null && !userName.isBlank()) {
                existing.userName = userName;
            }
            return existing;
        }
        return new DiaryEntry(normalizedDate, sanitizeUserId(userId), userName != null ? userName : "Default User");
    }

    /**
     * Persists a daily diary entry to both its structured JSON file and its combined Markdown mirror.
     *
     * @param entry the {@link DiaryEntry} to persist
     * @return the saved {@link DiaryEntry} with updated timestamps
     */
    public DiaryEntry saveEntry(DiaryEntry entry) {
        if (entry == null) {
            throw new IllegalArgumentException("DiaryEntry must not be null");
        }
        String normalizedDate = normalizeDate(entry.date);
        String safeUserId = sanitizeUserId(entry.userId);
        entry.date = normalizedDate;
        entry.userId = safeUserId;
        if (entry.personalMarkdown == null) {
            entry.personalMarkdown = "";
        }
        if (entry.conversationTurns == null) {
            entry.conversationTurns = new ArrayList<>();
        }
        String now = Instant.now().toString();
        if (entry.createdAtIso == null || entry.createdAtIso.isBlank()) {
            entry.createdAtIso = now;
        }
        entry.updatedAtIso = now;

        Path userDir = usersRootDir.resolve(safeUserId);
        Path jsonFile = userDir.resolve(normalizedDate + ".json");
        Path mdFile = userDir.resolve(normalizedDate + ".md");

        synchronized (ioLock) {
            try {
                Files.createDirectories(userDir);
                objectMapper.writeValue(jsonFile.toFile(), entry);
                Files.writeString(mdFile, entry.toCombinedMarkdown(), StandardCharsets.UTF_8);
            } catch (IOException e) {
                logger.error("[DiaryStorage] Failed to save diary entry {}: {}", jsonFile, e.getMessage());
                throw new RuntimeException("Failed to save diary entry for " + normalizedDate, e);
            }
        }
        return entry;
    }

    /**
     * Permanently deletes a user's daily diary entry (both structured JSON and Markdown mirror)
     * for the specified date.
     *
     * @param userId owning user identifier
     * @param date   calendar date ({@code YYYY-MM-DD}, {@code "today"}, or {@code "yesterday"})
     * @return {@code true} if at least one backing file existed and was deleted, {@code false} otherwise
     */
    public boolean deleteEntry(String userId, String date) {
        String normalizedDate = normalizeDate(date);
        String safeUserId = sanitizeUserId(userId);
        Path userDir = usersRootDir.resolve(safeUserId);
        Path jsonFile = userDir.resolve(normalizedDate + ".json");
        Path mdFile = userDir.resolve(normalizedDate + ".md");

        synchronized (ioLock) {
            boolean deleted = false;
            try {
                // Remove both the authoritative JSON file and its combined Markdown mirror
                deleted |= Files.deleteIfExists(jsonFile);
                deleted |= Files.deleteIfExists(mdFile);
            } catch (IOException e) {
                logger.warn("[DiaryStorage] Failed to delete diary entry for user '{}' on {}: {}",
                        safeUserId, normalizedDate, e.getMessage());
                return false;
            }
            return deleted;
        }
    }

    /**
     * Appends a recorded conversation turn (from either the user or Therapist) to a daily diary entry
     * and persists the updated entry immediately so no part of the conversation is ever lost.
     *
     * @param userId    owning user identifier
     * @param userName  owning user display name
     * @param date      calendar date ({@code YYYY-MM-DD}, {@code "today"}, or {@code "yesterday"})
     * @param speaker   speaker label (e.g., {@code "User"} or {@code "Therapist"})
     * @param message   verbatim Markdown message text
     * @param sessionId orchestrator chat session identifier
     * @return the updated and persisted {@link DiaryEntry}
     */
    public DiaryEntry appendConversationTurn(
            String userId,
            String userName,
            String date,
            String speaker,
            String message,
            String sessionId) {
        synchronized (ioLock) {
            DiaryEntry entry = loadOrCreateEntry(userId, userName, date);
            if (entry.conversationTurns == null) {
                entry.conversationTurns = new ArrayList<>();
            }
            entry.conversationTurns.add(new DiaryConversationTurn(
                    Instant.now().toString(),
                    speaker,
                    message != null ? message : "",
                    sessionId
            ));
            return saveEntry(entry);
        }
    }

    /**
     * Appends a Markdown note block to the personal thoughts section of a user's daily diary entry.
     *
     * @param userId   owning user identifier
     * @param userName owning user display name
     * @param date     calendar date ({@code YYYY-MM-DD}, {@code "today"}, or {@code "yesterday"})
     * @param noteText Markdown text to append
     * @return the updated and persisted {@link DiaryEntry}
     */
    public DiaryEntry appendPersonalNote(String userId, String userName, String date, String noteText) {
        synchronized (ioLock) {
            DiaryEntry entry = loadOrCreateEntry(userId, userName, date);
            String existing = entry.personalMarkdown != null ? entry.personalMarkdown.trim() : "";
            String addition = noteText != null ? noteText.trim() : "";
            if (!addition.isEmpty()) {
                entry.personalMarkdown = existing.isEmpty()
                        ? addition
                        : existing + "\n\n" + addition;
            }
            return saveEntry(entry);
        }
    }

    /**
     * Lists daily diary entries for a specific user ordered newest-date-first, with optional date
     * range filtering and result limit.
     *
     * @param userId    owning user identifier
     * @param startDate optional inclusive start date ({@code YYYY-MM-DD}), or {@code null}/blank
     * @param endDate   optional inclusive end date ({@code YYYY-MM-DD}), or {@code null}/blank
     * @param limit     maximum number of entries to return ({@code <= 0} defaults to 30)
     * @return list of matching {@link DiaryEntry} objects sorted newest-first
     */
    public List<DiaryEntry> listEntries(String userId, String startDate, String endDate, int limit) {
        String safeUserId = sanitizeUserId(userId);
        Path userDir = usersRootDir.resolve(safeUserId);
        String normStart = (startDate != null && !startDate.isBlank()) ? normalizeDate(startDate) : null;
        String normEnd = (endDate != null && !endDate.isBlank()) ? normalizeDate(endDate) : null;
        int maxResults = limit <= 0 ? 30 : limit;

        synchronized (ioLock) {
            if (!Files.isDirectory(userDir)) {
                return List.of();
            }
            List<DiaryEntry> entries = new ArrayList<>();
            try (Stream<Path> stream = Files.list(userDir)) {
                List<Path> jsonFiles = stream
                        .filter(Files::isRegularFile)
                        .filter(p -> p.getFileName().toString().endsWith(".json"))
                        .sorted(Comparator.comparing((Path p) -> p.getFileName().toString()).reversed())
                        .toList();

                for (Path file : jsonFiles) {
                    String fileName = file.getFileName().toString();
                    String dateStr = fileName.substring(0, fileName.length() - ".json".length());
                    if (!ISO_DATE_PATTERN.matcher(dateStr).matches()) {
                        continue;
                    }
                    if (normStart != null && dateStr.compareTo(normStart) < 0) {
                        continue;
                    }
                    if (normEnd != null && dateStr.compareTo(normEnd) > 0) {
                        continue;
                    }
                    DiaryEntry loaded = loadEntry(safeUserId, dateStr);
                    if (loaded != null) {
                        entries.add(loaded);
                        if (entries.size() >= maxResults) {
                            break;
                        }
                    }
                }
            } catch (IOException e) {
                logger.warn("[DiaryStorage] Failed to list entries for user '{}': {}", safeUserId, e.getMessage());
            }
            return entries;
        }
    }

    /**
     * Searches across all diary entries belonging to a single user (both personal Markdown thoughts
     * and recorded Therapist conversations) for a case-insensitive substring query.
     *
     * @param userId owning user identifier
     * @param query  search keyword or phrase
     * @return list of matching {@link DiaryEntry} records sorted newest-first
     */
    public List<DiaryEntry> searchEntries(String userId, String query) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        String needle = query.trim().toLowerCase(Locale.ROOT);
        List<DiaryEntry> all = listEntries(userId, null, null, 365);
        List<DiaryEntry> matches = new ArrayList<>();
        for (DiaryEntry entry : all) {
            if (entryMatchesQuery(entry, needle)) {
                matches.add(entry);
            }
        }
        return matches;
    }

    /**
     * Lists all sanitized user IDs that currently have a diary directory on disk.
     *
     * @return sorted list of user IDs with stored diaries
     */
    public List<String> listAllUserIds() {
        synchronized (ioLock) {
            if (!Files.isDirectory(usersRootDir)) {
                return List.of();
            }
            try (Stream<Path> stream = Files.list(usersRootDir)) {
                return stream
                        .filter(Files::isDirectory)
                        .map(p -> p.getFileName().toString())
                        .sorted()
                        .toList();
            } catch (IOException e) {
                logger.warn("[DiaryStorage] Failed to list diary users: {}", e.getMessage());
                return List.of();
            }
        }
    }

    /**
     * Retrieves all users' non-empty diary entries for a specific calendar date (used primarily by
     * the Therapist's nightly cron job to inspect the previous day's entries across every user).
     *
     * @param date target calendar date ({@code YYYY-MM-DD} or {@code "yesterday"})
     * @return list of non-empty {@link DiaryEntry} objects for that date across all users
     */
    public List<DiaryEntry> getEntriesForDateAcrossAllUsers(String date) {
        String normalizedDate = normalizeDate(date);
        synchronized (ioLock) {
            List<DiaryEntry> result = new ArrayList<>();
            for (String userId : listAllUserIds()) {
                DiaryEntry entry = loadEntry(userId, normalizedDate);
                if (entry != null && entry.hasContent()) {
                    result.add(entry);
                }
            }
            return result;
        }
    }

    /**
     * Resolves the JSON file path for a given user ID and normalized {@code YYYY-MM-DD} date.
     *
     * @param userId         owning user identifier
     * @param normalizedDate validated {@code YYYY-MM-DD} date string
     * @return path to the JSON file
     */
    private Path resolveJsonFile(String userId, String normalizedDate) {
        return usersRootDir.resolve(sanitizeUserId(userId)).resolve(normalizedDate + ".json");
    }

    /**
     * Checks whether a diary entry's personal Markdown or any recorded conversation turn contains
     * the lower-cased search term.
     *
     * @param entry  diary entry to inspect
     * @param needle lower-cased query string
     * @return {@code true} if the query appears in personal notes or conversation turns
     */
    private static boolean entryMatchesQuery(DiaryEntry entry, String needle) {
        if (entry.personalMarkdown != null && entry.personalMarkdown.toLowerCase(Locale.ROOT).contains(needle)) {
            return true;
        }
        if (entry.conversationTurns != null) {
            for (DiaryConversationTurn turn : entry.conversationTurns) {
                if (turn != null && turn.message != null && turn.message.toLowerCase(Locale.ROOT).contains(needle)) {
                    return true;
                }
            }
        }
        return false;
    }
}
