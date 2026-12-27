package com.nadia.plugin.diary.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Immutable-style data model representing a single recorded conversational turn
 * between the user and the Therapist AI Staff member inside a daily diary entry.
 *
 * <p>Serialized to and from JSON by {@link com.nadia.plugin.diary.storage.DiaryStorageRepository}
 * so the complete Therapist dialogue is preserved verbatim alongside the user's personal thoughts.</p>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class DiaryConversationTurn {

    /** ISO-8601 UTC timestamp when this turn was recorded. */
    public String timestampIso;

    /** Speaker label for this turn (e.g., {@code "User"} or {@code "Therapist"}). */
    public String speaker;

    /** Full Markdown message content spoken or written during this turn. */
    public String message;

    /** Orchestrator chat session identifier binding multi-turn Therapist continuity. */
    public String sessionId;

    /**
     * Default no-args constructor required by Jackson deserialization.
     */
    public DiaryConversationTurn() {
    }

    /**
     * Creates a fully populated recorded conversation turn.
     *
     * @param timestampIso ISO-8601 timestamp when the turn occurred
     * @param speaker      speaker name ({@code "User"}, {@code "Therapist"}, etc.)
     * @param message      full text/Markdown body of the turn
     * @param sessionId    chat session identifier used with Nadia's orchestrator
     */
    public DiaryConversationTurn(String timestampIso, String speaker, String message, String sessionId) {
        this.timestampIso = timestampIso;
        this.speaker = speaker;
        this.message = message;
        this.sessionId = sessionId;
    }
}
