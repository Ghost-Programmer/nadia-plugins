package com.nadia.plugin.music;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginChatTurn;
import com.nadia.plugin.music.model.MidiInstrument;
import com.nadia.plugin.music.service.AudiverisOmrService;
import com.nadia.plugin.music.service.MusicPlaybackService;
import com.nadia.plugin.music.service.MusicXmlToAbcConverter;
import com.nadia.plugin.music.service.SheetMusicImportService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Unit tests for Phase 3: {@link MusicXmlToAbcConverter} (plain XML and compressed {@code .mxl})
 * and {@link AudiverisOmrService} detection + automatic fallback to Vision AI ({@code @Musician}).
 */
class AudiverisAndMusicXmlTest {

    private static final String SAMPLE_MUSICXML = """
            <?xml version="1.0" encoding="UTF-8"?>
            <score-partwise version="3.1">
              <work><work-title>Spring Duet</work-title></work>
              <identification><creator type="composer">A. Composer</creator></identification>
              <part-list>
                <score-part id="P1">
                  <part-name>Violin</part-name>
                  <midi-instrument id="P1-I1"><midi-program>41</midi-program></midi-instrument>
                </score-part>
                <score-part id="P2">
                  <part-name>Cello</part-name>
                  <midi-instrument id="P2-I1"><midi-program>43</midi-program></midi-instrument>
                </score-part>
              </part-list>
              <part id="P1">
                <measure number="1">
                  <attributes>
                    <divisions>2</divisions>
                    <key><fifths>1</fifths><mode>major</mode></key>
                    <time><beats>4</beats><beat-type>4</beat-type></time>
                    <clef><sign>G</sign><line>2</line></clef>
                  </attributes>
                  <direction><sound tempo="108"/></direction>
                  <note><pitch><step>G</step><octave>4</octave></pitch><duration>2</duration><voice>1</voice></note>
                  <note><pitch><step>B</step><octave>4</octave></pitch><duration>2</duration><voice>1</voice></note>
                  <note><pitch><step>D</step><octave>5</octave></pitch><duration>2</duration><voice>1</voice></note>
                  <note><chord/><pitch><step>G</step><octave>5</octave></pitch><duration>2</duration><voice>1</voice></note>
                  <note><rest/><duration>2</duration><voice>1</voice></note>
                </measure>
              </part>
              <part id="P2">
                <measure number="1">
                  <attributes>
                    <divisions>2</divisions>
                    <clef><sign>F</sign><line>4</line></clef>
                  </attributes>
                  <note><pitch><step>G</step><octave>3</octave></pitch><duration>4</duration><voice>1</voice></note>
                  <note><pitch><step>D</step><octave>3</octave></pitch><duration>4</duration><voice>1</voice></note>
                </measure>
              </part>
            </score-partwise>
            """;

    @Test
    void convertsMultiPartMusicXmlAndCompressedMxlToPlayableAbc(@TempDir Path tempDir) throws Exception {
        String abc = MusicXmlToAbcConverter.convertXmlString(SAMPLE_MUSICXML, "Fallback", null);
        assertTrue(abc.contains("T:Spring Duet"));
        assertTrue(abc.contains("C:A. Composer"));
        assertTrue(abc.contains("M:4/4"));
        assertTrue(abc.contains("Q:1/4=108"));
        assertTrue(abc.contains("K:G"));
        assertTrue(abc.contains("V:1 name=\"Violin\" clef=treble"));
        assertTrue(abc.contains("%%MIDI program 40"));
        assertTrue(abc.contains("[dg]2"));
        assertTrue(abc.contains("z2"));
        assertTrue(abc.contains("V:2 name=\"Cello\" clef=bass"));
        assertTrue(abc.contains("%%MIDI program 42"));
        assertTrue(abc.contains("G,4 D,4"));

        // Verify compressed .mxl archive extraction
        Path mxlFile = tempDir.resolve("spring-duet.mxl");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(mxlFile))) {
            zos.putNextEntry(new ZipEntry("META-INF/container.xml"));
            zos.write("""
                    <?xml version="1.0" encoding="UTF-8"?>
                    <container><rootfiles><rootfile full-path="score.musicxml"/></rootfiles></container>
                    """.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();

            zos.putNextEntry(new ZipEntry("score.musicxml"));
            zos.write(SAMPLE_MUSICXML.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }

        String fromMxl = MusicXmlToAbcConverter.convertFile(mxlFile, "Fallback", null);
        assertTrue(fromMxl.contains("T:Spring Duet"));
        assertTrue(fromMxl.contains("%%MIDI program 40"));

        // Verify resulting ABC validates cleanly and converts to MIDI
        MusicPlaybackService playback = new MusicPlaybackService(null);
        assertTrue(playback.validate(fromMxl).valid());
        assertNotNull(playback.convertToMidiSequence(fromMxl, null).sequence());
    }

    @Test
    void autoModeFallsBackToVisionAiWhenAudiverisIsNotInstalled(@TempDir Path tempDir) throws Exception {
        // Create a sample PNG sheet image
        BufferedImage img = new BufferedImage(300, 200, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 300, 200);
        g.dispose();
        Path pngPath = tempDir.resolve("sheet.png");
        ImageIO.write(img, "png", pngPath.toFile());

        NadiaPluginContext mockCtx = mock(NadiaPluginContext.class);
        when(mockCtx.getProperty(eq(MusicPlugin.PROP_AUDIVERIS_PATH), anyString())).thenReturn("");
        when(mockCtx.getProperty(eq(MusicPlugin.PROP_PDF_IMPORT_ENGINE), anyString())).thenReturn("AUTO");
        when(mockCtx.submitChatQuery(anyString(), anyString(), anyList(), eq("Musician"), any()))
                .thenReturn(List.of(new PluginChatTurn("Musician", """
                        ```abc
                        X:1
                        T:Fallback Tune
                        M:4/4
                        L:1/8
                        K:C
                        %%MIDI program 0
                        | C2 E2 G2 c2 |]
                        ```
                        """)));

        SheetMusicImportService importSvc = new SheetMusicImportService();
        try (SheetMusicImportService.PreparedSheetPages prepared = importSvc.preparePages(pngPath, "1")) {
            AudiverisOmrService omr = new AudiverisOmrService(mockCtx, new MusicPlaybackService(mockCtx));
            // Only test fallback assertion if Audiveris is not installed on the test host
            if (!omr.isAudiverisAvailable()) {
                AudiverisOmrService.SheetImportResult result = omr.transcribeWithFallback(
                        prepared,
                        AudiverisOmrService.SheetImportEngine.AUTO,
                        MidiInstrument.ACOUSTIC_GRAND_PIANO,
                        null
                );
                assertFalse(result.usedAudiveris());
                assertEquals("Vision AI (@Musician)", result.engineUsed());
                assertTrue(result.abcNotation().contains("T:Fallback Tune"));
                assertTrue(result.validationReport().valid());

                // Explicit AUDIVERIS mode should throw a helpful setup message when missing
                IOException ex = assertThrows(IOException.class, () -> omr.transcribeWithFallback(
                        prepared,
                        AudiverisOmrService.SheetImportEngine.AUDIVERIS,
                        null,
                        null
                ));
                assertTrue(ex.getMessage().contains("Audiveris is not installed"));
            }
        }
    }
}
