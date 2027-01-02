package com.nadia.plugin.music.service;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginChatTurn;
import com.nadia.plugin.music.model.MidiInstrument;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * Transcribes prepared sheet music page images ({@code .png} from PDFs, PNGs, or JPGs) into
 * valid ABC Notation (v2.1) by routing each page image through Nadia's multimodal
 * {@code @Musician} staff specialist via {@link NadiaPluginContext#submitChatQuery}.
 *
 * <p><b>Continuity &amp; Validation:</b></p>
 * <ul>
 *   <li>Page 1 establishes the canonical ABC header ({@code T:}, {@code C:}, {@code M:}, {@code L:},
 *       {@code Q:}, {@code K:}, {@code %%MIDI program}, and multi-voice {@code V:} definitions).</li>
 *   <li>Subsequent pages receive the established header and trailing 2 music lines from the prior
 *       page so key, meter, voice IDs, and phrase flow stay consistent across page breaks.</li>
 *   <li>Each page transcription is validated via {@link MusicPlaybackService#validate(String)}, with
 *       one automatic repair turn if blocking syntax errors are detected.</li>
 * </ul>
 */
public final class VisionAbcTranscriber {

    /** SLF4J logger for transcription diagnostics. */
    private static final Logger logger = LoggerFactory.getLogger(VisionAbcTranscriber.class);

    /** Host plugin context used to invoke {@code @Musician} with attached page images. */
    private final NadiaPluginContext pluginContext;

    /** Playback/validation service used to check per-page ABC output. */
    private final MusicPlaybackService playbackService;

    /**
     * Transcription result containing the assembled ABC notation and per-page diagnostics.
     *
     * @param abcNotation        final assembled ABC Notation score
     * @param pagesTranscribed   number of pages successfully transcribed
     * @param validationReport   final {@link MusicPlaybackService.AbcValidationReport}
     * @param warnings           any non-fatal warnings collected during transcription
     */
    public record TranscriptionResult(
            String abcNotation,
            int pagesTranscribed,
            MusicPlaybackService.AbcValidationReport validationReport,
            List<String> warnings) {}

    /**
     * Constructs a {@code VisionAbcTranscriber}.
     *
     * @param pluginContext   host {@link NadiaPluginContext}
     * @param playbackService validation service
     */
    public VisionAbcTranscriber(NadiaPluginContext pluginContext, MusicPlaybackService playbackService) {
        this.pluginContext = pluginContext;
        this.playbackService = playbackService != null ? playbackService : new MusicPlaybackService(pluginContext);
    }

    /**
     * Transcribes all prepared sheet music pages in order and assembles them into a single ABC score.
     *
     * @param prepared           prepared sheet music page PNGs and metadata hints
     * @param instrumentOverride optional General MIDI instrument override (may be {@code null} for auto-detect)
     * @param progressCallback   optional callback invoked with {@code (currentPage1Based, totalPages)} as each page starts
     * @return {@link TranscriptionResult} containing the merged ABC score and validation metadata
     * @throws IOException if {@code pluginContext} is unavailable or no ABC notation could be transcribed
     */
    public TranscriptionResult transcribe(
            SheetMusicImportService.PreparedSheetPages prepared,
            MidiInstrument instrumentOverride,
            BiConsumer<Integer, Integer> progressCallback) throws IOException {
        if (pluginContext == null) {
            throw new IOException("Nadia plugin context unavailable — cannot invoke @Musician for sheet music transcription.");
        }
        List<Path> pages = prepared.pageImages();
        if (pages == null || pages.isEmpty()) {
            throw new IOException("No sheet music pages available to transcribe.");
        }

        List<String> pageTranscriptions = new ArrayList<>(pages.size());
        List<String> warnings = new ArrayList<>();
        String establishedHeader = "";
        String previousTrailingLines = "";
        String sessionId = "music-pdf-import-" + UUID.randomUUID();

        for (int i = 0; i < pages.size(); i++) {
            int pageNum = i + 1;
            if (progressCallback != null) {
                progressCallback.accept(pageNum, pages.size());
            }

            Path pageImage = pages.get(i);
            String prompt = buildPagePrompt(
                    pageNum,
                    pages.size(),
                    prepared.titleHint(),
                    prepared.authorHint(),
                    instrumentOverride,
                    establishedHeader,
                    previousTrailingLines
            );

            String rawAbc = invokeMusicianForPage(sessionId, prompt, pageImage.toFile());
            if (rawAbc == null || rawAbc.isBlank()) {
                warnings.add("Page " + pageNum + " did not yield a recognizable ABC block.");
                continue;
            }

            // Validate page 1 (or any page with headers) and attempt one repair pass on syntax errors
            if (pageNum == 1) {
                MusicPlaybackService.AbcValidationReport report = playbackService.validate(rawAbc);
                if (!report.valid()) {
                    logger.info("[VisionAbcTranscriber] Repairing ABC syntax on page 1: {}", report.errors());
                    String repaired = attemptSyntaxRepair(sessionId, rawAbc, report.errors(), pageImage.toFile());
                    if (repaired != null && !repaired.isBlank()) {
                        rawAbc = repaired;
                    } else {
                        warnings.add("Page 1 had validation warnings: " + String.join("; ", report.errors()));
                    }
                }
                establishedHeader = AbcScoreAssembler.extractHeaderBlock(rawAbc);
            }

            previousTrailingLines = AbcScoreAssembler.extractTrailingMusicLines(rawAbc, 2);
            pageTranscriptions.add(rawAbc);
        }

        if (pageTranscriptions.isEmpty()) {
            throw new IOException("Musician could not extract ABC notation from the supplied sheet music image(s). Ensure a vision-capable AI model is configured.");
        }

        Integer overrideProgram = instrumentOverride != null ? instrumentOverride.getProgramNumber() : null;
        String merged = AbcScoreAssembler.assemble(pageTranscriptions, prepared.titleHint(), overrideProgram);
        MusicPlaybackService.AbcValidationReport finalReport = playbackService.validate(merged);
        return new TranscriptionResult(merged, pageTranscriptions.size(), finalReport, warnings);
    }

    /**
     * Builds the structured Optical Music Recognition prompt for a single sheet music page.
     */
    static String buildPagePrompt(
            int pageNumber,
            int totalPages,
            String titleHint,
            String authorHint,
            MidiInstrument instrumentOverride,
            String establishedHeader,
            String previousTrailingLines) {
        StringBuilder sb = new StringBuilder();
        sb.append("You are performing Optical Music Recognition (OMR) on an attached sheet music image (Page ")
                .append(pageNumber).append(" of ").append(totalPages).append(").\n");
        sb.append("Carefully read the musical staves, clef(s), key signature, time signature, tempo markings, ");
        sb.append("measure bar lines, pitches, octaves, accidentals, chords, rests, ties, and repeats in the attached image, ");
        sb.append("and transcribe them faithfully into valid ABC Notation (version 2.1).\n\n");

        if (pageNumber == 1) {
            if (titleHint != null && !titleHint.isBlank()) {
                sb.append("- Document title hint (if not printed on page): ").append(titleHint).append("\n");
            }
            if (authorHint != null && !authorHint.isBlank()) {
                sb.append("- Composer/author hint (if not printed on page): ").append(authorHint).append("\n");
            }
            if (instrumentOverride != null) {
                sb.append("- Required General MIDI instrument: ").append(instrumentOverride.getDisplayName())
                        .append(" (`%%MIDI program ").append(instrumentOverride.getProgramNumber()).append("`)\n");
            } else {
                sb.append("- Detect the instrument(s) shown on the score and include appropriate `%%MIDI program <N>` directive(s).\n");
            }
            sb.append("- Include complete ABC headers (`X:1`, `T:`, `C:`, `M:`, `L:`, `Q:`, `K:`) and multi-voice `V:` declarations if the score has multiple staves (e.g., Piano treble + bass).\n");
        } else {
            sb.append("This is a continuation page. Maintain the exact same key, meter, unit length, and voice IDs from Page 1:\n");
            if (establishedHeader != null && !establishedHeader.isBlank()) {
                sb.append("Established headers:\n```abc\n").append(establishedHeader).append("\n```\n");
            }
            if (previousTrailingLines != null && !previousTrailingLines.isBlank()) {
                sb.append("Final lines of the previous page (for continuity — do NOT repeat them):\n```abc\n")
                        .append(previousTrailingLines).append("\n```\n");
            }
            sb.append("- Output ONLY the continuation music measures from this page (include `K:` header if needed for clarity, or continue directly with `V:` / bar lines).\n");
        }

        sb.append("\nOutput Requirements:\n");
        sb.append("- Double-check beat counts in every measure against `M:` and `L:`.\n");
        sb.append("- Output the transcribed score inside a single fenced ```abc code block.\n");
        return sb.toString();
    }

    /**
     * Submits a page transcription prompt + attached PNG image to {@code @Musician} and extracts the ABC block.
     */
    private String invokeMusicianForPage(String sessionId, String prompt, File pageImageFile) {
        List<String> streamed = new ArrayList<>();
        List<PluginChatTurn> turns = pluginContext.submitChatQuery(
                sessionId,
                prompt,
                List.of(pageImageFile),
                "Musician",
                (_, reply) -> {
                    if (reply != null && !reply.isBlank()) {
                        streamed.add(reply);
                    }
                }
        );

        List<String> allReplies = new ArrayList<>();
        if (turns != null) {
            for (PluginChatTurn turn : turns) {
                if (turn != null && turn.text() != null && !turn.text().isBlank()) {
                    allReplies.add(turn.text());
                }
            }
        }
        if (allReplies.isEmpty()) {
            allReplies.addAll(streamed);
        }

        for (int i = allReplies.size() - 1; i >= 0; i--) {
            Optional<String> extracted = MusicianPromptBuilder.extractAbcFromResponse(allReplies.get(i));
            if (extracted.isPresent()) {
                return extracted.get();
            }
        }
        return null;
    }

    /**
     * Attempts a single targeted syntax repair turn if validation flags blocking ABC errors.
     */
    private String attemptSyntaxRepair(String sessionId, String brokenAbc, List<String> errors, File pageImageFile) {
        String repairPrompt = "The ABC notation you transcribed had validation errors:\n- "
                + String.join("\n- ", errors)
                + "\n\nPlease fix these syntax issues while keeping the notes faithful to the attached sheet music image, "
                + "and return the corrected complete score inside a single ```abc code block:\n\n```abc\n"
                + brokenAbc + "\n```";
        return invokeMusicianForPage(sessionId, repairPrompt, pageImageFile);
    }
}
