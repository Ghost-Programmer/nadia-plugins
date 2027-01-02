package com.nadia.plugin.music.model;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Curated catalog of General MIDI (GM1) melodic and percussive instruments for the Music plugin's
 * prompt composer, {@code Musician} staff directives, and {@code abc2midi} / {@code javax.sound.midi} playback.
 *
 * <p>Instruments are organized into clear musical families ({@code Bass}, {@code Brass}, {@code Ensemble},
 * {@code Ethnic}, {@code Guitar}, {@code Organ}, {@code Percussion}, {@code Piano}, {@code Strings},
 * {@code Synth}, {@code Woodwind}) and sorted alphabetically by category, then by instrument name.</p>
 */
public enum MidiInstrument {

    // --- Bass ---
    /** Acoustic Bass (GM 32). */
    ACOUSTIC_BASS(32, "Acoustic Bass", "Bass"),
    /** Electric Bass - Finger (GM 33). */
    ELECTRIC_BASS_FINGER(33, "Electric Bass (Finger)", "Bass"),

    // --- Brass ---
    /** Brass Section (GM 61). */
    BRASS_SECTION(61, "Brass Section", "Brass"),
    /** French Horn (GM 60). */
    FRENCH_HORN(60, "French Horn", "Brass"),
    /** Trombone (GM 57). */
    TROMBONE(57, "Trombone", "Brass"),
    /** Trumpet (GM 56). */
    TRUMPET(56, "Trumpet", "Brass"),
    /** Tuba (GM 58). */
    TUBA(58, "Tuba", "Brass"),

    // --- Ensemble ---
    /** Choir Aahs (GM 52). */
    CHOIR_AAHS(52, "Choir Aahs", "Ensemble"),
    /** String Ensemble (GM 48). */
    STRING_ENSEMBLE(48, "String Ensemble", "Ensemble"),

    // --- Ethnic ---
    /** Bagpipe (GM 109). */
    BAGPIPE(109, "Bagpipe", "Ethnic"),
    /** Banjo (GM 105). */
    BANJO(105, "Banjo", "Ethnic"),
    /** Fiddle (GM 110). */
    FIDDLE(110, "Fiddle", "Ethnic"),
    /** Sitar (GM 104). */
    SITAR(104, "Sitar", "Ethnic"),

    // --- Guitar ---
    /** Acoustic Guitar - Nylon (GM 24). */
    ACOUSTIC_GUITAR_NYLON(24, "Acoustic Guitar (Nylon)", "Guitar"),
    /** Acoustic Guitar - Steel (GM 25). */
    ACOUSTIC_GUITAR_STEEL(25, "Acoustic Guitar (Steel)", "Guitar"),
    /** Electric Guitar - Clean (GM 27). */
    ELECTRIC_GUITAR_CLEAN(27, "Electric Guitar (Clean)", "Guitar"),
    /** Electric Guitar - Jazz (GM 26). */
    ELECTRIC_GUITAR_JAZZ(26, "Electric Guitar (Jazz)", "Guitar"),
    /** Overdriven Guitar (GM 29). */
    OVERDRIVEN_GUITAR(29, "Overdriven Guitar", "Guitar"),

    // --- Organ ---
    /** Accordion (GM 21). */
    ACCORDION(21, "Accordion", "Organ"),
    /** Church Organ (GM 19). */
    CHURCH_ORGAN(19, "Church Organ", "Organ"),
    /** Drawbar Organ (GM 16). */
    DRAWBAR_ORGAN(16, "Drawbar Organ", "Organ"),
    /** Harmonica (GM 22). */
    HARMONICA(22, "Harmonica", "Organ"),

