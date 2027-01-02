package com.nadia.plugin.music.model;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Curated catalog of General MIDI (GM1) melodic instruments for the Music plugin's
 * prompt composer, {@code Musician} staff directives, and {@code abc2midi} / {@code javax.sound.midi} playback.
 *
 * <p>Each constant carries its standard 0-based General MIDI program number ({@code 0..127}),
 * which maps directly to {@code %%MIDI program <N>} in ABC notation.</p>
 */
public enum MidiInstrument {

    /** Acoustic Grand Piano (GM 0). */
    ACOUSTIC_GRAND_PIANO(0, "Acoustic Grand Piano", "Piano"),
    /** Bright Acoustic Piano (GM 1). */
    BRIGHT_ACOUSTIC_PIANO(1, "Bright Acoustic Piano", "Piano"),
    /** Electric Piano (GM 4). */
    ELECTRIC_PIANO(4, "Electric Piano", "Piano"),
    /** Harpsichord (GM 6). */
    HARPSICHORD(6, "Harpsichord", "Piano"),
    /** Celesta (GM 8). */
    CELESTA(8, "Celesta", "Chromatic Percussion"),
    /** Glockenspiel (GM 9). */
    GLOCKENSPIEL(9, "Glockenspiel", "Chromatic Percussion"),
    /** Music Box (GM 10). */
    MUSIC_BOX(10, "Music Box", "Chromatic Percussion"),
    /** Vibraphone (GM 11). */
    VIBRAPHONE(11, "Vibraphone", "Chromatic Percussion"),
    /** Marimba (GM 12). */
    MARIMBA(12, "Marimba", "Chromatic Percussion"),
    /** Drawbar Organ (GM 16). */
    DRAWBAR_ORGAN(16, "Drawbar Organ", "Organ"),
    /** Church Organ (GM 19). */
    CHURCH_ORGAN(19, "Church Organ", "Organ"),
    /** Accordion (GM 21). */
    ACCORDION(21, "Accordion", "Organ"),
    /** Harmonica (GM 22). */
    HARMONICA(22, "Harmonica", "Organ"),
    /** Acoustic Guitar - Nylon (GM 24). */
    ACOUSTIC_GUITAR_NYLON(24, "Acoustic Guitar (Nylon)", "Guitar"),
    /** Acoustic Guitar - Steel (GM 25). */
    ACOUSTIC_GUITAR_STEEL(25, "Acoustic Guitar (Steel)", "Guitar"),
    /** Electric Guitar - Jazz (GM 26). */
    ELECTRIC_GUITAR_JAZZ(26, "Electric Guitar (Jazz)", "Guitar"),
    /** Electric Guitar - Clean (GM 27). */
    ELECTRIC_GUITAR_CLEAN(27, "Electric Guitar (Clean)", "Guitar"),
    /** Overdriven Guitar (GM 29). */
    OVERDRIVEN_GUITAR(29, "Overdriven Guitar", "Guitar"),
    /** Acoustic Bass (GM 32). */
    ACOUSTIC_BASS(32, "Acoustic Bass", "Bass"),
    /** Electric Bass - Finger (GM 33). */
    ELECTRIC_BASS_FINGER(33, "Electric Bass (Finger)", "Bass"),
    /** Violin (GM 40). */
    VIOLIN(40, "Violin", "Strings"),
    /** Viola (GM 41). */
    VIOLA(41, "Viola", "Strings"),
    /** Cello (GM 42). */
    CELLO(42, "Cello", "Strings"),
    /** Contrabass (GM 43). */
    CONTRABASS(43, "Contrabass", "Strings"),
    /** Pizzicato Strings (GM 45). */
    PIZZICATO_STRINGS(45, "Pizzicato Strings", "Strings"),
    /** Orchestral Harp (GM 46). */
    ORCHESTRAL_HARP(46, "Orchestral Harp", "Strings"),
    /** Timpani (GM 47). */
    TIMPANI(47, "Timpani", "Strings"),
    /** String Ensemble (GM 48). */
    STRING_ENSEMBLE(48, "String Ensemble", "Ensemble"),
    /** Choir Aahs (GM 52). */
    CHOIR_AAHS(52, "Choir Aahs", "Ensemble"),
    /** Trumpet (GM 56). */
    TRUMPET(56, "Trumpet", "Brass"),
    /** Trombone (GM 57). */
    TROMBONE(57, "Trombone", "Brass"),
    /** Tuba (GM 58). */
    TUBA(58, "Tuba", "Brass"),
    /** French Horn (GM 60). */
    FRENCH_HORN(60, "French Horn", "Brass"),
    /** Brass Section (GM 61). */
    BRASS_SECTION(61, "Brass Section", "Brass"),
    /** Soprano Sax (GM 64). */
    SOPRANO_SAX(64, "Soprano Sax", "Reed"),
    /** Alto Sax (GM 65). */
    ALTO_SAX(65, "Alto Sax", "Reed"),
    /** Tenor Sax (GM 66). */
    TENOR_SAX(66, "Tenor Sax", "Reed"),
    /** Oboe (GM 68). */
    OBOE(68, "Oboe", "Reed"),
    /** Bassoon (GM 70). */
    BASSOON(70, "Bassoon", "Reed"),
    /** Clarinet (GM 71). */
    CLARINET(71, "Clarinet", "Reed"),
    /** Piccolo (GM 72). */
    PICCOLO(72, "Piccolo", "Pipe"),
    /** Flute (GM 73). */
    FLUTE(73, "Flute", "Pipe"),
    /** Recorder (GM 74). */
    RECORDER(74, "Recorder", "Pipe"),
    /** Pan Flute (GM 75). */
    PAN_FLUTE(75, "Pan Flute", "Pipe"),
    /** Synth Lead - Square (GM 80). */
    SYNTH_LEAD_SQUARE(80, "Synth Lead (Square)", "Synth"),
    /** Synth Lead - Sawtooth (GM 81). */
    SYNTH_LEAD_SAWTOOTH(81, "Synth Lead (Sawtooth)", "Synth"),
    /** Synth Pad - Warm (GM 89). */
    SYNTH_PAD_WARM(89, "Synth Pad (Warm)", "Synth"),
    /** Sitar (GM 104). */
    SITAR(104, "Sitar", "Ethnic"),
    /** Banjo (GM 105). */
    BANJO(105, "Banjo", "Ethnic"),
    /** Bagpipe (GM 109). */
    BAGPIPE(109, "Bagpipe", "Ethnic"),
    /** Fiddle (GM 110). */
    FIDDLE(110, "Fiddle", "Ethnic"),
    /** Steel Drums (GM 114). */
    STEEL_DRUMS(114, "Steel Drums", "Percussive");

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
     * Returns a formatted label including the General MIDI program number.
     *
     * @return formatted label such as {@code "Violin (GM 40)"}
     */
    public String toDisplayLabel() {
        return displayName + " (GM " + programNumber + ")";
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
            if (inst.displayName.equalsIgnoreCase(trimmed)
                    || inst.name().equalsIgnoreCase(trimmed)
                    || inst.toDisplayLabel().equalsIgnoreCase(trimmed)) {
                return Optional.of(inst);
            }
        }
        for (MidiInstrument inst : values()) {
            if (inst.displayName.toLowerCase(Locale.ROOT).contains(lower)) {
                return Optional.of(inst);
            }
        }
        return Optional.empty();
    }

    /**
     * Returns all curated instruments matching an optional category filter.
     *
     * @param category optional category filter (null/blank returns all)
     * @return matching instruments
     */
    public static List<MidiInstrument> filterByCategory(String category) {
        if (category == null || category.isBlank() || "all".equalsIgnoreCase(category.trim())) {
            return List.of(values());
        }
        String filter = category.trim().toLowerCase(Locale.ROOT);
        return java.util.Arrays.stream(values())
                .filter(i -> i.category.toLowerCase(Locale.ROOT).contains(filter))
                .toList();
    }
}
