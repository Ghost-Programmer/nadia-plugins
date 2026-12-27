package com.nadia.plugin.diary.tool;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.nadia.app.annotation.NadiaTool;
import com.nadia.app.annotation.NadiaToolParam;
import com.nadia.app.plugin.api.NadiaToolExtension;
import com.nadia.plugin.diary.DiaryRuntime;
import com.nadia.plugin.diary.model.DiaryConversationTurn;
import com.nadia.plugin.diary.model.DiaryEntry;
import com.nadia.plugin.diary.storage.DiaryStorageRepository;
import org.pf4j.Extension;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * PF4J {@link NadiaToolExtension} exposing per-user diary inspection, search, conversation
 * transcript retrieval, and previous-day safety screening tools to Nadia and the Therapist staff persona.
 *
 * <p>All tools return structured JSON strings so LLMs can inspect daily Markdown entries and
 * complete recorded Therapist conversations reliably across interactive turns and nightly cron jobs.</p>
 */
@Extension
public class DiaryTool implements NadiaToolExtension {

    /** Shared Jackson mapper for structured JSON tool responses. */
    private final ObjectMapper objectMapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    /**
     * Retrieves a user's full daily diary entry (personal Markdown thoughts and complete recorded
     * Therapist conversation) for a given calendar date.
     *
     * @param date   target date in {@code YYYY-MM-DD} format, {@code "today"}, or {@code "yesterday"} (defaults to today)
     * @param userId optional user ID override; defaults to the currently active Nadia user
     * @return JSON payload describing the diary entry, or a {@code NOT_FOUND} status object
     */
    @NadiaTool(
            name = "getDiaryEntry",
            description = "Reads a user's full daily diary entry (personal Markdown thoughts and complete recorded Therapist conversation) for a specific date ('YYYY-MM-DD', 'today', or 'yesterday'). Defaults to the currently active user."
    )
    public String getDiaryEntry(
            @NadiaToolParam(description = "Date in YYYY-MM-DD format, 'today', or 'yesterday' (defaults to today)", required = false) String date,
            @NadiaToolParam(description = "Optional user ID; omit to read the currently active user's diary", required = false) String userId) {
        try {
            String targetUserId = resolveUserId(userId);
            String normalizedDate = DiaryStorageRepository.normalizeDate(date);
            DiaryEntry entry = DiaryRuntime.getInstance().getStorage().loadEntry(targetUserId, normalizedDate);
            if (entry == null || !entry.hasContent()) {
                return toJson(Map.of(
                        "status", "NOT_FOUND",
                        "userId", targetUserId,
                        "date", normalizedDate,
                        "message", "No diary entry found for this user on " + normalizedDate
                ));
            }
            Map<String, Object> payload = toFullEntryMap(entry);
            payload.put("status", "OK");
            return toJson(payload);
        } catch (Exception e) {
            return toJson(Map.of("status", "ERROR", "message", e.getMessage()));
        }
    }

