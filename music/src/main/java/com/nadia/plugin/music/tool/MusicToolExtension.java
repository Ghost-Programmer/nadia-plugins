package com.nadia.plugin.music.tool;

import com.nadia.app.annotation.NadiaTool;
import com.nadia.app.annotation.NadiaToolParam;
import com.nadia.app.annotation.ToolRiskLevel;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaToolExtension;
import com.nadia.plugin.music.MusicPlugin;
import com.nadia.plugin.music.model.MidiInstrument;
import com.nadia.plugin.music.service.AudiverisOmrService;
import com.nadia.plugin.music.service.MusicPlaybackService;
import com.nadia.plugin.music.service.MusicianPromptBuilder;
import com.nadia.plugin.music.service.SheetMusicImportService;
import org.pf4j.Extension;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * AI tools enabling Nadia and the {@code Musician} staff specialist to list General MIDI instruments,
 * validate ABC notation, play/stop music via {@code abc2midi} and {@code javax.sound.midi},
 * export {@code .mid} files, save/read {@code .abc} and {@code .md} scores, and open Music Studio.
 */
@Extension
public final class MusicToolExtension implements NadiaToolExtension {

    /** Playback service instance used by tool invocations. */
    private final MusicPlaybackService playbackService;

    /** Host plugin context for file opening and property access. */
    private final NadiaPluginContext pluginContext;

    /**
     * Default PF4J extension constructor.
     */
    public MusicToolExtension() {
        this.pluginContext = MusicPlugin.getCurrentPluginContext();
        this.playbackService = MusicPlugin.getOrCreatePlaybackService(this.pluginContext);
    }

    /**
     * Explicit constructor for unit testing with injected dependencies.
     *
     * @param playbackService playback service instance
     * @param pluginContext   optional plugin context
     */
    public MusicToolExtension(MusicPlaybackService playbackService, NadiaPluginContext pluginContext) {
        this.playbackService = playbackService;
        this.pluginContext = pluginContext;
    }

    /** Resolves the active playback service. */
    private MusicPlaybackService resolvePlayback() {
        return playbackService != null ? playbackService : MusicPlugin.getOrCreatePlaybackService(resolveContext());
    }

    /** Resolves the active host plugin context. */
    private NadiaPluginContext resolveContext() {
        return pluginContext != null ? pluginContext : MusicPlugin.getCurrentPluginContext();
    }

