package com.nadia.plugin.music;

import com.nadia.plugin.music.service.AbcInstrumentPartExtractor;
import com.nadia.plugin.music.service.MusicPlaybackService;
import com.nadia.plugin.music.service.MusicSheetPrinter;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for {@link AbcInstrumentPartExtractor} and {@link MusicSheetPrinter#buildPrintableHtml(List)}.
 */
class AbcInstrumentPartExtractorTest {

    private static final String MULTI_INSTRUMENT_ABC = """
            X:1
            T:Chamber Trio
            C:Musician (Nadia)
            M:4/4
            L:1/8
            Q:1/4=116
            K:G
            V:1 name="Violin" clef=treble
            %%MIDI program 40
            | G2 B2 d2 g2 | f2 e2 d4 |
            V:2 name="Flute" clef=treble
            %%MIDI program 73
            | d2 g2 b2 d'2 | c'2 b2 a4 |
            V:3 name="Cello" clef=bass
            %%MIDI program 42
            | G,4 B,4 | D4 D,4 |
            """;

    @Test
    void extractsEachInstrumentAsStandalonePlayableAbcPart() {
        List<AbcInstrumentPartExtractor.InstrumentPart> parts =
                AbcInstrumentPartExtractor.extractParts(MULTI_INSTRUMENT_ABC);

        assertEquals(3, parts.size());

        AbcInstrumentPartExtractor.InstrumentPart violin = parts.get(0);
        assertEquals("1", violin.voiceId());
        assertEquals("Violin", violin.instrumentName());
        assertEquals("Strings", violin.category());
        assertEquals(40, violin.midiProgram());
        assertTrue(violin.abcScore().contains("T:Chamber Trio — Violin"));
        assertTrue(violin.abcScore().contains("%%MIDI program 40"));
        assertTrue(violin.abcScore().contains("| G2 B2 d2 g2 |"));
        assertFalse(violin.abcScore().contains("| G,4 B,4 |"));

        AbcInstrumentPartExtractor.InstrumentPart flute = parts.get(1);
        assertEquals("Flute", flute.instrumentName());
        assertEquals("Woodwind", flute.category());
        assertEquals(73, flute.midiProgram());

        AbcInstrumentPartExtractor.InstrumentPart cello = parts.get(2);
        assertEquals("Cello", cello.instrumentName());
        assertEquals("Strings", cello.category());
        assertEquals(42, cello.midiProgram());
        assertTrue(cello.abcScore().contains("clef=bass"));

        // Verify every extracted part passes ABC validation
        MusicPlaybackService playback = new MusicPlaybackService(null);
        for (AbcInstrumentPartExtractor.InstrumentPart part : parts) {
            assertTrue(playback.validate(part.abcScore()).valid(),
                    "Extracted part should be valid ABC: " + part.displayLabel());
        }
    }

    @Test
    void buildsPrintableHtmlWithPageBreaksBetweenInstrumentParts() {
        List<AbcInstrumentPartExtractor.InstrumentPart> parts =
                AbcInstrumentPartExtractor.extractParts(MULTI_INSTRUMENT_ABC);
        String html = MusicSheetPrinter.buildPrintableHtml(parts);

        assertTrue(html.contains("Strings — Violin (V:1)"));
        assertTrue(html.contains("Woodwind — Flute (V:2)"));
        assertTrue(html.contains("Strings — Cello (V:3)"));
        assertTrue(html.contains("part-break"));
        assertTrue(html.contains("oneSvgPerLine: true"));
    }
}
