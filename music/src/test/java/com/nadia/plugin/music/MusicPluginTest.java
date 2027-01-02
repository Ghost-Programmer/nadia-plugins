package com.nadia.plugin.music;

import com.nadia.plugin.music.model.MidiInstrument;
import com.nadia.plugin.music.service.MusicPlaybackService;
import com.nadia.plugin.music.service.MusicianPromptBuilder;
import com.nadia.plugin.music.tool.MusicToolExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for the {@code music} PF4J plugin: instrument catalog, Musician prompt builder,
 * ABC validation, MIDI conversion/export, and AI tool methods.
 */
class MusicPluginTest {

    private static final String VALID_ABC = """
            X:1
            T:Celtic Sunrise
            C:Musician (Nadia)
            M:6/8
            L:1/8
            Q:1/4=126
            K:D
            %%MIDI program 40
            |: d2 A F2 A | B2 d A3 | G2 B F2 A | E3 E2 A :|
            """;

    @Test
    void promptBuilderEmbedsSingleAndMultipleInstrumentsIntoMusicianPrompt() {
        String single = MusicianPromptBuilder.buildCompositionPrompt(
                "A gentle nocturne",
                List.of(MidiInstrument.ACOUSTIC_GRAND_PIANO),
                "Classical",
                "Dm",
                "3/4",
                "90"
        );
        assertTrue(single.contains("Acoustic Grand Piano"));
        assertTrue(single.contains("%%MIDI program 0"));
        assertTrue(single.contains("Key Signature: Dm"));
        assertTrue(single.contains("Time Signature: 3/4"));
        assertTrue(single.contains("Q:1/4=90"));

        String ensemble = MusicianPromptBuilder.buildCompositionPrompt(
                "Baroque chamber duet",
                List.of(MidiInstrument.VIOLIN, MidiInstrument.CELLO),
                "Baroque",
                "G",
                "4/4",
                "Auto"
        );
        assertTrue(ensemble.contains("V:1"));
        assertTrue(ensemble.contains("Violin"));
        assertTrue(ensemble.contains("%%MIDI program 40"));
        assertTrue(ensemble.contains("V:2"));
        assertTrue(ensemble.contains("Cello"));
        assertTrue(ensemble.contains("%%MIDI program 42"));
    }

    @Test
    void promptBuilderExtractsAbcFromMarkdownReply() {
        String reply = """
                Here is your original Celtic jig in D major for Violin!

                ```abc
                X:1
                T:Celtic Sunrise
                M:6/8
                L:1/8
                K:D
                %%MIDI program 40
                |: d2 A F2 A | B2 d A3 :|
                ```

                Enjoy playing it!
                """;
        Optional<String> extracted = MusicianPromptBuilder.extractAbcFromResponse(reply);
        assertTrue(extracted.isPresent());
        assertTrue(extracted.get().startsWith("X:1"));
        assertTrue(extracted.get().contains("%%MIDI program 40"));
    }

    @Test
    void playbackServiceValidatesAndExportsMidi(@TempDir Path tempDir) throws Exception {
        MusicPlaybackService service = new MusicPlaybackService(null);
        MusicPlaybackService.AbcValidationReport report = service.validate(VALID_ABC);
        assertTrue(report.valid());
        assertEquals("Celtic Sunrise", report.title());
        assertEquals("D", report.key());
        assertEquals("6/8", report.meter());
        assertEquals(List.of(40), report.midiPrograms());

        Path midiOut = tempDir.resolve("celtic-sunrise.mid");
        MusicPlaybackService.MidiConversionResult res = service.exportToMidiFile(VALID_ABC, midiOut, 73);
        assertNotNull(res.sequence());
        assertTrue(Files.isRegularFile(midiOut));
        assertTrue(Files.size(midiOut) > 20);
    }

    @Test
    void musicToolsListInstrumentsValidateAndSaveScores(@TempDir Path tempDir) {
        MusicPlaybackService service = new MusicPlaybackService(null);
        MusicToolExtension tools = new MusicToolExtension(service, null);

        String strings = tools.listMidiInstruments("Strings");
        assertTrue(strings.contains("Violin"));
        assertTrue(strings.contains("%%MIDI program 40"));

        // Verify expanded Percussion catalog and alphabetical category -> name ordering
        List<MidiInstrument> percussion = MidiInstrument.filterByCategory("Percussion");
        assertTrue(percussion.size() >= 14);
        assertTrue(percussion.contains(MidiInstrument.TAIKO_DRUM));
        assertTrue(percussion.contains(MidiInstrument.XYLOPHONE));
        assertTrue(percussion.contains(MidiInstrument.TUBULAR_BELLS));
        assertTrue(percussion.contains(MidiInstrument.STEEL_DRUMS));

        List<MidiInstrument> sorted = MidiInstrument.sortedByCategoryAndName();
        for (int i = 1; i < sorted.size(); i++) {
            MidiInstrument prev = sorted.get(i - 1);
            MidiInstrument curr = sorted.get(i);
            int catCmp = prev.getCategory().compareToIgnoreCase(curr.getCategory());
            assertTrue(catCmp < 0 || (catCmp == 0 && prev.getDisplayName().compareToIgnoreCase(curr.getDisplayName()) <= 0),
                    "Expected sorted by category then name: " + prev + " before " + curr);
        }

        String validation = tools.validateAbcNotation(VALID_ABC);
        assertTrue(validation.contains("valid"));
        assertTrue(validation.contains("Celtic Sunrise"));

        Path mdOut = tempDir.resolve("celtic-sunrise.md");
        String saveMsg = tools.saveAbcScore(mdOut.toString(), VALID_ABC, true);
        assertTrue(saveMsg.contains("Saved Markdown sheet music"));
        assertTrue(Files.isRegularFile(mdOut));

        String readBack = tools.readAbcScore(mdOut.toString());
        assertTrue(readBack.contains("Celtic Sunrise"));
        assertTrue(readBack.contains("```abc"));
    }
}
