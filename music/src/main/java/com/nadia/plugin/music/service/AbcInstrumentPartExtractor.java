package com.nadia.plugin.music.service;

import com.nadia.plugin.music.model.MidiInstrument;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses an ABC Notation (v2.1) score into per-instrument / per-voice standalone parts so users can
 * view, audition, and print either the full ensemble score or any individual instrument part.
 *
 * <p>Handles both multi-voice scores ({@code V:1 name="Violin" ...}, {@code [V:1] ...}, interleaved
 * voice blocks across pages) and single-instrument scores ({@code %%MIDI program <N>}).</p>
 */
public final class AbcInstrumentPartExtractor {

    /** Matches a voice header line ({@code V:1 name="Violin" clef=treble}). */
    private static final Pattern VOICE_LINE_PATTERN = Pattern.compile("^\\s*V\\s*:\\s*([^\\s]+)(.*)$");

    /** Matches an inline voice marker at the start of a music line ({@code [V:1] C D E F |}). */
    private static final Pattern INLINE_VOICE_PATTERN = Pattern.compile("^\\s*\\[\\s*V\\s*:\\s*([^\\]\\s]+)[^\\]]*\\](.*)$");

    /** Extracts {@code name="..."} or {@code nm="..."} from a {@code V:} declaration. */
    private static final Pattern VOICE_NAME_PATTERN = Pattern.compile("(?i)\\b(?:name|nm)\\s*=\\s*(?:\"([^\"]+)\"|([^\\s]+))");

    /** Matches {@code %%MIDI program <N>}. */
    private static final Pattern MIDI_PROGRAM_PATTERN = Pattern.compile("(?i)^\\s*%%MIDI\\s+program\\s+(?:\\d+\\s+)?(\\d+)\\s*$");

    /** Matches {@code K:...} key signature line. */
    private static final Pattern KEY_LINE_PATTERN = Pattern.compile("^\\s*K\\s*:.*$");

    /** Matches {@code T:...} title line. */
    private static final Pattern TITLE_LINE_PATTERN = Pattern.compile("^\\s*T\\s*:\\s*(.+)$");

    /**
     * Represents a selectable instrument/voice part extracted from an ABC score.
     *
     * @param voiceId        voice identifier (e.g., {@code "1"}, {@code "2"}, or {@code "ALL"})
     * @param instrumentName human-readable instrument name (e.g., {@code "Violin"}, {@code "Cello"})
     * @param category       musical family category (e.g., {@code "Strings"}, {@code "Brass"}, or {@code "Ensemble"})
     * @param midiProgram    0-based GM program number if known, or {@code null}
     * @param abcScore       complete, valid standalone ABC score for this part
     */
    public record InstrumentPart(
            String voiceId,
            String instrumentName,
            String category,
            Integer midiProgram,
            String abcScore) {

        /**
         * Returns a clean display label for dropdowns and print headers.
         *
         * @return formatted label (e.g., {@code "Strings — Violin (V:1)"})
         */
        public String displayLabel() {
            if ("ALL".equals(voiceId)) {
                return instrumentName;
            }
            String catPrefix = (category != null && !category.isBlank()) ? category + " — " : "";
            return catPrefix + instrumentName + " (V:" + voiceId + ")";
        }
    }

    /**
     * Private utility constructor.
     */
    private AbcInstrumentPartExtractor() {
        // Utility class
    }

