package com.nadia.plugin.music;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginChatTurn;
import com.nadia.plugin.music.model.MidiInstrument;
import com.nadia.plugin.music.service.AbcScoreAssembler;
import com.nadia.plugin.music.service.MusicPlaybackService;
import com.nadia.plugin.music.service.SheetMusicImportService;
import com.nadia.plugin.music.service.VisionAbcTranscriber;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link SheetMusicImportService}, {@link AbcScoreAssembler}, and
 * {@link VisionAbcTranscriber} covering {@code .pdf}, {@code .png}, and {@code .jpg} inputs.
 */
class SheetMusicImportServiceTest {

    @Test
    void pageRangeParserHandlesAllRangesAndDuplicates() {
        assertEquals(List.of(0, 1, 2, 3), SheetMusicImportService.parsePageRange("All", 4));
        assertEquals(List.of(0, 1, 2), SheetMusicImportService.parsePageRange("1-3", 5));
        assertEquals(List.of(0, 2, 4), SheetMusicImportService.parsePageRange("1, 3, 5", 5));
        assertEquals(List.of(1, 2, 3), SheetMusicImportService.parsePageRange("4-2", 5));
    }

    @Test
    void rasterizesMultiPagePdfAndSupportsPngAndJpg(@TempDir Path tempDir) throws Exception {
        // 1. Create a synthetic 3-page PDF with drawn staff lines
        Path pdfPath = tempDir.resolve("sonata.pdf");
        try (PDDocument doc = new PDDocument()) {
            doc.getDocumentInformation().setTitle("Evening Sonata");
            doc.getDocumentInformation().setAuthor("Test Composer");
            for (int p = 0; p < 3; p++) {
                PDPage page = new PDPage();
                doc.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                    for (int line = 0; line < 5; line++) {
                        float y = 700 - line * 8;
                        cs.moveTo(60, y);
                        cs.lineTo(540, y);
                        cs.stroke();
                    }
                }
            }
            doc.save(pdfPath.toFile());
        }

        SheetMusicImportService service = new SheetMusicImportService();
        try (SheetMusicImportService.PreparedSheetPages pages = service.preparePages(pdfPath, "1-2")) {
            assertEquals(3, pages.totalSourcePages());
            assertEquals(2, pages.pageImages().size());
            assertEquals("Evening Sonata", pages.titleHint());
            assertEquals("Test Composer", pages.authorHint());
            for (Path img : pages.pageImages()) {
                assertTrue(Files.isRegularFile(img));
                assertTrue(Files.size(img) > 100);
            }
        }

        // 2. Test direct PNG and JPG sheet music images
        BufferedImage sampleImg = new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = sampleImg.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 400, 300);
        g.setColor(Color.BLACK);
        for (int line = 0; line < 5; line++) {
            g.drawLine(20, 80 + line * 10, 380, 80 + line * 10);
        }
        g.dispose();

        Path pngPath = tempDir.resolve("melody.png");
        Path jpgPath = tempDir.resolve("melody.jpg");
        ImageIO.write(sampleImg, "png", pngPath.toFile());
        ImageIO.write(sampleImg, "jpg", jpgPath.toFile());

        try (SheetMusicImportService.PreparedSheetPages pngPages = service.preparePages(pngPath, "all")) {
            assertEquals(1, pngPages.pageImages().size());
            assertTrue(Files.isRegularFile(pngPages.pageImages().get(0)));
        }
        try (SheetMusicImportService.PreparedSheetPages jpgPages = service.preparePages(jpgPath, "all")) {
            assertEquals(1, jpgPages.pageImages().size());
            assertTrue(Files.isRegularFile(jpgPages.pageImages().get(0)));
        }
    }

    @Test
    void transcriberChainsMultiPageVisionPromptsAndAssemblesScore(@TempDir Path tempDir) throws Exception {
        Path pdfPath = tempDir.resolve("duet.pdf");
        try (PDDocument doc = new PDDocument()) {
            doc.addPage(new PDPage());
            doc.addPage(new PDPage());
            doc.save(pdfPath.toFile());
        }

        NadiaPluginContext mockCtx = mock(NadiaPluginContext.class);
        List<String> capturedPrompts = new ArrayList<>();
        AtomicInteger callNum = new AtomicInteger(0);

        when(mockCtx.submitChatQuery(anyString(), anyString(), anyList(), eq("Musician"), any()))
                .thenAnswer(inv -> {
                    String prompt = inv.getArgument(1);
                    List<File> files = inv.getArgument(2);
                    assertNotNull(files);
                    assertEquals(1, files.size());
                    assertTrue(files.get(0).isFile());
                    capturedPrompts.add(prompt);

                    int n = callNum.incrementAndGet();
                    if (n == 1) {
                        return List.of(new PluginChatTurn("Musician", """
                                ```abc
                                X:1
                                T:Two-Page Waltz
                                M:3/4
                                L:1/8
                                Q:1/4=112
                                K:G
                                %%MIDI program 40
                                | G2 B2 d2 | g4 f2 |
                                ```
                                """));
                    }
                    return List.of(new PluginChatTurn("Musician", """
                            ```abc
                            X:1
                            T:Two-Page Waltz
                            K:G
                            | e2 d2 B2 | A4 G2 |]
                            ```
                            """));
                });

        SheetMusicImportService importService = new SheetMusicImportService();
        try (SheetMusicImportService.PreparedSheetPages prepared = importService.preparePages(pdfPath, "all")) {
            VisionAbcTranscriber transcriber = new VisionAbcTranscriber(mockCtx, new MusicPlaybackService(null));
            List<String> progressEvents = new ArrayList<>();
            VisionAbcTranscriber.TranscriptionResult res = transcriber.transcribe(
                    prepared,
                    MidiInstrument.VIOLIN,
                    (cur, tot) -> progressEvents.add(cur + "/" + tot)
            );

            assertEquals(2, res.pagesTranscribed());
            assertEquals(List.of("1/2", "2/2"), progressEvents);
            assertTrue(res.validationReport().valid());
            assertTrue(res.abcNotation().contains("T:Two-Page Waltz"));
            assertTrue(res.abcNotation().contains("%%MIDI program 40"));
            assertTrue(res.abcNotation().contains("% --- Page 2 ---"));
            assertTrue(res.abcNotation().contains("| e2 d2 B2 | A4 G2 |]"));
            // Page 2 prompt should include continuity context from Page 1
            assertTrue(capturedPrompts.get(1).contains("K:G"));
            assertTrue(capturedPrompts.get(1).contains("| G2 B2 d2 | g4 f2 |"));
        }
    }

    @Test
    void assemblerStripsDuplicateHeadersOnContinuationPages() {
        String merged = AbcScoreAssembler.assemble(
                List.of(
                        "X:1\nT:Test\nM:4/4\nL:1/8\nK:C\n| C2 E2 G2 c2 |",
                        "X:1\nT:Test\nK:C\n%%MIDI program 0\n| B2 A2 G2 E2 |]"
                ),
                "Fallback",
                73
        );
        assertTrue(merged.contains("%%MIDI program 73"));
        assertEquals(1, merged.split("X:1", -1).length - 1);
        assertTrue(merged.contains("% --- Page 2 ---"));
        assertTrue(merged.contains("| B2 A2 G2 E2 |]"));
    }
}
