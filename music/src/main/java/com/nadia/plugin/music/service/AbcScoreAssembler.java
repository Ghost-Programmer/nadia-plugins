package com.nadia.plugin.music.service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Merges one or more per-page ABC Notation transcriptions into a single cohesive, playable
 * ABC 2.1 score with canonical headers, optional instrument directive, and page-break comments.
 */
public final class AbcScoreAssembler {

    /** Matches single-letter ABC header lines ({@code X:}, {@code T:}, {@code C:}, {@code M:}, {@code L:}, {@code Q:}, {@code K:}). */
    private static final Pattern HEADER_LINE_PATTERN = Pattern.compile("^\\s*([A-Za-z])\\s*:(.*)$");

    /** Matches {@code K:} key signature header lines. */
    private static final Pattern KEY_LINE_PATTERN = Pattern.compile("^\\s*K\\s*:.*$");

    /**
     * Private utility constructor.
     */
    private AbcScoreAssembler() {
        // Utility class
    }

    /**
     * Extracts the header block (everything from the top through the {@code K:} line, plus any
     * immediately following {@code %%MIDI program} line) from an ABC score for continuity prompting.
     *
     * @param abcPage ABC transcription of a page
     * @return header summary string
     */
    public static String extractHeaderBlock(String abcPage) {
        if (abcPage == null || abcPage.isBlank()) {
            return "";
        }
        String[] lines = abcPage.replace("\r\n", "\n").split("\n");
        StringBuilder header = new StringBuilder();
        boolean seenKey = false;
        for (String line : lines) {
            String t = line.trim();
            if (!seenKey) {
                if (!t.isEmpty()) {
                    header.append(line).append('\n');
                }
                if (KEY_LINE_PATTERN.matcher(t).matches()) {
                    seenKey = true;
                }
            } else if (t.startsWith("%%MIDI") || t.startsWith("V:")) {
                header.append(line).append('\n');
            } else if (!t.isEmpty()) {
                break;
            }
        }
        return header.toString().trim();
    }

    /**
     * Extracts the last {@code maxLines} non-empty music body lines from an ABC page so subsequent
     * page prompts maintain melodic/rhythmic/voice continuity.
     *
     * @param abcPage  ABC transcription of the previous page
     * @param maxLines maximum number of trailing music lines to return
     * @return trailing music lines joined by newlines
     */
    public static String extractTrailingMusicLines(String abcPage, int maxLines) {
        String body = stripHeaders(abcPage);
        if (body.isBlank()) {
            return "";
        }
        List<String> nonBlank = new ArrayList<>();
        for (String line : body.split("\n")) {
            String t = line.trim();
            if (!t.isEmpty() && !t.startsWith("%")) {
                nonBlank.add(line);
            }
        }
        if (nonBlank.isEmpty()) {
            return "";
        }
        int start = Math.max(0, nonBlank.size() - Math.max(1, maxLines));
        return String.join("\n", nonBlank.subList(start, nonBlank.size()));
    }

    /**
     * Assembles per-page ABC transcriptions into a single coherent ABC 2.1 score.
     *
     * @param pageTranscriptions ordered list of per-page ABC transcriptions
     * @param fallbackTitle      fallback title if the score has no {@code T:} header
     * @param midiProgram        optional 0-based GM instrument override ({@code 0..127}), or {@code null}
     * @return merged ABC notation score
     */
    public static String assemble(List<String> pageTranscriptions, String fallbackTitle, Integer midiProgram) {
        if (pageTranscriptions == null || pageTranscriptions.isEmpty()) {
            return "";
        }

        List<String> cleanedPages = new ArrayList<>();
        for (String page : pageTranscriptions) {
            if (page != null && !page.isBlank()) {
                cleanedPages.add(page.replace("\r\n", "\n").replace("\r", "\n").trim());
            }
        }
        if (cleanedPages.isEmpty()) {
            return "";
        }

        StringBuilder merged = new StringBuilder();
        String firstPage = cleanedPages.get(0);

        // Ensure canonical X:, T:, and K: exist on page 1
        if (!Pattern.compile("(?m)^\\s*X\\s*:").matcher(firstPage).find()) {
            merged.append("X:1\n");
        }
        if (!Pattern.compile("(?m)^\\s*T\\s*:").matcher(firstPage).find()) {
            String title = (fallbackTitle != null && !fallbackTitle.isBlank()) ? fallbackTitle.trim() : "Imported Sheet Music";
            merged.append("T:").append(title).append('\n');
        }
        merged.append(firstPage);

        // Append subsequent pages' music bodies with page comments
        for (int i = 1; i < cleanedPages.size(); i++) {
            String body = stripHeaders(cleanedPages.get(i));
            if (!body.isBlank()) {
                merged.append("\n% --- Page ").append(i + 1).append(" ---\n");
                merged.append(body);
            }
        }

        String result = merged.toString().trim();
        if (midiProgram != null) {
            result = new MusicPlaybackService(null).applyInstrumentOverride(result, midiProgram);
        }
        return result;
    }

    /**
     * Strips leading ABC tune headers ({@code X:}, {@code T:}, {@code C:}, {@code M:}, {@code L:},
     * {@code Q:}, {@code K:}, and leading {@code %%MIDI}) from a continuation page while retaining
     * inline voice declarations ({@code V:}) and all music notation lines.
     *
     * @param abcText raw ABC page text
     * @return music body lines only
     */
    static String stripHeaders(String abcText) {
        if (abcText == null || abcText.isBlank()) {
            return "";
        }
        String[] lines = abcText.replace("\r\n", "\n").split("\n");
        boolean foundKey = false;
        int bodyStart = 0;

        for (int i = 0; i < lines.length; i++) {
            String trimmed = lines[i].trim();
            if (KEY_LINE_PATTERN.matcher(trimmed).matches()) {
                foundKey = true;
                bodyStart = i + 1;
                break;
            }
        }

        if (!foundKey) {
            // Skip any leading metadata headers if K: was omitted on a continuation page
            while (bodyStart < lines.length) {
                String t = lines[bodyStart].trim();
                Matcher m = HEADER_LINE_PATTERN.matcher(t);
                if (t.isEmpty() || t.startsWith("%%") || (m.matches() && !"V".equalsIgnoreCase(m.group(1)) && !"w".equalsIgnoreCase(m.group(1)))) {
                    bodyStart++;
                } else {
                    break;
                }
            }
        } else {
            // Skip duplicate %%MIDI program lines immediately after K: on continuation pages
            while (bodyStart < lines.length && lines[bodyStart].trim().startsWith("%%MIDI")) {
                bodyStart++;
            }
        }

        StringBuilder body = new StringBuilder();
        for (int i = bodyStart; i < lines.length; i++) {
            if (!body.isEmpty()) {
                body.append('\n');
            }
            body.append(lines[i]);
        }
        return body.toString().trim();
    }
}