    // --- Percussion ---
    /** Agogo bells (GM 113). */
    AGOGO(113, "Agogo", "Percussion"),
    /** Celesta (GM 8). */
    CELESTA(8, "Celesta", "Percussion"),
    /** Glockenspiel (GM 9). */
    GLOCKENSPIEL(9, "Glockenspiel", "Percussion"),
    /** Kalimba (GM 108). */
    KALIMBA(108, "Kalimba", "Percussion"),
    /** Marimba (GM 12). */
    MARIMBA(12, "Marimba", "Percussion"),
    /** Melodic Tom (GM 117). */
    MELODIC_TOM(117, "Melodic Tom", "Percussion"),
    /** Music Box (GM 10). */
    MUSIC_BOX(10, "Music Box", "Percussion"),
    /** Steel Drums (GM 114). */
    STEEL_DRUMS(114, "Steel Drums", "Percussion"),
    /** Synth Drum (GM 118). */
    SYNTH_DRUM(118, "Synth Drum", "Percussion"),
    /** Taiko Drum (GM 116). */
    TAIKO_DRUM(116, "Taiko Drum", "Percussion"),
    /** Timpani (GM 47). */
    TIMPANI(47, "Timpani", "Percussion"),
    /** Tinkle Bell (GM 112). */
    TINKLE_BELL(112, "Tinkle Bell", "Percussion"),
    /** Tubular Bells (GM 14). */
    TUBULAR_BELLS(14, "Tubular Bells", "Percussion"),
    /** Vibraphone (GM 11). */
    VIBRAPHONE(11, "Vibraphone", "Percussion"),
    /** Woodblock (GM 115). */
    WOODBLOCK(115, "Woodblock", "Percussion"),
    /** Xylophone (GM 13). */
    XYLOPHONE(13, "Xylophone", "Percussion"),

    // --- Piano ---
    /** Acoustic Grand Piano (GM 0). */
    ACOUSTIC_GRAND_PIANO(0, "Acoustic Grand Piano", "Piano"),
    /** Bright Acoustic Piano (GM 1). */
    BRIGHT_ACOUSTIC_PIANO(1, "Bright Acoustic Piano", "Piano"),
    /** Electric Piano (GM 4). */
    ELECTRIC_PIANO(4, "Electric Piano", "Piano"),
    /** Harpsichord (GM 6). */
    HARPSICHORD(6, "Harpsichord", "Piano"),

    // --- Strings ---
    /** Cello (GM 42). */
    CELLO(42, "Cello", "Strings"),
    /** Contrabass (GM 43). */
    CONTRABASS(43, "Contrabass", "Strings"),
    /** Orchestral Harp (GM 46). */
    ORCHESTRAL_HARP(46, "Orchestral Harp", "Strings"),
    /** Pizzicato Strings (GM 45). */
    PIZZICATO_STRINGS(45, "Pizzicato Strings", "Strings"),
    /** Viola (GM 41). */
    VIOLA(41, "Viola", "Strings"),
    /** Violin (GM 40). */
    VIOLIN(40, "Violin", "Strings"),

    // --- Synth ---
    /** Synth Lead - Sawtooth (GM 81). */
    SYNTH_LEAD_SAWTOOTH(81, "Synth Lead (Sawtooth)", "Synth"),
    /** Synth Lead - Square (GM 80). */
    SYNTH_LEAD_SQUARE(80, "Synth Lead (Square)", "Synth"),
    /** Synth Pad - Warm (GM 89). */
    SYNTH_PAD_WARM(89, "Synth Pad (Warm)", "Synth"),

    // --- Woodwind ---
    /** Alto Sax (GM 65). */
    ALTO_SAX(65, "Alto Sax", "Woodwind"),
    /** Bassoon (GM 70). */
    BASSOON(70, "Bassoon", "Woodwind"),
    /** Clarinet (GM 71). */
    CLARINET(71, "Clarinet", "Woodwind"),
    /** Flute (GM 73). */
    FLUTE(73, "Flute", "Woodwind"),
    /** Oboe (GM 68). */
    OBOE(68, "Oboe", "Woodwind"),
    /** Pan Flute (GM 75). */
    PAN_FLUTE(75, "Pan Flute", "Woodwind"),
    /** Piccolo (GM 72). */
    PICCOLO(72, "Piccolo", "Woodwind"),
    /** Recorder (GM 74). */
    RECORDER(74, "Recorder", "Woodwind"),
    /** Soprano Sax (GM 64). */
    SOPRANO_SAX(64, "Soprano Sax", "Woodwind"),
    /** Tenor Sax (GM 66). */
    TENOR_SAX(66, "Tenor Sax", "Woodwind");