    /**
     * Lists available daily diary entries for a user with date range filtering and summary counts.
     *
     * @param userId    optional user ID override; defaults to the currently active Nadia user
     * @param startDate optional inclusive start date ({@code YYYY-MM-DD})
     * @param endDate   optional inclusive end date ({@code YYYY-MM-DD})
     * @param limit     optional maximum number of entries (default 30)
     * @return JSON payload containing matching diary entry summaries ordered newest-first
     */
    @NadiaTool(
            name = "listDiaryEntries",
            description = "Lists daily diary entries for a user (newest first) with date, note preview, and conversation turn count. Defaults to the currently active user."
    )
    public String listDiaryEntries(
            @NadiaToolParam(description = "Optional user ID; omit to list the currently active user's diary entries", required = false) String userId,
            @NadiaToolParam(description = "Optional inclusive start date (YYYY-MM-DD)", required = false) String startDate,
            @NadiaToolParam(description = "Optional inclusive end date (YYYY-MM-DD)", required = false) String endDate,
            @NadiaToolParam(description = "Maximum number of entries to return (default 30)", required = false) Integer limit) {
        try {
            String targetUserId = resolveUserId(userId);
            int max = (limit != null && limit > 0) ? limit : 30;
            List<DiaryEntry> entries = DiaryRuntime.getInstance().getStorage()
                    .listEntries(targetUserId, startDate, endDate, max);
            List<Map<String, Object>> summaries = new ArrayList<>();
            for (DiaryEntry entry : entries) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("date", entry.date);
                m.put("userId", entry.userId);
                m.put("userName", entry.userName);
                m.put("hasPersonalNotes", entry.personalMarkdown != null && !entry.personalMarkdown.isBlank());
                m.put("conversationTurnCount", entry.conversationTurns != null ? entry.conversationTurns.size() : 0);
                m.put("updatedAtIso", entry.updatedAtIso);
                m.put("preview", buildPreview(entry.personalMarkdown));
                summaries.add(m);
            }
            return toJson(Map.of(
                    "status", "OK",
                    "userId", targetUserId,
                    "count", summaries.size(),
                    "entries", summaries
            ));
        } catch (Exception e) {
            return toJson(Map.of("status", "ERROR", "message", e.getMessage()));
        }
    }

    /**
     * Searches across a user's diary entries (both personal thoughts and recorded Therapist
     * conversations) for a keyword or phrase.
     *
     * @param query  keyword or phrase to search for
     * @param userId optional user ID override; defaults to the currently active Nadia user
     * @return JSON payload listing matching entries
     */
    @NadiaTool(
            name = "searchDiaryEntries",
            description = "Searches a user's diary entries (personal Markdown notes and Therapist conversations) for a keyword or topic. Defaults to the currently active user."
    )
    public String searchDiaryEntries(
            @NadiaToolParam(description = "Keyword or phrase to search for in diary entries") String query,
            @NadiaToolParam(description = "Optional user ID; omit to search the currently active user's diary", required = false) String userId) {
        try {
            String targetUserId = resolveUserId(userId);
            List<DiaryEntry> hits = DiaryRuntime.getInstance().getStorage().searchEntries(targetUserId, query);
            List<Map<String, Object>> results = new ArrayList<>();
            for (DiaryEntry entry : hits) {
                results.add(toFullEntryMap(entry));
            }
            return toJson(Map.of(
                    "status", "OK",
                    "userId", targetUserId,
                    "query", query != null ? query : "",
                    "count", results.size(),
                    "matches", results
            ));
        } catch (Exception e) {
            return toJson(Map.of("status", "ERROR", "message", e.getMessage()));
        }
    }

    /**
     * Retrieves all users' non-empty diary entries for the previous day (or a specified date) so
     * the Therapist nightly cron job can analyze every user who recorded thoughts or conversations.
     *
     * @param date optional target date ({@code YYYY-MM-DD}); defaults to yesterday
     * @return JSON payload containing all non-empty entries across every user for that date
     */
    @NadiaTool(
            name = "getPreviousDayDiaryEntries",
            description = "Checks all users' diary entries (personal thoughts and full recorded Therapist conversations) for the previous day (yesterday by default, or a specified YYYY-MM-DD date). Used by the Therapist nightly safety screening cron job."
    )
    public String getPreviousDayDiaryEntries(
            @NadiaToolParam(description = "Optional date in YYYY-MM-DD format; omit to automatically inspect yesterday's entries across all users", required = false) String date) {
        try {
            String targetDate = (date == null || date.isBlank())
                    ? LocalDate.now().minusDays(1).toString()
                    : DiaryStorageRepository.normalizeDate(date);
            List<DiaryEntry> entries = DiaryRuntime.getInstance().getStorage()
                    .getEntriesForDateAcrossAllUsers(targetDate);
            List<Map<String, Object>> items = new ArrayList<>();
            for (DiaryEntry entry : entries) {
                items.add(toFullEntryMap(entry));
            }
            return toJson(Map.of(
                    "status", "OK",
                    "date", targetDate,
                    "hasEntries", !items.isEmpty(),
                    "entryCount", items.size(),
                    "entries", items
            ));
        } catch (Exception e) {
            return toJson(Map.of("status", "ERROR", "message", e.getMessage()));
        }
    }

    /**
     * Retrieves the complete recorded Therapist conversation transcript for a user on a given date.
     *
     * @param date   target date ({@code YYYY-MM-DD}, {@code "today"}, or {@code "yesterday"}; defaults to today)
     * @param userId optional user ID override; defaults to the currently active Nadia user
     * @return JSON payload containing all recorded {@link DiaryConversationTurn} objects
     */
    @NadiaTool(
            name = "getDiaryConversationHistory",
            description = "Retrieves the complete recorded Therapist conversation transcript for a user on a specific date ('YYYY-MM-DD', 'today', or 'yesterday'). Defaults to the currently active user."
    )
    public String getDiaryConversationHistory(
            @NadiaToolParam(description = "Date in YYYY-MM-DD format, 'today', or 'yesterday' (defaults to today)", required = false) String date,
            @NadiaToolParam(description = "Optional user ID; omit to read the currently active user's conversation history", required = false) String userId) {
        try {
            String targetUserId = resolveUserId(userId);
            String normalizedDate = DiaryStorageRepository.normalizeDate(date);
            DiaryEntry entry = DiaryRuntime.getInstance().getStorage().loadEntry(targetUserId, normalizedDate);
            List<DiaryConversationTurn> turns = (entry != null && entry.conversationTurns != null)
                    ? entry.conversationTurns
                    : List.of();
            return toJson(Map.of(
                    "status", "OK",
                    "userId", targetUserId,
                    "date", normalizedDate,
                    "turnCount", turns.size(),
                    "conversationTurns", turns
            ));
        } catch (Exception e) {
            return toJson(Map.of("status", "ERROR", "message", e.getMessage()));
        }
    }

    /**
     * Appends a Markdown reflection or note to a user's daily diary entry and notifies any open Diary UI.
     *
     * @param content Markdown text to append to the daily log
     * @param date    target date ({@code YYYY-MM-DD}, {@code "today"}, or {@code "yesterday"}; defaults to today)
     * @param userId  optional user ID override; defaults to the currently active Nadia user
     * @return JSON confirmation payload
     */
    @NadiaTool(
            name = "appendDiaryNote",
            description = "Appends a Markdown note or guided reflection to a user's daily diary log. Defaults to today and the currently active user."
    )
    public String appendDiaryNote(
            @NadiaToolParam(description = "Markdown content to append to the daily diary entry") String content,
            @NadiaToolParam(description = "Optional date in YYYY-MM-DD format, 'today', or 'yesterday' (defaults to today)", required = false) String date,
            @NadiaToolParam(description = "Optional user ID; omit to append to the currently active user's diary", required = false) String userId) {
        try {
            if (content == null || content.isBlank()) {
                return toJson(Map.of("status", "ERROR", "message", "Note content must not be empty"));
            }
            String targetUserId = resolveUserId(userId);
            String targetUserName = DiaryRuntime.getInstance().getCurrentUserName();
            String normalizedDate = DiaryStorageRepository.normalizeDate(date);
            DiaryEntry updated = DiaryRuntime.getInstance().getStorage()
                    .appendPersonalNote(targetUserId, targetUserName, normalizedDate, content);
            DiaryRuntime.getInstance().notifyChanged();
            return toJson(Map.of(
                    "status", "OK",
                    "userId", updated.userId,
                    "date", updated.date,
                    "updatedAtIso", updated.updatedAtIso
            ));
        } catch (Exception e) {
            return toJson(Map.of("status", "ERROR", "message", e.getMessage()));
        }
    }

    /**
     * Resolves an optional user ID tool parameter, falling back to the currently active Nadia user.
     *
     * @param explicitUserId optional explicit user ID supplied by the caller
     * @return sanitized target user ID
     */
    private static String resolveUserId(String explicitUserId) {
        if (explicitUserId != null && !explicitUserId.isBlank()) {
            return DiaryStorageRepository.sanitizeUserId(explicitUserId);
        }
        return DiaryStorageRepository.sanitizeUserId(DiaryRuntime.getInstance().getCurrentUserId());
    }

    /**
     * Converts a {@link DiaryEntry} into an ordered map containing personal Markdown, full
     * conversation transcript, and combined Markdown for LLM consumption.
     *
     * @param entry diary entry to serialize
     * @return ordered map representation
     */
    private static Map<String, Object> toFullEntryMap(DiaryEntry entry) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("date", entry.date);
        map.put("userId", entry.userId);
        map.put("userName", entry.userName);
        map.put("personalMarkdown", entry.personalMarkdown != null ? entry.personalMarkdown : "");
        map.put("conversationTurns", entry.conversationTurns != null ? entry.conversationTurns : List.of());
        map.put("combinedMarkdown", entry.toCombinedMarkdown());
        map.put("updatedAtIso", entry.updatedAtIso);
        return map;
    }

    /**
     * Builds a short single-line preview snippet from personal Markdown notes.
     *
     * @param markdown personal Markdown content (may be {@code null})
     * @return truncated preview string up to 120 characters
     */
    private static String buildPreview(String markdown) {
        if (markdown == null || markdown.isBlank()) {
            return "";
        }
        String collapsed = markdown.replaceAll("\\s+", " ").trim();
        return collapsed.length() > 120 ? collapsed.substring(0, 117) + "..." : collapsed;
    }

    /**
     * Serializes an arbitrary map or object into pretty-printed JSON.
     *
     * @param value object to serialize
     * @return JSON string
     */
    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return "{\"status\":\"ERROR\",\"message\":\"JSON serialization failed\"}";
        }
    }
}