    /**
     * Extracts all instrument parts present in an ABC score. For multi-voice scores, returns one
     * {@link InstrumentPart} per voice; for single-instrument scores, returns the single instrument part.
     *
     * @param abcScore full ABC notation score
     * @return ordered list of instrument parts (empty if {@code abcScore} is blank)
     */
    public static List<InstrumentPart> extractParts(String abcScore) {
        if (abcScore == null || abcScore.isBlank()) {
            return List.of();
        }
        String normalized = abcScore.replace("\r\n", "\n").replace("\r", "\n").trim();
        String[] lines = normalized.split("\n");

        List<String> globalHeaders = new ArrayList<>();
        Map<String, String> voiceDeclAttrs = new LinkedHashMap<>();
        Map<String, String> voiceNames = new LinkedHashMap<>();
        Map<String, Integer> voicePrograms = new LinkedHashMap<>();
        Map<String, List<String>> voiceLines = new LinkedHashMap<>();

        boolean seenKey = false;
        String currentVoice = null;
        Integer globalProgram = null;
        String scoreTitle = "Score";

        for (String rawLine : lines) {
            String trimmed = rawLine.trim();

            Matcher titleMatcher = TITLE_LINE_PATTERN.matcher(trimmed);
            if (titleMatcher.matches() && "Score".equals(scoreTitle)) {
                scoreTitle = titleMatcher.group(1).trim();
            }

            Matcher voiceMatcher = VOICE_LINE_PATTERN.matcher(trimmed);
            if (voiceMatcher.matches()) {
                String vId = voiceMatcher.group(1).trim();
                String attrs = voiceMatcher.group(2) != null ? voiceMatcher.group(2).trim() : "";
                voiceLines.computeIfAbsent(vId, k -> new ArrayList<>());
                if (!attrs.isBlank() && !voiceDeclAttrs.containsKey(vId)) {
                    voiceDeclAttrs.put(vId, attrs);
                }
                Matcher nm = VOICE_NAME_PATTERN.matcher(attrs);
                if (nm.find()) {
                    String name = nm.group(1) != null ? nm.group(1).trim() : nm.group(2).trim();
                    if (!name.isBlank()) {
                        voiceNames.put(vId, name);
                    }
                }
                if (seenKey) {
                    currentVoice = vId;
                }
                continue;
            }

            Matcher inlineVoiceMatcher = INLINE_VOICE_PATTERN.matcher(trimmed);
            if (seenKey && inlineVoiceMatcher.matches()) {
                String vId = inlineVoiceMatcher.group(1).trim();
                String rest = inlineVoiceMatcher.group(2).trim();
                currentVoice = vId;
                voiceLines.computeIfAbsent(vId, k -> new ArrayList<>());
                if (!rest.isEmpty()) {
                    voiceLines.get(vId).add(rest);
                }
                continue;
            }

            Matcher progMatcher = MIDI_PROGRAM_PATTERN.matcher(trimmed);
            if (progMatcher.matches()) {
                int prog = Math.max(0, Math.min(127, Integer.parseInt(progMatcher.group(1))));
                if (currentVoice != null) {
                    voicePrograms.put(currentVoice, prog);
                } else {
                    globalProgram = prog;
                }
                continue;
            }

            if (!seenKey) {
                globalHeaders.add(rawLine);
                if (KEY_LINE_PATTERN.matcher(trimmed).matches()) {
                    seenKey = true;
                }
                continue;
            }

            // Music body line after K:
            if (currentVoice != null) {
                voiceLines.computeIfAbsent(currentVoice, k -> new ArrayList<>()).add(rawLine);
            } else {
                // Single-voice score without explicit V:
                voiceLines.computeIfAbsent("1", k -> new ArrayList<>()).add(rawLine);
            }
        }

        // If no explicit multi-voice declarations were found, return the single instrument part
        if (voiceLines.size() <= 1) {
            String vId = voiceLines.isEmpty() ? "1" : voiceLines.keySet().iterator().next();
            Integer prog = voicePrograms.getOrDefault(vId, globalProgram);
            ResolvedInstrument resolved = resolveInstrumentMeta(voiceNames.get(vId), prog);
            return List.of(new InstrumentPart(vId, resolved.name(), resolved.category(), prog, normalized));
        }

        // Build a complete, standalone ABC score for each voice/instrument
        List<InstrumentPart> parts = new ArrayList<>(voiceLines.size());
        for (Map.Entry<String, List<String>> entry : voiceLines.entrySet()) {
            String vId = entry.getKey();
            List<String> body = entry.getValue();
            if (body.isEmpty()) {
                continue;
            }
            Integer prog = voicePrograms.getOrDefault(vId, globalProgram);
            ResolvedInstrument resolved = resolveInstrumentMeta(voiceNames.get(vId), prog);

            StringBuilder partAbc = new StringBuilder();
            boolean titleUpdated = false;
            for (String hLine : globalHeaders) {
                if (!titleUpdated && TITLE_LINE_PATTERN.matcher(hLine.trim()).matches()) {
                    partAbc.append("T:").append(scoreTitle).append(" — ").append(resolved.name()).append('\n');
                    titleUpdated = true;
                } else {
                    partAbc.append(hLine).append('\n');
                }
            }
            if (!titleUpdated) {
                partAbc.insert(0, "T:" + scoreTitle + " — " + resolved.name() + "\n");
            }
            String attrs = voiceDeclAttrs.getOrDefault(vId, "");
            partAbc.append("V:").append(vId);
            if (!attrs.isBlank()) {
                partAbc.append(' ').append(attrs);
            }
            partAbc.append('\n');
            if (prog != null) {
                partAbc.append("%%MIDI program ").append(prog).append('\n');
            }
            for (String mLine : body) {
                partAbc.append(mLine).append('\n');
            }
            parts.add(new InstrumentPart(vId, resolved.name(), resolved.category(), prog, partAbc.toString().trim()));
        }

        return parts;
    }