    /** Comparator sorting alphabetically by category, then alphabetically by display name. */
    private static final Comparator<MidiInstrument> BY_CATEGORY_THEN_NAME =
            Comparator.comparing(MidiInstrument::getCategory, String.CASE_INSENSITIVE_ORDER)
                    .thenComparing(MidiInstrument::getDisplayName, String.CASE_INSENSITIVE_ORDER);

    /** 0-based General MIDI program number ({@code 0..127}). */
    private final int programNumber;

    /** Human-readable display name. */
    private final String displayName;

    /** Instrument family category. */
    private final String category;

    /**
     * Constructs a MIDI instrument catalog entry.
     *
     * @param programNumber 0-based GM program number ({@code 0..127})
     * @param displayName   human-readable display name
     * @param category      instrument family category
     */
    MidiInstrument(int programNumber, String displayName, String category) {
        this.programNumber = programNumber;
        this.displayName = displayName;
        this.category = category;
    }

    /**
     * Returns the 0-based GM program number.
     *
     * @return program number ({@code 0..127})
     */
    public int getProgramNumber() {
        return programNumber;
    }

    /**
     * Returns the human-readable display name.
     *
     * @return display name
     */
    public String getDisplayName() {
        return displayName;
    }

    /**
     * Returns the instrument family category.
     *
     * @return category name
     */
    public String getCategory() {
        return category;
    }

    /**
     * Returns a formatted label including the category and General MIDI program number.
     *
     * @return formatted label such as {@code "Strings — Violin (GM 40)"}
     */
    public String toDisplayLabel() {
        return category + " — " + displayName + " (GM " + programNumber + ")";
    }

    /**
     * Resolves an instrument by display name, enum name, formatted label, or numeric GM program.
     *
     * @param query name, label, or GM program string
     * @return matching instrument if found
     */
    public static Optional<MidiInstrument> findByNameOrProgram(String query) {
        if (query == null || query.isBlank()) {
            return Optional.empty();
        }
        String trimmed = query.trim();
        try {
            int num = Integer.parseInt(trimmed);
            for (MidiInstrument inst : values()) {
                if (inst.programNumber == num) {
                    return Optional.of(inst);
                }
            }
            return Optional.empty();
        } catch (NumberFormatException ignored) {
            // Fall through to text match
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        for (MidiInstrument inst : values()) {
            String legacyLabel = inst.displayName + " (GM " + inst.programNumber + ")";
            if (inst.displayName.equalsIgnoreCase(trimmed)
                    || inst.name().equalsIgnoreCase(trimmed)
                    || inst.toDisplayLabel().equalsIgnoreCase(trimmed)
                    || legacyLabel.equalsIgnoreCase(trimmed)) {
                return Optional.of(inst);
            }
        }
        for (MidiInstrument inst : sortedByCategoryAndName()) {
            if (inst.displayName.toLowerCase(Locale.ROOT).contains(lower)) {
                return Optional.of(inst);
            }
        }
        return Optional.empty();
    }

    /**
     * Returns all curated instruments sorted alphabetically by category, then by instrument name.
     *
     * @return sorted immutable list of instruments
     */
    public static List<MidiInstrument> sortedByCategoryAndName() {
        return Arrays.stream(values()).sorted(BY_CATEGORY_THEN_NAME).toList();
    }

    /**
     * Returns all curated instruments matching an optional category filter, sorted alphabetically
     * by category and then by instrument name.
     *
     * @param category optional category filter (null/blank returns all)
     * @return matching sorted instruments
     */
    public static List<MidiInstrument> filterByCategory(String category) {
        if (category == null || category.isBlank() || "all".equalsIgnoreCase(category.trim())) {
            return sortedByCategoryAndName();
        }
        String filter = category.trim().toLowerCase(Locale.ROOT);
        return sortedByCategoryAndName().stream()
                .filter(i -> i.category.toLowerCase(Locale.ROOT).contains(filter))
                .toList();
    }
}
