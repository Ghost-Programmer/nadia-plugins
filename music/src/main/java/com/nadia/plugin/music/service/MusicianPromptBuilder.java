package com.nadia.plugin.music.service;

import com.nadia.plugin.music.model.MidiInstrument;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Builds instrument-aware composition prompts for the {@code Musician} staff specialist and
 * extracts generated ABC notation blocks from the Musician's Markdown responses.
 */
public final class MusicianPromptBuilder {

    /** Matches a fenced ABC code block ({@code ```abc ... ```} or {@code ~~~abc ... ~~~}) inside a Markdown response. */
    private static final Pattern FENCED_ABC_PATTERN =
            Pattern.compile("(?is)(?:```|~~~)(?:\\s*(?:abc|abcnotation|abc-notation|music|sheetmusic|text))?\\s*\\r?\\n(.*?)\\s*(?:```|~~~)");

    /** Matches an unfenced ABC block starting at {@code X:<digits>}. */
    private static final Pattern RAW_ABC_START_PATTERN = Pattern.compile("(?m)^\\s*X\\s*:\\s*\\d+.*");

    /**
     * Private utility constructor.
     */
    private MusicianPromptBuilder() {
        // Utility class
    }

    /**
     * Compiles a complete composition prompt for the {@code Musician} staff member, explicitly
     * embedding the user's chosen instrument(s) and their General MIDI {@code %%MIDI program}
     * numbers along with optional musical parameters (style, key, meter, tempo).
     *
     * @param userPrompt  user's creative music request
     * @param instruments ordered list of chosen instruments (may be empty for composer's choice)
     * @param style       optional genre or style hint (e.g., {@code "Celtic"}, {@code "Jazz"}, or {@code "Auto"})
     * @param key         optional musical key (e.g., {@code "D"}, {@code "Am"}, or {@code "Auto"})
     * @param meter       optional time signature (e.g., {@code "4/4"}, {@code "3/4"}, {@code "6/8"}, or {@code "Auto"})
     * @param tempoBpm    optional tempo in BPM (e.g., {@code "120"} or {@code "Auto"})
     * @return compiled prompt string ready to send to the {@code Musician} staff persona
     */
    public static String buildCompositionPrompt(
            String userPrompt,
            List<MidiInstrument> instruments,
            String style,
            String key,
            String meter,
            String tempoBpm) {
        StringBuilder sb = new StringBuilder();
        sb.append("Compose an original piece of music in valid ABC Notation (version 2.1).\n\n");
        sb.append("Creative Request:\n");
        sb.append(userPrompt != null && !userPrompt.isBlank()
                ? userPrompt.trim()
                : "Compose a memorable original melodic piece with clear phrasing and musical development.");
        sb.append("\n\n");

        // Embed chosen instruments explicitly into the prompt sent to Musician
        if (instruments != null && !instruments.isEmpty()) {
            sb.append("Required Instrument(s):\n");
            if (instruments.size() == 1) {
                MidiInstrument inst = instruments.get(0);
                sb.append("- Primary Instrument: ").append(inst.getDisplayName())
                        .append(" (`%%MIDI program ").append(inst.getProgramNumber()).append("`)\n");
                sb.append("- Include `%%MIDI program ").append(inst.getProgramNumber())
                        .append("` immediately after the `K:` header and write idiomatically for ")
                        .append(inst.getDisplayName()).append(".\n");
            } else {
                for (int i = 0; i < instruments.size(); i++) {
                    MidiInstrument inst = instruments.get(i);
                    sb.append("- Voice `V:").append(i + 1).append("`: ").append(inst.getDisplayName())
                            .append(" (`%%MIDI program ").append(inst.getProgramNumber()).append("`)\n");
                }
                sb.append("- Use multi-voice ABC notation (`V:1`, `V:2`, ...) with each voice declaring its own `%%MIDI program <N>` directive.\n");
            }
            sb.append("\n");
        }

        // Optional musical constraints
        List<String> constraints = new ArrayList<>();
        if (isExplicitParam(style)) {
            constraints.add("Genre / Style: " + style.trim());
        }
        if (isExplicitParam(key)) {
            constraints.add("Key Signature: " + key.trim());
        }
        if (isExplicitParam(meter)) {
            constraints.add("Time Signature: " + meter.trim());
        }
        if (isExplicitParam(tempoBpm)) {
            constraints.add("Tempo: Q:1/4=" + tempoBpm.trim());
        }
        if (!constraints.isEmpty()) {
            sb.append("Musical Parameters:\n");
            for (String c : constraints) {
                sb.append("- ").append(c).append("\n");
            }
            sb.append("\n");
        }

        sb.append("Output Requirements:\n");
        sb.append("- Include complete ABC headers (`X:1`, `T:`, `C:Musician (Nadia)`, `M:`, `L:`, `Q:`, `K:`) and `%%MIDI program` directives.\n");
        sb.append("- Output the complete score inside a single fenced ```abc code block so it renders as musical staves and plays directly via abc2midi and javax.sound.midi.\n");
        return sb.toString();
    }

    /**
     * Extracts the first valid ABC notation block from a Markdown response produced by the
     * {@code Musician} staff specialist.
     *
     * @param markdownResponse full Markdown reply from the Musician
     * @return extracted ABC notation text, or {@link Optional#empty()} if no ABC block was found
     */
    public static Optional<String> extractAbcFromResponse(String markdownResponse) {
        if (markdownResponse == null || markdownResponse.isBlank()) {
            return Optional.empty();
        }
        Matcher fenced = FENCED_ABC_PATTERN.matcher(markdownResponse);
        while (fenced.find()) {
            String candidate = fenced.group(1).trim();
            if (candidate.contains("K:") || candidate.contains("X:") || candidate.contains("M:")) {
                return Optional.of(candidate);
            }
        }
        Matcher raw = RAW_ABC_START_PATTERN.matcher(markdownResponse);
        if (raw.find()) {
            String tail = markdownResponse.substring(raw.start()).trim();
            // Stop before trailing prose separated by a blank line once K: has appeared
            if (tail.contains("K:")) {
                String[] lines = tail.split("\\r?\\n");
                StringBuilder abc = new StringBuilder();
                boolean seenKey = false;
                for (String line : lines) {
                    if (line.trim().startsWith("K:")) {
                        seenKey = true;
                    }
                    if (seenKey && line.trim().isEmpty()) {
                        break;
                    }
                    if (!abc.isEmpty()) {
                        abc.append('\n');
                    }
                    abc.append(line);
                }
                return Optional.of(abc.toString().trim());
            }
        }
        return Optional.empty();
    }

    /**
     * Checks whether a dropdown parameter value is an explicit constraint rather than {@code Auto} or blank.
     *
     * @param value parameter string
     * @return {@code true} if explicitly specified
     */
    private static boolean isExplicitParam(String value) {
        return value != null && !value.isBlank() && !"Auto".equalsIgnoreCase(value.trim());
    }
}