    /**
     * Lists curated General MIDI instruments and their {@code %%MIDI program <N>} numbers.
     *
     * @param category optional instrument family filter (e.g., {@code "Piano"}, {@code "Strings"}, {@code "Brass"})
     * @return formatted Markdown list of instruments and GM program numbers
     */
    @NadiaTool(
            name = "listMidiInstruments",
            description = "Lists available General MIDI instruments with their 0-based %%MIDI program numbers for ABC notation composition and playback.",
            riskLevel = ToolRiskLevel.READ_ONLY
    )
    public String listMidiInstruments(
            @NadiaToolParam(description = "Optional category filter (Bass, Brass, Ensemble, Ethnic, Guitar, Organ, Percussion, Piano, Strings, Synth, Woodwind)", required = false) String category) {
        List<MidiInstrument> instruments = MidiInstrument.filterByCategory(category);
        if (instruments.isEmpty()) {
            return "No General MIDI instruments matched category '" + category + "'.";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("### General MIDI Instruments (").append(instruments.size()).append(")\n\n");
        sb.append("| Instrument | Category | ABC Directive |\n");
        sb.append("| :--- | :--- | :--- |\n");
        for (MidiInstrument inst : instruments) {
            sb.append("| ").append(inst.getDisplayName())
                    .append(" | ").append(inst.getCategory())
                    .append(" | `%%MIDI program ").append(inst.getProgramNumber()).append("` |\n");
        }
        return sb.toString();
    }

    /**
     * Validates an ABC notation score for required headers, {@code %%MIDI program} directives, and playable notes.
     *
     * @param abcNotation raw ABC notation text
     * @return structured Markdown validation summary
     */
    @NadiaTool(
            name = "validateAbcNotation",
            description = "Validates ABC music notation headers (X:, T:, M:, L:, K:), %%MIDI program instrument directives, and playable notes.",
            riskLevel = ToolRiskLevel.READ_ONLY
    )
    public String validateAbcNotation(
            @NadiaToolParam(description = "ABC notation text to validate") String abcNotation) {
        MusicPlaybackService.AbcValidationReport report = resolvePlayback().validate(abcNotation);
        StringBuilder sb = new StringBuilder();
        sb.append(report.valid() ? "ABC notation is **valid**." : "ABC notation has **errors**.").append("\n");
        if (!report.title().isBlank()) sb.append("- **Title**: ").append(report.title()).append("\n");
        if (!report.key().isBlank()) sb.append("- **Key**: ").append(report.key()).append("\n");
        if (!report.meter().isBlank()) sb.append("- **Meter**: ").append(report.meter()).append("\n");
        if (!report.midiPrograms().isEmpty()) {
            sb.append("- **MIDI Programs**: ").append(report.midiPrograms()).append("\n");
        }
        if (!report.errors().isEmpty()) {
            sb.append("\n**Errors:**\n");
            for (String e : report.errors()) sb.append("- ").append(e).append("\n");
        }
        if (!report.warnings().isEmpty()) {
            sb.append("\n**Warnings:**\n");
            for (String w : report.warnings()) sb.append("- ").append(w).append("\n");
        }
        return sb.toString();
    }

    /**
     * Converts ABC notation to MIDI via {@code abc2midi} (or built-in fallback) and plays it through {@code javax.sound.midi}.
     *
     * @param abcNotation        ABC notation score to play
     * @param instrumentOverride optional General MIDI instrument name or program number ({@code 0..127})
     * @return playback status summary
     */
    @NadiaTool(
            name = "playAbcMusic",
            description = "Converts ABC notation to MIDI using abc2midi and plays it aloud via javax.sound.midi, with optional General MIDI instrument override.",
            riskLevel = ToolRiskLevel.LOCAL_MUTATION
    )
    public String playAbcMusic(
            @NadiaToolParam(description = "ABC notation text to play") String abcNotation,
            @NadiaToolParam(description = "Optional General MIDI instrument name or program number (0-127) to override the score's instrument", required = false) String instrumentOverride) {
        if (abcNotation == null || abcNotation.isBlank()) {
            return "Cannot play empty ABC notation.";
        }
        Integer program = resolveInstrumentProgram(instrumentOverride);
        MusicPlugin.updateActiveAbcScore(abcNotation);

        CountDownLatch startedLatch = new CountDownLatch(1);
        AtomicReference<String> engineRef = new AtomicReference<>();
        AtomicReference<String> errorRef = new AtomicReference<>();

        resolvePlayback().playAsync(
                abcNotation,
                program,
                engine -> {
                    engineRef.set(engine);
                    startedLatch.countDown();
                },
                null,
                err -> {
                    errorRef.set(err);
                    startedLatch.countDown();
                }
        );

        try {
            startedLatch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (errorRef.get() != null) {
            return "Error playing ABC music: " + errorRef.get();
        }
        String instNote = program != null ? " (instrument override: GM " + program + ")" : "";
        return "Playing ABC score via " + (engineRef.get() != null ? engineRef.get() : "javax.sound.midi") + instNote + ".";
    }

    /**
     * Stops any currently playing MIDI playback.
     *
     * @return confirmation message
     */
    @NadiaTool(
            name = "stopAbcMusic",
            description = "Stops any currently active MIDI music playback.",
            riskLevel = ToolRiskLevel.LOCAL_MUTATION
    )
    public String stopAbcMusic() {
        resolvePlayback().stop();
        return "Stopped music playback.";
    }

    /**
     * Saves an ABC score as a {@code .abc} or {@code .md} (with fenced {@code ```abc} block) file
     * and opens it in Nadia.
     *
     * @param filePath       relative or absolute destination path
     * @param abcNotation    raw ABC notation content
     * @param saveAsMarkdown if {@code true}, wraps the score in a Markdown document with a fenced {@code ```abc} block
     * @return path confirmation message
     */
    @NadiaTool(
            name = "saveAbcScore",
            description = "Saves an ABC notation score to disk as an .abc file or as a Markdown (.md) sheet music document and opens it in Nadia.",
            riskLevel = ToolRiskLevel.LOCAL_MUTATION
    )
    public String saveAbcScore(
            @NadiaToolParam(description = "Target file name or path (e.g., 'morning-waltz.abc' or 'morning-waltz.md')") String filePath,
            @NadiaToolParam(description = "Complete ABC notation content") String abcNotation,
            @NadiaToolParam(description = "When true, writes a Markdown document containing a fenced ```abc block so it renders as musical staves in Markdown preview", required = false) Boolean saveAsMarkdown) {
        try {
            if (abcNotation == null || abcNotation.isBlank()) {
                return "Cannot save empty ABC notation.";
            }
            boolean asMd = Boolean.TRUE.equals(saveAsMarkdown)
                    || (filePath != null && filePath.trim().toLowerCase().endsWith(".md"));
            String cleanName = (filePath == null || filePath.isBlank())
                    ? (asMd ? "composition.md" : "composition.abc")
                    : filePath.trim();
            if (asMd && !cleanName.toLowerCase().endsWith(".md")) {
                cleanName = cleanName + ".md";
            } else if (!asMd && !cleanName.toLowerCase().endsWith(".abc")) {
                cleanName = cleanName + ".abc";
            }

            Path target = resolveScorePath(cleanName);
            if (target.getParent() != null) {
                Files.createDirectories(target.getParent());
            }

            String contentToWrite;
            if (asMd) {
                MusicPlaybackService.AbcValidationReport report = resolvePlayback().validate(abcNotation);
                String title = !report.title().isBlank() ? report.title() : "Original Composition";
                contentToWrite = "# " + title + "\n\n```abc\n" + abcNotation.trim() + "\n```\n";
            } else {
                contentToWrite = abcNotation.trim() + "\n";
            }

            Files.writeString(target, contentToWrite, StandardCharsets.UTF_8);
            MusicPlugin.updateActiveAbcScore(abcNotation.trim());
            NadiaPluginContext ctx = resolveContext();
            if (ctx != null) {
                ctx.openFile(target.toFile());
            }
            return "Saved " + (asMd ? "Markdown sheet music" : "ABC score") + " to: " + target.toAbsolutePath();
        } catch (Exception e) {
            return "Error saving ABC score: " + e.getMessage();
        }
    }

    /**
     * Reads an existing {@code .abc} or {@code .md} file containing ABC notation and loads it into Music Studio.
     *
     * @param filePath path to the {@code .abc} or {@code .md} file
     * @return the loaded ABC notation content
     */
    @NadiaTool(
            name = "readAbcScore",
            description = "Reads an .abc file or extracts an ABC notation block from a Markdown (.md) file and loads it into Music Studio.",
            riskLevel = ToolRiskLevel.READ_ONLY
    )
    public String readAbcScore(
            @NadiaToolParam(description = "Absolute or project-relative path to the .abc or .md score file") String filePath) {
        try {
            Path path = resolveScorePath(filePath);
            if (!Files.isRegularFile(path)) {
                return "Score file not found: " + path.toAbsolutePath();
            }
            String content = Files.readString(path, StandardCharsets.UTF_8);
            String abc = path.getFileName().toString().toLowerCase().endsWith(".md")
                    ? MusicianPromptBuilder.extractAbcFromResponse(content).orElse(content)
                    : content;
            MusicPlugin.updateActiveAbcScore(abc.trim());
            return "Loaded score from " + path.toAbsolutePath() + ":\n\n```abc\n" + abc.trim() + "\n```";
        } catch (Exception e) {
            return "Error reading ABC score: " + e.getMessage();
        }
    }

    /**
     * Exports ABC notation to a Standard MIDI File ({@code .mid}) via {@code abc2midi} or built-in fallback.
     *
     * @param abcNotation        ABC notation text
     * @param outputPath         destination {@code .mid} path
     * @param instrumentOverride optional GM instrument name or program number
     * @return export status summary
     */
    @NadiaTool(
            name = "exportAbcToMidi",
            description = "Converts ABC notation to a Standard MIDI File (.mid) on disk using abc2midi (with built-in javax.sound.midi fallback).",
            riskLevel = ToolRiskLevel.LOCAL_MUTATION
    )
    public String exportAbcToMidi(
            @NadiaToolParam(description = "ABC notation text to convert") String abcNotation,
            @NadiaToolParam(description = "Destination file name or path (e.g., 'waltz.mid')") String outputPath,
            @NadiaToolParam(description = "Optional General MIDI instrument override", required = false) String instrumentOverride) {
        try {
            String cleanName = (outputPath == null || outputPath.isBlank()) ? "composition.mid" : outputPath.trim();
            if (!cleanName.toLowerCase().endsWith(".mid") && !cleanName.toLowerCase().endsWith(".midi")) {
                cleanName = cleanName + ".mid";
            }
            Path target = resolveScorePath(cleanName);
            Integer program = resolveInstrumentProgram(instrumentOverride);
            MusicPlaybackService.MidiConversionResult result = resolvePlayback().exportToMidiFile(abcNotation, target, program);
            return "Exported MIDI file to " + target.toAbsolutePath() + " using " + result.engineSummary() + ".";
        } catch (Exception e) {
            return "Error exporting MIDI file: " + e.getMessage();
        }
    }

    /**
     * Imports a sheet music {@code .pdf}, {@code .png}, or {@code .jpg}/{@code .jpeg} file, rasterizes
     * its pages, transcribes them into ABC Notation via {@code @Musician} Vision AI, and loads the
     * resulting score into Music Studio.
     *
     * @param filePath           path to the {@code .pdf}, {@code .png}, or {@code .jpg} sheet music file
     * @param pageRange          optional 1-based page range for PDFs (e.g., {@code "All"}, {@code "1-3"})
     * @param instrumentOverride optional General MIDI instrument name or program number
     * @return Markdown summary containing the transcribed fenced {@code ```abc} score
     */
    @NadiaTool(
            name = "importSheetMusic",
            description = "Reads a sheet music PDF (.pdf) or image (.png, .jpg, .jpeg), converts it to ABC Notation using Audiveris OMR (if installed) with automatic fallback to Musician Vision AI, and loads the score into Music Studio.",
            riskLevel = ToolRiskLevel.LOCAL_MUTATION
    )
    public String importSheetMusic(
            @NadiaToolParam(description = "Absolute or project-relative path to a .pdf, .png, .jpg, or .jpeg sheet music file") String filePath,
            @NadiaToolParam(description = "Optional 1-based PDF page range (e.g., 'All', '1-3', '1,3'); ignored for single images", required = false) String pageRange,
            @NadiaToolParam(description = "Optional General MIDI instrument name or program number (0-127)", required = false) String instrumentOverride,
            @NadiaToolParam(description = "Optional OMR engine: AUTO (default: Audiveris if installed, else Vision AI), AUDIVERIS, or VISION_LLM", required = false) String engine) {
        try {
            Path path = resolveScorePath(filePath);
            SheetMusicImportService importService = new SheetMusicImportService();
            MidiInstrument inst = (instrumentOverride != null && !instrumentOverride.isBlank())
                    ? MidiInstrument.findByNameOrProgram(instrumentOverride).orElse(null)
                    : null;
            AudiverisOmrService.SheetImportEngine mode = AudiverisOmrService.SheetImportEngine.parse(engine);
            try (SheetMusicImportService.PreparedSheetPages prepared = importService.preparePages(path, pageRange)) {
                AudiverisOmrService omr = new AudiverisOmrService(resolveContext(), resolvePlayback());
                AudiverisOmrService.SheetImportResult res = omr.transcribeWithFallback(prepared, mode, inst, null);
                MusicPlugin.updateActiveAbcScore(res.abcNotation());
                return "Transcribed " + res.pagesTranscribed() + " page(s) from `" + path.getFileName()
                        + "` using **" + res.engineUsed() + "**:\n\n```abc\n" + res.abcNotation() + "\n```";
            }
        } catch (Exception e) {
            return "Error importing sheet music: " + e.getMessage();
        }
    }

    /**
     * Opens the interactive Music Studio dockable window in Nadia's workspace.
     *
     * @param filePath optional {@code .abc} file to load into Music Studio
     * @return confirmation message
     */
    @NadiaTool(
            name = "openMusicStudio",
            description = "Opens Nadia's interactive Music Studio dockable workspace for composing with Musician, viewing musical staves, choosing instruments, and playing ABC scores.",
            riskLevel = ToolRiskLevel.READ_ONLY
    )
    public String openMusicStudio(
            @NadiaToolParam(description = "Optional .abc score file to load", required = false) String filePath) {
        NadiaPluginContext ctx = resolveContext();
        if (filePath != null && !filePath.isBlank()) {
            Path p = resolveScorePath(filePath);
            if (Files.isRegularFile(p)) {
                try {
                    String text = Files.readString(p, StandardCharsets.UTF_8);
                    MusicPlugin.updateActiveAbcScore(text.trim());
                } catch (Exception ignored) {
                    // Continue opening studio
                }
                if (ctx != null) {
                    ctx.openFile(p.toFile());
                    return "Opened ABC score in Music Studio: " + p.toAbsolutePath();
                }
            }
        }
        if (ctx != null) {
            ctx.openDockable("music-studio");
        }
        return "Opened Music Studio.";
    }

    /** Resolves an optional instrument override string to a 0-based GM program number. */
    private static Integer resolveInstrumentProgram(String instrumentOverride) {
        if (instrumentOverride == null || instrumentOverride.isBlank()) {
            return null;
        }
        Optional<MidiInstrument> match = MidiInstrument.findByNameOrProgram(instrumentOverride);
        return match.map(MidiInstrument::getProgramNumber).orElse(null);
    }

    /** Resolves a relative or absolute score path against the active project or Music plugin data directory. */
    private Path resolveScorePath(String filePath) {
        Path p = Path.of(filePath.trim());
        if (p.isAbsolute()) {
            return p;
        }
        return MusicPlugin.resolveDefaultMusicDir(resolveContext()).resolve(p).normalize();
    }
}