    /** Internal resolved instrument display name and family category. */
    private record ResolvedInstrument(String name, String category) {}

    /** Resolves instrument display name and family category from a voice name and/or GM program number. */
    private static ResolvedInstrument resolveInstrumentMeta(String explicitName, Integer gmProgram) {
        if (explicitName != null && !explicitName.isBlank()) {
            var match = MidiInstrument.findByNameOrProgram(explicitName);
            if (match.isPresent()) {
                return new ResolvedInstrument(explicitName.trim(), match.get().getCategory());
            }
            if (gmProgram != null) {
                var byProg = MidiInstrument.findByNameOrProgram(String.valueOf(gmProgram));
                if (byProg.isPresent()) {
                    return new ResolvedInstrument(explicitName.trim(), byProg.get().getCategory());
                }
            }
            return new ResolvedInstrument(explicitName.trim(), inferCategoryFromName(explicitName));
        }
        if (gmProgram != null) {
            var byProg = MidiInstrument.findByNameOrProgram(String.valueOf(gmProgram));
            if (byProg.isPresent()) {
                return new ResolvedInstrument(byProg.get().getDisplayName(), byProg.get().getCategory());
            }
            return new ResolvedInstrument("Instrument (GM " + gmProgram + ")", "Instrument");
        }
        return new ResolvedInstrument("Acoustic Grand Piano", "Piano");
    }

    /** Infers a musical family category from a free-form voice label when no GM program matches. */
    private static String inferCategoryFromName(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.contains("piano") || lower.contains("rh") || lower.contains("lh") || lower.contains("right") || lower.contains("left")) return "Piano";
        if (lower.contains("violin") || lower.contains("viola") || lower.contains("cello") || lower.contains("harp") || lower.contains("string")) return "Strings";
        if (lower.contains("trumpet") || lower.contains("horn") || lower.contains("trombone") || lower.contains("tuba") || lower.contains("brass")) return "Brass";
        if (lower.contains("flute") || lower.contains("clarinet") || lower.contains("oboe") || lower.contains("sax") || lower.contains("bassoon")) return "Woodwind";
        if (lower.contains("drum") || lower.contains("timpani") || lower.contains("marimba") || lower.contains("perc") || lower.contains("bell")) return "Percussion";
        if (lower.contains("guitar")) return "Guitar";
        if (lower.contains("bass")) return "Bass";
        if (lower.contains("organ") || lower.contains("accordion")) return "Organ";
        return "Voice";
    }
}
