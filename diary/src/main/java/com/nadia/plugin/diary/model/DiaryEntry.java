package com.nadia.plugin.diary.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Data model representing a single per-user daily diary log entry.
 *
 * <p>Each daily entry belongs to exactly one Nadia user ({@link #userId}) and one calendar date
 * ({@link #date} in {@code YYYY-MM-DD} format). It stores both the user's freeform Markdown
 * thoughts ({@link #personalMarkdown}) and the complete verbatim transcript of any Therapist
 * conversation sessions conducted on that day ({@link #conversationTurns}).</p>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class DiaryEntry {

    /** Local time formatter used when rendering conversation turn timestamps in Markdown. */
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm")
            .withZone(ZoneId.systemDefault());

    /** Calendar date of this daily log in {@code YYYY-MM-DD} ISO local date format. */
    public String date;

    /** Unique Nadia user ID owning this diary entry. */
    public String userId;

    /** Human-readable display name of the user owning this diary entry. */
    public String userName;

    /** User-authored daily thoughts and journal text in Markdown format. */
    public String personalMarkdown = "";

    /** Chronological list of all recorded user and Therapist conversation turns for this date. */
    public List<DiaryConversationTurn> conversationTurns = new ArrayList<>();

    /** ISO-8601 UTC timestamp when this daily diary entry was first created. */
    public String createdAtIso;

    /** ISO-8601 UTC timestamp when this daily diary entry was last modified. */
    public String updatedAtIso;

    /**
     * Default no-args constructor required by Jackson deserialization.
     */
    public DiaryEntry() {
    }

    /**
     * Constructs a new empty daily diary entry for the given user and date.
     *
     * @param date     ISO local date string ({@code YYYY-MM-DD})
     * @param userId   owning user ID
     * @param userName owning user display name
     */
    public DiaryEntry(String date, String userId, String userName) {
        this.date = date;
        this.userId = userId;
        this.userName = userName;
        String now = Instant.now().toString();
        this.createdAtIso = now;
        this.updatedAtIso = now;
    }

    /**
     * Returns whether this entry contains any user-written personal notes or recorded conversation turns.
     *
     * @return {@code true} if either personal Markdown or conversation turns are non-empty
     */
    public boolean hasContent() {
        boolean hasNotes = personalMarkdown != null && !personalMarkdown.isBlank();
        boolean hasTurns = conversationTurns != null && !conversationTurns.isEmpty();
        return hasNotes || hasTurns;
    }

    /**
     * Builds a unified Markdown representation of the daily diary log, combining the user's
     * personal Markdown notes with the full recorded Therapist conversation transcript.
     *
     * @return complete GitHub-Flavored Markdown document for this daily entry
     */
    public String toCombinedMarkdown() {
        StringBuilder sb = new StringBuilder();
        sb.append("# Daily Diary — ").append(date != null ? date : "").append("\n\n");
        if (userName != null && !userName.isBlank()) {
            sb.append("*User: ").append(userName).append("*\n\n");
        }

        sb.append("## Personal Thoughts\n\n");
        if (personalMarkdown != null && !personalMarkdown.isBlank()) {
            sb.append(personalMarkdown.trim()).append("\n\n");
        } else {
            sb.append("*(No personal notes recorded yet.)*\n\n");
        }

        if (conversationTurns != null && !conversationTurns.isEmpty()) {
            sb.append("---\n\n");
            sb.append("## Therapist Conversation Log\n\n");
            for (DiaryConversationTurn turn : conversationTurns) {
                if (turn == null) {
                    continue;
                }
                String timeLabel = formatTurnTime(turn.timestampIso);
                String speakerLabel = (turn.speaker != null && !turn.speaker.isBlank()) ? turn.speaker : "Speaker";
                sb.append("### ").append(speakerLabel);
                if (!timeLabel.isEmpty()) {
                    sb.append(" (").append(timeLabel).append(")");
                }
                sb.append("\n\n");
                sb.append(turn.message != null ? turn.message.trim() : "").append("\n\n");
            }
        }
        return sb.toString().trim() + "\n";
    }

    /**
     * Formats an ISO-8601 instant string as a short local {@code HH:mm} label for display.
     *
     * @param isoTimestamp ISO-8601 instant string (may be {@code null} or blank)
     * @return formatted {@code HH:mm} string, or empty string if unparseable
     */
    private static String formatTurnTime(String isoTimestamp) {
        if (isoTimestamp == null || isoTimestamp.isBlank()) {
            return "";
        }
        try {
            return TIME_FMT.format(Instant.parse(isoTimestamp));
        } catch (Exception e) {
            return isoTimestamp;
        }
    }
}
