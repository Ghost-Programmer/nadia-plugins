package com.nadia.plugin.diary.service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Prepares Therapist Markdown responses for Text-to-Speech (TTS) vocalization by stripping
 * routine AI-staff / non-professional disclaimer reminders while preserving the Therapist's
 * empathetic dialogue, reflective questions, and any urgent crisis hotline guidance.
 */
public final class TherapistSpeechSanitizer {

    /**
     * Pattern matching routine AI-staff / non-licensed-therapist reminder sentences so they are
     * displayed in text but omitted from spoken audio playback.
     */
    private static final Pattern DISCLAIMER_SENTENCE_PATTERN = Pattern.compile(
            "(?i)"
                    + "(?:\\b(?:reminder|disclaimer|please note|note)\\s*:\\s*)?"
                    + "(?:"
                    + ".*\\bai\\s+staff\\s+member\\b.*"
                    + "|.*\\bnot\\s+a\\s+(?:licensed|professional|qualified|certified)\\s+(?:mental\\s+health\\s+)?(?:therapist|psychologist|counselor|counsellor|medical\\s+doctor|doctor|professional)\\b.*"
                    + "|.*\\bnot\\s+a\\s+substitute\\s+for\\s+professional\\b.*"
                    + "|.*\\bfor\\s+supportive\\s+reflection\\s+only\\b.*"
                    + "|.*\\bdo(?:es)?\\s+not\\s+constitute\\s+(?:clinical|medical|professional)\\s+(?:diagnosis|advice|therapy|care)\\b.*"
                    + "|.*\\b(?:seek|reach\\s+out\\s+to)\\s+(?:professional\\s+help|support\\s+from\\s+a\\s+(?:qualified|licensed)|a\\s+(?:licensed|qualified)\\s+(?:mental\\s+health|healthcare))\\b.*"
                    + ")"
    );

    /**
     * Pattern identifying urgent crisis hotline content that MUST NEVER be stripped from speech,
     * even if a sentence also mentions seeking help.
     */
    private static final Pattern CRISIS_PRESERVE_PATTERN = Pattern.compile(
            "(?i)\\b(988|741741|911|112|3114|116\\s*123|crisis\\s+lifeline|crisis\\s+text\\s+line|findahelpline)\\b"
    );

    /** Pattern replacing Markdown links {@code [label](url)} with just their spoken {@code label}. */
    private static final Pattern MARKDOWN_LINK_PATTERN = Pattern.compile("\\[([^\\]]+)]\\([^)]+\\)");

    /** Pattern splitting a paragraph into individual sentences for selective disclaimer filtering. */
    private static final Pattern SENTENCE_SPLIT_PATTERN = Pattern.compile("(?<=[.!?])\\s+");

    /** Private utility constructor. */
    private TherapistSpeechSanitizer() {
    }

    /**
     * Removes routine AI-staff / not-a-professional-therapist disclaimer sentences and cleans
     * Markdown formatting so the remaining Therapist reply can be spoken naturally via TTS.
     *
     * @param markdownResponse raw Markdown response returned by the Therapist staff persona
     * @return sanitized plain text suitable for TTS playback (empty string if nothing remains)
     */
    public static String stripDisclaimerForSpeech(String markdownResponse) {
        if (markdownResponse == null || markdownResponse.isBlank()) {
            return "";
        }

        String[] rawLines = markdownResponse.replace("\r\n", "\n").split("\n");
        List<String> keptLines = new ArrayList<>();

        for (String rawLine : rawLines) {
            // Strip blockquote markers, heading hashes, and list prefixes before checking disclaimer rules
            String line = rawLine.trim();
            if (line.isEmpty() || line.equals("---") || line.equals("***")) {
                continue;
            }
            line = line.replaceFirst("^>+\\s*", "");
            line = line.replaceFirst("^#{1,6}\\s+", "");
            line = line.replaceFirst("^[-*+]\\s+", "");
            line = MARKDOWN_LINK_PATTERN.matcher(line).replaceAll("$1");
            line = line.replaceAll("[`*_~]", "").trim();
            if (line.isEmpty()) {
                continue;
            }

            // Filter sentence-by-sentence so a disclaimer sentence on the same line as real dialogue
            // does not discard the Therapist's actual response or questions.
            String[] sentences = SENTENCE_SPLIT_PATTERN.split(line);
            List<String> keptSentences = new ArrayList<>();
            for (String sentence : sentences) {
                String trimmed = sentence.trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                if (isRoutineDisclaimerSentence(trimmed)) {
                    continue;
                }
                keptSentences.add(trimmed);
            }

            if (!keptSentences.isEmpty()) {
                keptLines.add(String.join(" ", keptSentences));
            }
        }

        return String.join(" ", keptLines)
                .replace('\u2019', '\'')
                .replace('\u2018', '\'')
                .replace('\u201C', '"')
                .replace('\u201D', '"')
                .replace("\u2014", ", ")
                .replace("\u2013", ", ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    /**
     * Determines whether a single sentence is a routine AI-staff / non-professional disclaimer
     * that should be skipped during speech synthesis.
     *
     * @param sentence cleaned sentence text
     * @return {@code true} if the sentence is a routine disclaimer and not crisis hotline guidance
     */
    private static boolean isRoutineDisclaimerSentence(String sentence) {
        if (CRISIS_PRESERVE_PATTERN.matcher(sentence).find()) {
            return false;
        }
        return DISCLAIMER_SENTENCE_PATTERN.matcher(sentence).matches();
    }
}
