package com.nadia.plugin.music.service;

import com.nadia.app.plugin.api.NadiaPluginContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sound.midi.InvalidMidiDataException;
import javax.sound.midi.MetaMessage;
import javax.sound.midi.MidiEvent;
import javax.sound.midi.MidiSystem;
import javax.sound.midi.MidiUnavailableException;
import javax.sound.midi.Sequence;
import javax.sound.midi.Sequencer;
import javax.sound.midi.ShortMessage;
import javax.sound.midi.Track;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Music plugin service converting ABC notation into MIDI sequences via {@code abc2midi}
 * (with a pure-Java {@code javax.sound.midi} fallback) and managing playback, validation,
 * and {@code .mid} export.
 *
 * <p><b>Threading:</b> Synchronized around {@link #playbackLock} for sequencer lifecycle safety.
 * Asynchronous playback executes on virtual threads.</p>
 */
public final class MusicPlaybackService {

    /** SLF4J logger for MIDI playback and {@code abc2midi} diagnostics. */
    private static final Logger logger = LoggerFactory.getLogger(MusicPlaybackService.class);

    /** Nadia property key storing an explicit {@code abc2midi} executable path. */
    public static final String PROP_ABC2MIDI_PATH = "music.abc2midiPath";

    /** Timeout in seconds for {@code abc2midi} conversion subprocesses. */
    private static final long ABC2MIDI_TIMEOUT_SECONDS = 15L;

    /** Standard MIDI End-of-Track meta-event type. */
    private static final int MIDI_META_END_OF_TRACK = 47;

    /** Standard MIDI Set Tempo meta-event type. */
    private static final int MIDI_META_SET_TEMPO = 81;

    /** Pulses per quarter note for the built-in fallback synthesizer. */
    private static final int FALLBACK_PPQ = 480;

    /** Matches an existing {@code %%MIDI program <N>} directive line. */
    private static final Pattern MIDI_PROGRAM_PATTERN =
            Pattern.compile("(?im)^\\s*%%MIDI\\s+program\\s+(?:\\d+\\s+)?(\\d+)\\s*$");

    /** Matches the {@code K:} key signature header line. */
    private static final Pattern KEY_HEADER_PATTERN = Pattern.compile("(?m)^\\s*K\\s*:.*$");

    /** Matches an ABC tempo specification ({@code Q:1/4=120} or {@code Q:120}). */
    private static final Pattern TEMPO_PATTERN = Pattern.compile("(?i)(?:(\\d+)/(\\d+)\\s*=\\s*)?(\\d+)");

    /** Matches a fraction such as {@code 1/8} or {@code 3/4}. */
    private static final Pattern FRACTION_PATTERN = Pattern.compile("(\\d+)\\s*/\\s*(\\d+)");

    /** Matches a single ABC note token with accidental, pitch, octave modifiers, and duration. */
    private static final Pattern ABC_NOTE_PATTERN =
            Pattern.compile("(\\^{1,2}|_{1,2}|=)?([A-Ga-g])([',]*)(\\d*/\\d*|\\d+)?");

    /** Optional host plugin context for reading {@code music.abc2midiPath}. */
    private final NadiaPluginContext pluginContext;

    /** Intrinsic lock protecting {@link #activeSequencer} and {@link #activeStopCallback}. */
    private final Object playbackLock = new Object();

    /** Currently open MIDI sequencer, or {@code null} when idle. */
    private Sequencer activeSequencer;

    /** Completion callback invoked when the active playback stops or reaches end-of-track. */
    private Runnable activeStopCallback;

    /**
     * Conversion result pairing the MIDI {@link Sequence} with engine metadata.
     *
     * @param sequence      compiled MIDI sequence
     * @param usedAbc2Midi  {@code true} when converted by external {@code abc2midi}
     * @param engineSummary human-readable description of the conversion engine
     */
    public record MidiConversionResult(Sequence sequence, boolean usedAbc2Midi, String engineSummary) {}

    /**
     * Structured ABC validation report.
     *
     * @param valid         {@code true} if required ABC headers and playable notes are present
     * @param title         extracted tune title
     * @param key           extracted key signature
     * @param meter         extracted time signature
     * @param midiPrograms  discovered {@code %%MIDI program} numbers in the score
     * @param warnings      non-fatal warnings or suggestions
     * @param errors        blocking syntax errors
     */
    public record AbcValidationReport(
            boolean valid,
            String title,
            String key,
            String meter,
            List<Integer> midiPrograms,
            List<String> warnings,
            List<String> errors) {}

    /**
     * Constructs a {@code MusicPlaybackService} bound to the optional plugin context.
     *
     * @param pluginContext host {@link NadiaPluginContext} (may be {@code null} in unit tests)
     */
    public MusicPlaybackService(NadiaPluginContext pluginContext) {
        this.pluginContext = pluginContext;
    }

    /**
     * Checks whether the external {@code abc2midi} binary is available.
     *
     * @return {@code true} if {@code abc2midi} can be resolved
     */
    public boolean isAbc2MidiAvailable() {
        return resolveAbc2MidiPath().isPresent();
    }

    /**
     * Resolves the {@code abc2midi} executable from Nadia properties, system {@code PATH},
     * or common OS installation directories.
     *
     * @return optional path to the executable
     */
    public Optional<Path> resolveAbc2MidiPath() {
        if (pluginContext != null) {
            String configured = pluginContext.getProperty(PROP_ABC2MIDI_PATH, "");
            if (configured != null && !configured.isBlank()) {
                Path p = Path.of(configured.trim());
                if (Files.isRegularFile(p)) {
                    return Optional.of(p);
                }
            }
        }
        boolean isWindows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        List<String> exeNames = isWindows ? List.of("abc2midi.exe", "abc2midi.bat", "abc2midi") : List.of("abc2midi");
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
                        // Skip malformed PATH entries
                    }
                }
            }
        }
        List<String> knownPaths = isWindows
                ? List.of(
                        "C:\\Program Files\\EasyABC\\bin\\abc2midi.exe",
                        "C:\\Program Files (x86)\\EasyABC\\bin\\abc2midi.exe",
                        "C:\\ProgramData\\chocolatey\\bin\\abc2midi.exe",
                        "C:\\tools\\abcmidi\\abc2midi.exe",
                        System.getProperty("user.home", "") + "\\scoop\\shims\\abc2midi.exe"
                )
                : List.of("/usr/bin/abc2midi", "/usr/local/bin/abc2midi", "/opt/homebrew/bin/abc2midi");
        for (String known : knownPaths) {
            try {
                Path p = Path.of(known);
                if (Files.isRegularFile(p)) {
                    return Optional.of(p);
                }
            } catch (Exception ignored) {
                // Skip invalid paths
            }
        }
        return Optional.empty();
    }

    /**
     * Validates an ABC notation score and extracts key metadata and {@code %%MIDI program} directives.
     *
     * @param abcNotation raw ABC notation text
     * @return structured {@link AbcValidationReport}
     */
    public AbcValidationReport validate(String abcNotation) {
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        List<Integer> programs = new ArrayList<>();
        if (abcNotation == null || abcNotation.isBlank()) {
            errors.add("ABC notation is empty.");
            return new AbcValidationReport(false, "", "", "", programs, warnings, errors);
        }

        String text = abcNotation.replace("\r\n", "\n");
        String title = extractField(text, "T");
        String key = extractField(text, "K");
        String meter = extractField(text, "M");

        if (extractField(text, "X").isBlank()) {
            warnings.add("Missing X: reference number header (X:1 will be injected automatically).");
        }
        if (title.isBlank()) {
            warnings.add("Missing T: title header.");
        }
        if (meter.isBlank()) {
            warnings.add("Missing M: time signature header (defaults to 4/4).");
        }
        if (key.isBlank()) {
            errors.add("Missing required K: key signature header.");
        }

        Matcher pm = MIDI_PROGRAM_PATTERN.matcher(text);
        while (pm.find()) {
            programs.add(Integer.parseInt(pm.group(1)));
        }
        if (programs.isEmpty()) {
            warnings.add("No %%MIDI program directive found (defaults to GM 0 Acoustic Grand Piano).");
        }

        // Verify at least one music note appears after the K: header
        Matcher km = KEY_HEADER_PATTERN.matcher(text);
        if (km.find()) {
            String body = text.substring(km.end());
            if (!Pattern.compile("[A-Ga-g]").matcher(body).find()) {
                errors.add("No playable music notes found after the K: key header.");
            }
        }

        return new AbcValidationReport(errors.isEmpty(), title, key, meter, programs, warnings, errors);
    }

    /**
     * Applies an optional General MIDI instrument override ({@code 0..127}) to an ABC score.
     *
     * @param abcNotation         raw ABC score
     * @param midiProgramOverride 0-based GM program number, or {@code null} to keep score instruments
     * @return prepared ABC score string
     */
    public String applyInstrumentOverride(String abcNotation, Integer midiProgramOverride) {
        String normalized = normalizeAbcHeaders(abcNotation);
        if (midiProgramOverride == null) {
            return normalized;
        }
        int clamped = Math.max(0, Math.min(127, midiProgramOverride));
        String directive = "%%MIDI program " + clamped;
        if (MIDI_PROGRAM_PATTERN.matcher(normalized).find()) {
            return MIDI_PROGRAM_PATTERN.matcher(normalized).replaceAll(Matcher.quoteReplacement(directive));
        }
        Matcher keyMatcher = KEY_HEADER_PATTERN.matcher(normalized);
        if (keyMatcher.find()) {
            int pos = keyMatcher.end();
            return normalized.substring(0, pos) + "\n" + directive + normalized.substring(pos);
        }
        return directive + "\n" + normalized;
    }

    /**
     * Converts ABC notation into a MIDI {@link Sequence}, using {@code abc2midi} when installed
     * and falling back to the built-in pure-Java parser otherwise.
     *
     * @param abcNotation         raw ABC notation
     * @param midiProgramOverride optional 0-based GM instrument override
     * @return conversion result containing the MIDI sequence and engine summary
     * @throws IOException              if file or subprocess I/O fails
     * @throws InvalidMidiDataException if MIDI encoding fails
     */
    public MidiConversionResult convertToMidiSequence(String abcNotation, Integer midiProgramOverride)
            throws IOException, InvalidMidiDataException {
        String prepared = applyInstrumentOverride(abcNotation, midiProgramOverride);
        Optional<Path> abc2midi = resolveAbc2MidiPath();
        if (abc2midi.isPresent()) {
            try {
                Sequence seq = convertWithAbc2Midi(abc2midi.get(), prepared);
                return new MidiConversionResult(seq, true, "abc2midi + javax.sound.midi");
            } catch (Exception e) {
                logger.warn("[MusicPlaybackService] abc2midi failed ({}), using built-in MIDI fallback", e.getMessage());
            }
        }
        Sequence fallback = convertWithBuiltInParser(prepared, midiProgramOverride);
        return new MidiConversionResult(fallback, false, "Built-in MIDI Synthesizer (javax.sound.midi)");
    }

    /**
     * Exports ABC notation to a Standard MIDI File ({@code .mid}).
     *
     * @param abcNotation         raw ABC notation
     * @param targetMidiFile      output {@code .mid} file path
     * @param midiProgramOverride optional 0-based GM instrument override
     * @return conversion result metadata
     * @throws IOException              if writing fails
     * @throws InvalidMidiDataException if MIDI encoding fails
     */
    public MidiConversionResult exportToMidiFile(String abcNotation, Path targetMidiFile, Integer midiProgramOverride)
            throws IOException, InvalidMidiDataException {
        MidiConversionResult result = convertToMidiSequence(abcNotation, midiProgramOverride);
        if (targetMidiFile.getParent() != null) {
            Files.createDirectories(targetMidiFile.getParent());
        }
        int[] types = MidiSystem.getMidiFileTypes(result.sequence());
        int fileType = (types != null && types.length > 0) ? types[0] : 1;
        MidiSystem.write(result.sequence(), fileType, targetMidiFile.toFile());
        return result;
    }

    /**
     * Plays ABC notation asynchronously via {@link MidiSystem#getSequencer()}.
     *
     * @param abcNotation         raw ABC notation
     * @param midiProgramOverride optional 0-based GM instrument override
     * @param onStarted           optional callback receiving engine summary when playback begins
     * @param onFinished          optional callback invoked when playback ends or is stopped
     * @param onError             optional callback receiving error details on failure
     */
    public void playAsync(
            String abcNotation,
            Integer midiProgramOverride,
            Consumer<String> onStarted,
            Runnable onFinished,
            Consumer<String> onError) {
        Thread.ofVirtual().name("music-plugin-midi-player").start(() -> {
            try {
                MidiConversionResult result = convertToMidiSequence(abcNotation, midiProgramOverride);
                startSequence(result.sequence(), onFinished);
                if (onStarted != null) {
                    onStarted.accept(result.engineSummary());
                }
            } catch (Exception e) {
                logger.warn("[MusicPlaybackService] Playback failed: {}", e.getMessage(), e);
                if (onError != null) {
                    onError.accept(e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
                }
                if (onFinished != null) {
                    onFinished.run();
                }
            }
        });
    }

    /**
     * Stops active MIDI playback and releases the sequencer.
     */
    public void stop() {
        Runnable cb;
        synchronized (playbackLock) {
            cb = activeStopCallback;
            activeStopCallback = null;
            closeSequencerLocked();
        }
        if (cb != null) {
            cb.run();
        }
    }

    /**
     * Returns whether MIDI playback is currently running.
     *
     * @return {@code true} if playing
     */
    public boolean isPlaying() {
        synchronized (playbackLock) {
            return activeSequencer != null && activeSequencer.isOpen() && activeSequencer.isRunning();
        }
    }

    /**
     * Returns the current playback position in microseconds, or {@code 0} when idle.
     *
     * @return current position in microseconds
     */
    public long getMicrosecondPosition() {
        synchronized (playbackLock) {
            if (activeSequencer != null && activeSequencer.isOpen()) {
                return Math.max(0L, activeSequencer.getMicrosecondPosition());
            }
            return 0L;
        }
    }

    /**
     * Returns the total duration of the loaded MIDI sequence in microseconds, or {@code 0} when idle.
     *
     * @return total sequence duration in microseconds
     */
    public long getMicrosecondLength() {
        synchronized (playbackLock) {
            if (activeSequencer != null && activeSequencer.isOpen()) {
                return Math.max(0L, activeSequencer.getMicrosecondLength());
            }
            return 0L;
        }
    }

    /**
     * Formats microseconds as {@code m:ss}.
     *
     * @param microseconds duration in microseconds
     * @return formatted {@code m:ss} timestamp
     */
    public static String formatMicroseconds(long microseconds) {
        long totalSeconds = Math.max(0L, microseconds / 1_000_000L);
        long minutes = totalSeconds / 60L;
        long seconds = totalSeconds % 60L;
        return minutes + ":" + (seconds < 10 ? "0" : "") + seconds;
    }

    /**
     * Starts a compiled MIDI {@link Sequence} on the default {@link Sequencer}.
     *
     * @param sequence   MIDI sequence to play
     * @param onFinished optional completion callback
     * @throws MidiUnavailableException if sequencer cannot be opened
     * @throws InvalidMidiDataException if sequence is invalid
     */
    private void startSequence(Sequence sequence, Runnable onFinished)
            throws MidiUnavailableException, InvalidMidiDataException {
        Runnable prev;
        synchronized (playbackLock) {
            prev = activeStopCallback;
            activeStopCallback = null;
            closeSequencerLocked();
        }
        if (prev != null) {
            prev.run();
        }

        Sequencer sequencer = MidiSystem.getSequencer();
        sequencer.open();
        sequencer.setSequence(sequence);
        sequencer.addMetaEventListener(meta -> {
            if (meta.getType() == MIDI_META_END_OF_TRACK) {
                Runnable cb;
                synchronized (playbackLock) {
                    if (activeSequencer != sequencer) {
                        return;
                    }
                    cb = activeStopCallback;
                    activeStopCallback = null;
                    closeSequencerLocked();
                }
                if (cb != null) {
                    cb.run();
                }
            }
        });
        synchronized (playbackLock) {
            activeSequencer = sequencer;
            activeStopCallback = onFinished;
        }
        sequencer.start();
    }

    /**
     * Closes the active sequencer while holding {@link #playbackLock}.
     */
    private void closeSequencerLocked() {
        if (activeSequencer != null) {
            try {
                if (activeSequencer.isRunning()) {
                    activeSequencer.stop();
                }
            } catch (Exception ignored) {
                // Ignore stop race
            }
            try {
                if (activeSequencer.isOpen()) {
                    activeSequencer.close();
                }
            } catch (Exception ignored) {
                // Ignore close failure
            }
            activeSequencer = null;
        }
    }

    /**
     * Runs external {@code abc2midi} on a temporary file and parses the resulting {@code .mid}.
     *
     * @param exe         path to {@code abc2midi}
     * @param abcNotation prepared ABC notation
     * @return loaded MIDI sequence
     * @throws IOException              if subprocess fails
     * @throws InvalidMidiDataException if MIDI parsing fails
     */
    private Sequence convertWithAbc2Midi(Path exe, String abcNotation)
            throws IOException, InvalidMidiDataException {
        Path tempDir = Files.createTempDirectory("nadia-music-abc2midi-");
        Path abcFile = tempDir.resolve("tune.abc");
        Path midFile = tempDir.resolve("tune.mid");
        try {
            Files.writeString(abcFile, abcNotation, StandardCharsets.UTF_8);
            ProcessBuilder pb = new ProcessBuilder(
                    exe.toAbsolutePath().toString(),
                    abcFile.toAbsolutePath().toString(),
                    "-o",
                    midFile.toAbsolutePath().toString()
            );
            pb.redirectErrorStream(true);
            Process proc = pb.start();
            String output = new String(proc.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            boolean done;
            try {
                done = proc.waitFor(ABC2MIDI_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                proc.destroyForcibly();
                throw new IOException("abc2midi interrupted", ie);
            }
            if (!done) {
                proc.destroyForcibly();
                throw new IOException("abc2midi timed out");
            }
            if (!Files.isRegularFile(midFile) || Files.size(midFile) == 0) {
                throw new IOException("abc2midi produced no MIDI output (exit " + proc.exitValue() + "): " + output.trim());
            }
            return MidiSystem.getSequence(midFile.toFile());
        } finally {
            try {
                Files.deleteIfExists(midFile);
                Files.deleteIfExists(abcFile);
                Files.deleteIfExists(tempDir);
            } catch (IOException ignored) {
                // Best-effort cleanup
            }
        }
    }

    /**
     * Built-in pure-Java ABC-to-MIDI parser used when external {@code abc2midi} is absent.
     *
     * @param abcNotation         prepared ABC score
     * @param midiProgramOverride optional 0-based GM instrument override
     * @return playable {@link Sequence}
     * @throws InvalidMidiDataException if MIDI encoding fails
     */
    private Sequence convertWithBuiltInParser(String abcNotation, Integer midiProgramOverride)
            throws InvalidMidiDataException {
        Sequence sequence = new Sequence(Sequence.PPQ, FALLBACK_PPQ);
        Track controlTrack = sequence.createTrack();

        double defaultNoteLength = 0.125;
        int bpm = 120;
        Map<Character, Integer> keyAccidentals = new HashMap<>();
        int defaultProgram = midiProgramOverride != null ? Math.max(0, Math.min(127, midiProgramOverride)) : 0;

        Map<String, Track> voiceTracks = new HashMap<>();
        Map<String, Integer> voiceChannels = new HashMap<>();
        Map<String, Long> voiceTicks = new HashMap<>();
        Map<String, Integer> voicePrograms = new HashMap<>();
        String currentVoice = "1";
        boolean inBody = false;

        for (String rawLine : abcNotation.split("\r?\n")) {
            String trimmed = rawLine.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            Matcher pm = MIDI_PROGRAM_PATTERN.matcher(trimmed);
            if (pm.matches()) {
                int parsed = Math.max(0, Math.min(127, Integer.parseInt(pm.group(1))));
                int effective = midiProgramOverride != null ? defaultProgram : parsed;
                if (!inBody) {
                    defaultProgram = effective;
                } else {
                    voicePrograms.put(currentVoice, effective);
                    int ch = voiceChannels.computeIfAbsent(currentVoice, k -> allocateChannel(voiceChannels.size()));
                    Track trk = voiceTracks.computeIfAbsent(currentVoice, k -> sequence.createTrack());
                    long tick = voiceTicks.computeIfAbsent(currentVoice, k -> 0L);
                    trk.add(new MidiEvent(new ShortMessage(ShortMessage.PROGRAM_CHANGE, ch, effective, 0), tick));
                }
                continue;
            }
            if (trimmed.startsWith("%")) {
                continue;
            }
            String line = stripComment(rawLine).trim();
            if (line.length() >= 2 && Character.isLetter(line.charAt(0)) && line.charAt(1) == ':') {
                char field = Character.toUpperCase(line.charAt(0));
                String val = line.substring(2).trim();
                switch (field) {
                    case 'L' -> defaultNoteLength = parseFraction(val, defaultNoteLength);
                    case 'Q' -> bpm = parseTempo(val, bpm);
                    case 'K' -> {
                        keyAccidentals = keySignatureAccidentals(val);
                        inBody = true;
                    }
                    case 'V' -> {
                        String id = val.split("\\s+")[0];
                        if (!id.isBlank()) {
                            currentVoice = id;
                        }
                    }
                    default -> {
                        // Ignore metadata fields
                    }
                }
                continue;
            }
            if (!inBody) {
                continue;
            }
            if (!voiceTracks.containsKey(currentVoice)) {
                int ch = allocateChannel(voiceChannels.size());
                Track trk = sequence.createTrack();
                int prog = voicePrograms.getOrDefault(currentVoice, defaultProgram);
                trk.add(new MidiEvent(new ShortMessage(ShortMessage.PROGRAM_CHANGE, ch, prog, 0), 0));
                voiceChannels.put(currentVoice, ch);
                voiceTracks.put(currentVoice, trk);
                voiceTicks.put(currentVoice, 0L);
            }
            long updatedTick = parseMusicLine(
                    line,
                    voiceTracks.get(currentVoice),
                    voiceChannels.get(currentVoice),
                    voiceTicks.get(currentVoice),
                    defaultNoteLength,
                    keyAccidentals
            );
            voiceTicks.put(currentVoice, updatedTick);
        }

        int mpq = Math.max(100_000, Math.min(2_000_000, 60_000_000 / Math.max(30, Math.min(300, bpm))));
        byte[] tempoBytes = new byte[]{
                (byte) ((mpq >> 16) & 0xFF),
                (byte) ((mpq >> 8) & 0xFF),
                (byte) (mpq & 0xFF)
        };
        controlTrack.add(new MidiEvent(new MetaMessage(MIDI_META_SET_TEMPO, tempoBytes, 3), 0));
        long maxTick = voiceTicks.values().stream().mapToLong(Long::longValue).max().orElse(FALLBACK_PPQ);
        controlTrack.add(new MidiEvent(new MetaMessage(MIDI_META_END_OF_TRACK, new byte[0], 0), maxTick + FALLBACK_PPQ / 2));
        return sequence;
    }

    /**
     * Parses a single music line into MIDI Note-On/Note-Off events.
     *
     * @param line              ABC music line
     * @param track             MIDI track
     * @param channel           MIDI channel
     * @param startTick         starting tick
     * @param defaultNoteLength base note duration in whole notes
     * @param keyAccidentals    active key signature map
     * @return updated tick
     * @throws InvalidMidiDataException if MIDI encoding fails
     */
    private static long parseMusicLine(
            String line,
            Track track,
            int channel,
            long startTick,
            double defaultNoteLength,
            Map<Character, Integer> keyAccidentals) throws InvalidMidiDataException {
        long tick = startTick;
        Map<Character, Integer> barAcc = new HashMap<>();
        int i = 0;
        int len = line.length();
        while (i < len) {
            char c = line.charAt(i);
            if (Character.isWhitespace(c) || c == '(' || c == ')' || c == '-' || c == '~' || c == '.') {
                i++;
                continue;
            }
            if (c == '"') {
                int end = line.indexOf('"', i + 1);
                i = end >= 0 ? end + 1 : len;
                continue;
            }
            if (c == '!') {
                int end = line.indexOf('!', i + 1);
                i = end >= 0 ? end + 1 : len;
                continue;
            }
            if (c == '{') {
                int end = line.indexOf('}', i + 1);
                i = end >= 0 ? end + 1 : len;
                continue;
            }
            if (c == '|') {
                barAcc.clear();
                i++;
                continue;
            }
            if (c == '[') {
                int close = line.indexOf(']', i + 1);
                if (close > i + 2 && Character.isLetter(line.charAt(i + 1)) && line.charAt(i + 2) == ':') {
                    i = close + 1;
                    continue;
                }
                if (close > i) {
                    String body = line.substring(i + 1, close);
                    int next = close + 1;
                    StringBuilder dur = new StringBuilder();
                    while (next < len && (Character.isDigit(line.charAt(next)) || line.charAt(next) == '/')) {
                        dur.append(line.charAt(next++));
                    }
                    double mult = parseDuration(dur.toString());
                    long ticks = Math.max(30L, Math.round(defaultNoteLength * 4.0 * mult * FALLBACK_PPQ));
                    long offTick = tick + Math.max(20L, Math.round(ticks * 0.92));
                    Matcher m = ABC_NOTE_PATTERN.matcher(body);
                    while (m.find()) {
                        int pitch = resolvePitch(m.group(1), m.group(2), m.group(3), keyAccidentals, barAcc);
                        track.add(new MidiEvent(new ShortMessage(ShortMessage.NOTE_ON, channel, pitch, 82), tick));
                        track.add(new MidiEvent(new ShortMessage(ShortMessage.NOTE_OFF, channel, pitch, 0), offTick));
                    }
                    tick += ticks;
                    i = next;
                    continue;
                }
            }
            if (c == 'z' || c == 'Z' || c == 'x' || c == 'X') {
                int next = i + 1;
                StringBuilder dur = new StringBuilder();
                while (next < len && (Character.isDigit(line.charAt(next)) || line.charAt(next) == '/')) {
                    dur.append(line.charAt(next++));
                }
                tick += Math.max(30L, Math.round(defaultNoteLength * 4.0 * parseDuration(dur.toString()) * FALLBACK_PPQ));
                i = next;
                continue;
            }
            if (c == '^' || c == '_' || c == '=' || (c >= 'A' && c <= 'G') || (c >= 'a' && c <= 'g')) {
                Matcher m = ABC_NOTE_PATTERN.matcher(line);
                m.region(i, len);
                if (m.lookingAt()) {
                    int pitch = resolvePitch(m.group(1), m.group(2), m.group(3), keyAccidentals, barAcc);
                    long ticks = Math.max(30L, Math.round(defaultNoteLength * 4.0 * parseDuration(m.group(4)) * FALLBACK_PPQ));
                    long offTick = tick + Math.max(20L, Math.round(ticks * 0.92));
                    track.add(new MidiEvent(new ShortMessage(ShortMessage.NOTE_ON, channel, pitch, 88), tick));
                    track.add(new MidiEvent(new ShortMessage(ShortMessage.NOTE_OFF, channel, pitch, 0), offTick));
                    tick += ticks;
                    i = m.end();
                    continue;
                }
            }
            i++;
        }
        return tick;
    }

    /**
     * Ensures minimal ABC headers ({@code X:1}, {@code T:}, {@code K:C}) are present.
     *
     * @param rawAbc raw ABC string
     * @return normalized ABC string
     */
    private static String normalizeAbcHeaders(String rawAbc) {
        if (rawAbc == null) {
            return "X:1\nT:Untitled\nM:4/4\nL:1/8\nK:C\n";
        }
        String trimmed = rawAbc.replace("\r\n", "\n").replace("\r", "\n").trim();
        StringBuilder sb = new StringBuilder();
        if (!Pattern.compile("(?m)^\\s*X\\s*:").matcher(trimmed).find()) {
            sb.append("X:1\n");
        }
        if (!Pattern.compile("(?m)^\\s*T\\s*:").matcher(trimmed).find()) {
            sb.append("T:Untitled\n");
        }
        sb.append(trimmed);
        if (!KEY_HEADER_PATTERN.matcher(sb).find()) {
            sb.append("\nK:C\n");
        }
        return sb.toString();
    }

    /**
     * Extracts the value of an ABC single-letter header field.
     *
     * @param text  ABC text
     * @param field single-letter header key (e.g., {@code "T"}, {@code "K"})
     * @return trimmed field value or empty string
     */
    private static String extractField(String text, String field) {
        Matcher m = Pattern.compile("(?m)^\\s*" + Pattern.quote(field) + "\\s*:\\s*([^\\r\\n%]+)").matcher(text);
        return m.find() ? m.group(1).trim() : "";
    }

    /**
     * Resolves an ABC pitch token to a clamped MIDI note number.
     */
    private static int resolvePitch(
            String acc, String letter, String octMods,
            Map<Character, Integer> keyAcc, Map<Character, Integer> barAcc) {
        char ch = letter.charAt(0);
        char upper = Character.toUpperCase(ch);
        int base = switch (upper) {
            case 'C' -> 0;
            case 'D' -> 2;
            case 'E' -> 4;
            case 'F' -> 5;
            case 'G' -> 7;
            case 'A' -> 9;
            case 'B' -> 11;
            default -> 0;
        };
        int octave = Character.isLowerCase(ch) ? 5 : 4;
        if (octMods != null) {
            for (int k = 0; k < octMods.length(); k++) {
                if (octMods.charAt(k) == '\'') octave++;
                else if (octMods.charAt(k) == ',') octave--;
            }
        }
        int offset;
        if (acc != null && !acc.isEmpty()) {
            offset = switch (acc) {
                case "^" -> 1;
                case "^^" -> 2;
                case "_" -> -1;
                case "__" -> -2;
                default -> 0;
            };
            barAcc.put(upper, offset);
        } else if (barAcc.containsKey(upper)) {
            offset = barAcc.get(upper);
        } else {
            offset = keyAcc.getOrDefault(upper, 0);
        }
        return Math.max(21, Math.min(108, (octave + 1) * 12 + base + offset));
    }

    /** Parses an ABC duration suffix relative to {@code L:}. */
    private static double parseDuration(String suffix) {
        if (suffix == null || suffix.isBlank()) return 1.0;
        String s = suffix.trim();
        if (!s.contains("/")) {
            try {
                return Math.max(0.125, Double.parseDouble(s));
            } catch (NumberFormatException e) {
                return 1.0;
            }
        }
        String[] parts = s.split("/", -1);
        double num = parts[0].isEmpty() ? 1.0 : safeDouble(parts[0], 1.0);
        double den = (parts.length < 2 || parts[1].isEmpty()) ? 2.0 : safeDouble(parts[1], 2.0);
        return den <= 0.0 ? 1.0 : Math.max(0.0625, num / den);
    }

    /** Computes sharp/flat offsets for a standard ABC key signature. */
    private static Map<Character, Integer> keySignatureAccidentals(String keySpec) {
        Map<Character, Integer> acc = new HashMap<>();
        if (keySpec == null || keySpec.isBlank()) return acc;
        String token = keySpec.trim().split("\\s+")[0].replace("maj", "").replace("Maj", "");
        boolean isMinor = token.endsWith("m") || token.toLowerCase(Locale.ROOT).endsWith("min");
        String root = token.replaceAll("(?i)(min|m)$", "");
        int sharps = switch (root) {
            case "C" -> isMinor ? -3 : 0;
            case "G" -> isMinor ? -2 : 1;
            case "D" -> isMinor ? -1 : 2;
            case "A" -> isMinor ? 0 : 3;
            case "E" -> isMinor ? 1 : 4;
            case "B" -> isMinor ? 2 : 5;
            case "F#" -> isMinor ? 3 : 6;
            case "C#" -> isMinor ? 4 : 7;
            case "F" -> isMinor ? -4 : -1;
            case "Bb" -> isMinor ? -5 : -2;
            case "Eb" -> isMinor ? -6 : -3;
            case "Ab" -> isMinor ? -7 : -4;
            case "Db" -> -5;
            case "Gb" -> -6;
            default -> 0;
        };
        char[] sharpOrder = {'F', 'C', 'G', 'D', 'A', 'E', 'B'};
        char[] flatOrder = {'B', 'E', 'A', 'D', 'G', 'C', 'F'};
        if (sharps > 0) {
            for (int k = 0; k < Math.min(sharps, 7); k++) acc.put(sharpOrder[k], 1);
        } else if (sharps < 0) {
            for (int k = 0; k < Math.min(-sharps, 7); k++) acc.put(flatOrder[k], -1);
        }
        return acc;
    }

    /** Allocates a melodic MIDI channel skipping percussion channel 9. */
    private static int allocateChannel(int idx) {
        int ch = idx % 15;
        return ch >= 9 ? ch + 1 : ch;
    }

    /** Strips trailing ABC comments while preserving {@code %%} directives. */
    private static String stripComment(String line) {
        if (line == null) return "";
        if (line.trim().startsWith("%%")) return line;
        int idx = line.indexOf('%');
        return idx >= 0 ? line.substring(0, idx) : line;
    }

    /** Parses a fraction string such as {@code 1/8}. */
    private static double parseFraction(String text, double fallback) {
        Matcher m = FRACTION_PATTERN.matcher(text != null ? text : "");
        if (m.find()) {
            double den = safeDouble(m.group(2), 8.0);
            if (den > 0.0) return safeDouble(m.group(1), 1.0) / den;
        }
        return fallback;
    }

    /** Parses a {@code Q:} tempo string into quarter-note BPM. */
    private static int parseTempo(String text, int fallback) {
        Matcher m = TEMPO_PATTERN.matcher(text != null ? text : "");
        if (m.find()) {
            int raw = Integer.parseInt(m.group(3));
            if (m.group(1) != null && m.group(2) != null) {
                double beat = safeDouble(m.group(1), 1.0) / Math.max(1.0, safeDouble(m.group(2), 4.0));
                return Math.max(30, Math.min(300, (int) Math.round(raw * (beat / 0.25))));
            }
            return Math.max(30, Math.min(300, raw));
        }
        return fallback;
    }

    /** Parses a double with fallback. */
    private static double safeDouble(String s, double fallback) {
        try {
            return Double.parseDouble(s.trim());
        } catch (Exception e) {
            return fallback;
        }
    }
}
