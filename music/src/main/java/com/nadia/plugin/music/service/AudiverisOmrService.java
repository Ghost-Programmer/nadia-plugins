package com.nadia.plugin.music.service;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.plugin.music.MusicPlugin;
import com.nadia.plugin.music.model.MidiInstrument;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Cross-platform (Windows, macOS, Linux) wrapper around the open-source <b>Audiveris</b> Optical
 * Music Recognition (OMR) CLI, converting sheet music PDFs and images ({@code .pdf}, {@code .png},
 * {@code .jpg}) into MusicXML ({@code .mxl}/{@code .musicxml}) and then into ABC Notation via
 * {@link MusicXmlToAbcConverter}.
 *
 * <p>When {@link SheetImportEngine#AUTO} is selected and Audiveris is not installed (or batch OMR
 * fails), {@link #transcribeWithFallback} automatically falls back to {@link VisionAbcTranscriber}
 * using Nadia's multimodal {@code @Musician} staff specialist.</p>
 */
public final class AudiverisOmrService {

    /** SLF4J logger for Audiveris detection and OMR batch execution diagnostics. */
    private static final Logger logger = LoggerFactory.getLogger(AudiverisOmrService.class);

    /** Maximum wall-clock seconds allowed for a single Audiveris batch recognition run. */
    private static final long AUDIVERIS_TIMEOUT_SECONDS = 180L;

    /** Sheet music import engine selection mode. */
    public enum SheetImportEngine {
        /** Automatically use Audiveris when installed; fall back cleanly to Vision AI (@Musician) otherwise. */
        AUTO,
        /** Always use multimodal Vision AI via {@code @Musician}. */
        VISION_LLM,
        /** Force deterministic Audiveris OMR (fails if Audiveris is not installed). */
        AUDIVERIS;

        /**
         * Parses an engine mode string (case-insensitive), defaulting to {@link #AUTO}.
         *
         * @param raw engine label or enum name
         * @return resolved {@link SheetImportEngine}
         */
        public static SheetImportEngine parse(String raw) {
            if (raw == null || raw.isBlank()) {
                return AUTO;
            }
            String norm = raw.trim().toUpperCase(Locale.ROOT);
            if (norm.contains("VISION") || norm.contains("MUSICIAN") || norm.contains("LLM")) {
                return VISION_LLM;
            }
            if (norm.contains("AUDIVERIS") || norm.contains("OMR")) {
                return AUDIVERIS;
            }
            return AUTO;
        }
    }

    /**
     * Unified import result pairing the transcribed ABC score with engine provenance metadata.
     *
     * @param abcNotation       resulting ABC Notation (v2.1) score
     * @param engineUsed        human-readable engine summary (e.g., {@code "Audiveris OMR + MusicXML"} or {@code "Vision AI (@Musician)"})
     * @param usedAudiveris     {@code true} if produced by Audiveris, {@code false} if produced by Vision AI
     * @param pagesTranscribed  number of pages transcribed
     * @param validationReport  final ABC validation report
     * @param warnings          non-fatal warnings (including any Audiveris fallback notice)
     */
    public record SheetImportResult(
            String abcNotation,
            String engineUsed,
            boolean usedAudiveris,
            int pagesTranscribed,
            MusicPlaybackService.AbcValidationReport validationReport,
            List<String> warnings) {}

    /** Optional host plugin context for reading {@code music.audiverisPath} and {@code music.pdfImportEngine}. */
    private final NadiaPluginContext pluginContext;

    /** Shared playback/validation service. */
    private final MusicPlaybackService playbackService;

    /**
     * Constructs an {@code AudiverisOmrService}.
     *
     * @param pluginContext   host {@link NadiaPluginContext} (may be {@code null} in unit tests)
     * @param playbackService validation service
     */
    public AudiverisOmrService(NadiaPluginContext pluginContext, MusicPlaybackService playbackService) {
        this.pluginContext = pluginContext;
        this.playbackService = playbackService != null ? playbackService : new MusicPlaybackService(pluginContext);
    }

    /**
     * Returns whether an Audiveris CLI executable is detected on this machine.
     *
     * @return {@code true} if Audiveris is available
     */
    public boolean isAudiverisAvailable() {
        return resolveAudiverisPath().isPresent();
    }

    /**
     * Resolves the Audiveris CLI executable across Windows, macOS, and Linux by checking:
     * <ol>
     *   <li>{@code music.audiverisPath} in Nadia's Settings -&gt; Properties</li>
     *   <li>System {@code PATH}</li>
     *   <li>Platform-standard installation directories</li>
     * </ol>
     *
     * @return optional path to the Audiveris executable
     */
    public Optional<Path> resolveAudiverisPath() {
        if (pluginContext != null) {
            String configured = pluginContext.getProperty(MusicPlugin.PROP_AUDIVERIS_PATH, "");
            if (configured != null && !configured.isBlank()) {
                Path p = Path.of(configured.trim());
                if (Files.isRegularFile(p)) {
                    return Optional.of(p);
                }
            }
        }

        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        boolean isWindows = os.contains("win");
        boolean isMac = os.contains("mac");

        List<String> exeNames = isWindows
                ? List.of("Audiveris.bat", "Audiveris.exe", "audiveris.bat", "audiveris.exe")
                : List.of("audiveris", "Audiveris");

        // Search system PATH
        String pathEnv = System.getenv("PATH");
        if (pathEnv != null && !pathEnv.isBlank()) {
            for (String dir : pathEnv.split(Pattern.quote(File.pathSeparator))) {
                if (dir == null || dir.isBlank()) {
                    continue;
                }
                for (String exe : exeNames) {
                    try {
                        Path candidate = Path.of(dir.trim(), exe);
                        if (Files.isRegularFile(candidate)) {
                            return Optional.of(candidate);
                        }
                    } catch (Exception ignored) {
                        // Ignore malformed PATH entries
                    }
                }
            }
        }

        // Check platform-standard install locations
        List<String> knownPaths;
        if (isWindows) {
            knownPaths = List.of(
                    "C:\\Program Files\\Audiveris\\bin\\Audiveris.bat",
                    "C:\\Program Files\\Audiveris\\Audiveris.exe",
                    "C:\\Program Files (x86)\\Audiveris\\bin\\Audiveris.bat",
                    "C:\\Program Files (x86)\\Audiveris\\Audiveris.exe",
                    System.getProperty("user.home", "") + "\\AppData\\Local\\Programs\\Audiveris\\Audiveris.exe"
            );
        } else if (isMac) {
            knownPaths = List.of(
                    "/Applications/Audiveris.app/Contents/MacOS/Audiveris",
                    "/opt/homebrew/bin/audiveris",
                    "/usr/local/bin/audiveris"
            );
        } else {
            knownPaths = List.of(
                    "/usr/bin/audiveris",
                    "/usr/local/bin/audiveris",
                    "/opt/audiveris/bin/Audiveris",
                    "/opt/Audiveris/bin/Audiveris"
            );
        }

        for (String known : knownPaths) {
            try {
                Path candidate = Path.of(known);
                if (Files.isRegularFile(candidate)) {
                    return Optional.of(candidate);
                }
            } catch (Exception ignored) {
                // Ignore invalid path strings
            }
        }
        return Optional.empty();
    }

    /**
     * Resolves the configured default {@link SheetImportEngine} from {@code music.pdfImportEngine}.
     *
     * @return configured engine mode (defaults to {@link SheetImportEngine#AUTO})
     */
    public SheetImportEngine resolveConfiguredEngine() {
        if (pluginContext != null) {
            String raw = pluginContext.getProperty(MusicPlugin.PROP_PDF_IMPORT_ENGINE, "AUTO");
            return SheetImportEngine.parse(raw);
        }
        return SheetImportEngine.AUTO;
    }

    /**
     * Transcribes prepared sheet music pages using the requested {@link SheetImportEngine},
     * automatically falling back to {@link VisionAbcTranscriber} when Audiveris is not installed
     * (or fails) in {@link SheetImportEngine#AUTO} mode.
     *
     * @param prepared           prepared sheet music pages (from {@code .pdf}, {@code .png}, or {@code .jpg})
     * @param requestedEngine    engine preference ({@code AUTO}, {@code AUDIVERIS}, or {@code VISION_LLM})
     * @param instrumentOverride optional General MIDI instrument override
     * @param progressCallback   optional callback invoked with {@code (currentPage, totalPages)}
     * @return {@link SheetImportResult} containing ABC notation and engine provenance
     * @throws IOException if transcription fails
     */
    public SheetImportResult transcribeWithFallback(
            SheetMusicImportService.PreparedSheetPages prepared,
            SheetImportEngine requestedEngine,
            MidiInstrument instrumentOverride,
            BiConsumer<Integer, Integer> progressCallback) throws IOException {
        SheetImportEngine engine = requestedEngine != null ? requestedEngine : resolveConfiguredEngine();
        List<String> warnings = new ArrayList<>();

        if (engine == SheetImportEngine.AUDIVERIS || engine == SheetImportEngine.AUTO) {
            Optional<Path> audiverisExe = resolveAudiverisPath();
            if (audiverisExe.isPresent()) {
                try {
                    if (progressCallback != null) {
                        progressCallback.accept(1, Math.max(1, prepared.pageImages().size()));
                    }
                    String abc = runAudiverisAndConvertToAbc(
                            audiverisExe.get(),
                            prepared.sourceFile(),
                            prepared.titleHint(),
                            instrumentOverride != null ? instrumentOverride.getProgramNumber() : null
                    );
                    MusicPlaybackService.AbcValidationReport report = playbackService.validate(abc);
                    return new SheetImportResult(
                            abc,
                            "Audiveris OMR + MusicXML",
                            true,
                            prepared.pageImages().size(),
                            report,
                            warnings
                    );
                } catch (Exception e) {
                    if (engine == SheetImportEngine.AUDIVERIS) {
                        throw new IOException("Audiveris OMR failed: " + e.getMessage(), e);
                    }
                    logger.warn("[AudiverisOmrService] Audiveris OMR failed ({}), falling back to Vision AI (@Musician)", e.getMessage());
                    warnings.add("Audiveris OMR failed (" + e.getMessage() + "); fell back to Vision AI (@Musician).");
                }
            } else if (engine == SheetImportEngine.AUDIVERIS) {
                throw new IOException("Audiveris is not installed or configured. Install Audiveris or set music.audiverisPath in Settings -> Properties (or select Auto / Vision AI).");
            } else {
                warnings.add("Audiveris not detected; automatically using Vision AI (@Musician).");
            }
        }

        // Vision AI (@Musician) path
        VisionAbcTranscriber vision = new VisionAbcTranscriber(pluginContext, playbackService);
        VisionAbcTranscriber.TranscriptionResult visionRes = vision.transcribe(prepared, instrumentOverride, progressCallback);
        List<String> combinedWarnings = new ArrayList<>(warnings);
        combinedWarnings.addAll(visionRes.warnings());
        return new SheetImportResult(
                visionRes.abcNotation(),
                "Vision AI (@Musician)",
                false,
                visionRes.pagesTranscribed(),
                visionRes.validationReport(),
                combinedWarnings
        );
    }

    /**
     * Executes Audiveris in headless batch mode to export MusicXML ({@code .mxl}/{@code .musicxml})
     * and converts the result to ABC Notation via {@link MusicXmlToAbcConverter}.
     */
    private String runAudiverisAndConvertToAbc(
            Path audiverisExe,
            Path inputFile,
            String fallbackTitle,
            Integer midiProgramOverride) throws IOException {
        Path outDir = Files.createTempDirectory("nadia-audiveris-out-");
        try {
            List<String> cmd = new ArrayList<>();
            String exeStr = audiverisExe.toAbsolutePath().toString();
            if (exeStr.toLowerCase(Locale.ROOT).endsWith(".bat")) {
                cmd.add("cmd.exe");
                cmd.add("/c");
                cmd.add(exeStr);
            } else {
                cmd.add(exeStr);
            }
            cmd.add("-batch");
            cmd.add("-export");
            cmd.add("-output");
            cmd.add(outDir.toAbsolutePath().toString());
            cmd.add(inputFile.toAbsolutePath().toString());

            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);
            Process proc = pb.start();
            String output = new String(proc.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            boolean done;
            try {
                done = proc.waitFor(AUDIVERIS_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                proc.destroyForcibly();
                throw new IOException("Audiveris OMR interrupted", ie);
            }
            if (!done) {
                proc.destroyForcibly();
                throw new IOException("Audiveris OMR timed out after " + AUDIVERIS_TIMEOUT_SECONDS + "s");
            }

            Optional<Path> exportedXml = findExportedMusicXml(outDir);
            if (exportedXml.isEmpty()) {
                String tail = output.length() > 300 ? output.substring(output.length() - 300) : output;
                throw new IOException("Audiveris produced no MusicXML output (exit " + proc.exitValue() + "): " + tail.trim());
            }
            return MusicXmlToAbcConverter.convertFile(exportedXml.get(), fallbackTitle, midiProgramOverride);
        } finally {
            deleteDirectoryQuietly(outDir);
        }
    }

    /** Finds the exported {@code .mxl}, {@code .musicxml}, or {@code .xml} score file inside Audiveris's output folder. */
    private static Optional<Path> findExportedMusicXml(Path outDir) throws IOException {
        try (Stream<Path> walk = Files.walk(outDir)) {
            return walk.filter(Files::isRegularFile)
                    .filter(p -> {
                        String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
                        return n.endsWith(".mxl") || n.endsWith(".musicxml") || n.endsWith(".xml");
                    })
                    .findFirst();
        }
    }

    /** Recursively deletes a temporary directory without throwing. */
    private static void deleteDirectoryQuietly(Path dir) {
        if (dir == null || !Files.exists(dir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted((a, b) -> b.compareTo(a)).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                    // Best-effort cleanup
                }
            });
        } catch (IOException ignored) {
            // Best-effort cleanup
        }
    }
}
