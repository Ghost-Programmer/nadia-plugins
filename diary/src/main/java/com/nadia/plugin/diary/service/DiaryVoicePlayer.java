package com.nadia.plugin.diary.service;

import com.nadia.app.plugin.api.NadiaPluginContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Self-contained local Text-to-Speech (TTS) speaker for the {@code diary} plugin.
 *
 * <p>Uses Windows {@code System.Speech.Synthesis.SpeechSynthesizer} via PowerShell with the
 * text passed through an environment variable ({@code NADIA_DIARY_TTS_TEXT}) so apostrophes,
 * curly quotes, em-dashes, and Unicode characters never break shell quoting. Works cleanly
 * regardless of host build version.</p>
 */
public final class DiaryVoicePlayer {

    /** SLF4J logger for TTS playback diagnostics. */
    private static final Logger logger = LoggerFactory.getLogger(DiaryVoicePlayer.class);

    /** Currently active TTS subprocess, tracked so playback can be interrupted immediately. */
    private static final AtomicReference<Process> ACTIVE_PROCESS = new AtomicReference<>();

    /** Private utility constructor. */
    private DiaryVoicePlayer() {
    }

    /** Nadia global property key for the selected OS TTS voice name (legacy fallback). */
    public static final String PROP_NADIA_VOICE_NAME = "nadia.prop.voice.name";

    /** Nadia global property key for the TTS speech rate (legacy fallback). */
    public static final String PROP_NADIA_VOICE_RATE = "nadia.prop.voice.rate";

    /** Prefix for per-staff / Nadia / Default configuration properties. */
    public static final String PROP_STAFF_PREFIX = "nadia.prop.staff.";

    /**
     * Resolves the effective voice name for a given staff persona (e.g., {@code "Therapist"})
     * using the inheritance chain: {@code staff.<slug>.voice.name} -&gt; {@code staff.default.voice.name}
     * -&gt; {@code nadia.prop.voice.name} -&gt; OS default ({@code ""}).
     *
     * @param context   host plugin context (may be {@code null})
     * @param staffName speaking staff persona name
     * @return resolved voice name, or empty string for OS default
     */
    public static String resolveVoiceNameForStaff(NadiaPluginContext context, String staffName) {
        if (context == null) {
            return "";
        }
        String slug = toStaffSlug(staffName);
        if (!"default".equals(slug)) {
            String override = context.getProperty(PROP_STAFF_PREFIX + slug + ".voice.name", "");
            if (override != null && !override.isBlank()) {
                return override.trim();
            }
        }
        String defaultVoice = context.getProperty(PROP_STAFF_PREFIX + "default.voice.name", "");
        if (defaultVoice != null && !defaultVoice.isBlank()) {
            return defaultVoice.trim();
        }
        String legacy = context.getProperty(PROP_NADIA_VOICE_NAME, "");
        return legacy != null ? legacy.trim() : "";
    }

    /**
     * Resolves the effective speech rate ({@code -10..10}) for a given staff persona using the
     * inheritance chain: {@code staff.<slug>.voice.rate} -&gt; {@code staff.default.voice.rate}
     * -&gt; {@code nadia.prop.voice.rate} -&gt; {@code 0}.
     *
     * @param context   host plugin context (may be {@code null})
     * @param staffName speaking staff persona name
     * @return resolved clamped speech rate
     */
    public static int resolveVoiceRateForStaff(NadiaPluginContext context, String staffName) {
        if (context == null) {
            return 0;
        }
        String slug = toStaffSlug(staffName);
        if (!"default".equals(slug)) {
            String override = context.getProperty(PROP_STAFF_PREFIX + slug + ".voice.rate", "");
            if (override != null && !override.isBlank()) {
                return parseRateSafe(override);
            }
        }
        String defaultRate = context.getProperty(PROP_STAFF_PREFIX + "default.voice.rate", "");
        if (defaultRate != null && !defaultRate.isBlank()) {
            return parseRateSafe(defaultRate);
        }
        return parseRateSafe(context.getProperty(PROP_NADIA_VOICE_RATE, "0"));
    }

    /**
     * Normalizes a staff persona name into the lowercase property slug used by Nadia Settings.
     *
     * @param staffName staff persona name
     * @return normalized slug (or {@code "default"})
     */
    static String toStaffSlug(String staffName) {
        if (staffName == null || staffName.isBlank() || "default".equalsIgnoreCase(staffName.trim())) {
            return "default";
        }
        String slug = staffName.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "_")
                .replaceAll("^_+|_+$", "");
        return slug.isEmpty() ? "default" : slug;
    }

    /**
     * Parses and clamps a speech rate string to {@code -10..10}, defaulting to {@code 0}.
     *
     * @param raw raw rate string
     * @return clamped integer rate
     */
    private static int parseRateSafe(String raw) {
        if (raw == null || raw.isBlank()) {
            return 0;
        }
        try {
            return Math.max(-10, Math.min(10, Integer.parseInt(raw.trim())));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * Speaks {@code text} aloud asynchronously on a background virtual thread using the system
     * default voice and normal speech rate.
     *
     * @param text       sanitized text to vocalize
     * @param onFinished optional callback invoked when playback ends
     */
    public static void speakAsync(String text, Runnable onFinished) {
        speakAsync(text, "", 0, onFinished);
    }

    /**
     * Speaks {@code text} aloud asynchronously on a background virtual thread with an optional
     * OS voice name and speech rate, stopping any prior playback first and invoking
     * {@code onFinished} when playback completes or is interrupted.
     *
     * @param text       sanitized text to vocalize
     * @param voiceName  optional OS voice name (blank uses Windows default voice)
     * @param rate       speech rate ({@code -10..10}, default {@code 0})
     * @param onFinished optional callback invoked when playback ends
     */
    public static void speakAsync(String text, String voiceName, int rate, Runnable onFinished) {
        if (text == null || text.isBlank()) {
            invokeSafe(onFinished);
            return;
        }
        stop();

        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (!os.contains("win")) {
            logger.debug("[DiaryVoicePlayer] Local Windows TTS unavailable on OS '{}'", os);
            invokeSafe(onFinished);
            return;
        }

        String bounded = text.length() > 4000 ? text.substring(0, 4000) : text;
        String safeVoice = voiceName != null ? voiceName.trim() : "";
        int clampedRate = Math.max(-10, Math.min(10, rate));
        Thread.ofVirtual().name("diary-therapist-tts").start(() -> {
            Process proc = null;
            try {
                String ps = "Add-Type -AssemblyName System.Speech; "
                        + "$s = New-Object System.Speech.Synthesis.SpeechSynthesizer; "
                        + "if ($env:NADIA_DIARY_TTS_VOICE) { try { $s.SelectVoice($env:NADIA_DIARY_TTS_VOICE) } catch {} }; "
                        + "if ($env:NADIA_DIARY_TTS_RATE) { $s.Rate = [int]$env:NADIA_DIARY_TTS_RATE }; "
                        + "$s.Speak($env:NADIA_DIARY_TTS_TEXT);";
                ProcessBuilder pb = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-Command", ps)
                        .redirectErrorStream(true);
                pb.environment().put("NADIA_DIARY_TTS_TEXT", bounded);
                pb.environment().put("NADIA_DIARY_TTS_VOICE", safeVoice);
                pb.environment().put("NADIA_DIARY_TTS_RATE", Integer.toString(clampedRate));
                proc = pb.start();
                ACTIVE_PROCESS.set(proc);
                boolean completed = proc.waitFor(120, TimeUnit.SECONDS);
                if (completed && proc.exitValue() != 0) {
                    String err = new String(proc.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
                    logger.warn("[DiaryVoicePlayer] PowerShell TTS failed (exit {}): {}", proc.exitValue(), err);
                }
            } catch (Exception ex) {
                logger.debug("[DiaryVoicePlayer] TTS playback interrupted: {}", ex.getMessage());
            } finally {
                if (proc != null && proc.isAlive()) {
                    proc.destroyForcibly();
                }
                ACTIVE_PROCESS.compareAndSet(proc, null);
                invokeSafe(onFinished);
            }
        });
    }

    /**
     * Immediately stops any currently speaking Therapist TTS process.
     */
    public static void stop() {
        Process proc = ACTIVE_PROCESS.getAndSet(null);
        if (proc != null && proc.isAlive()) {
            proc.destroyForcibly();
        }
    }

    /**
     * Runs an optional callback safely without propagating exceptions.
     *
     * @param callback optional callback to run
     */
    private static void invokeSafe(Runnable callback) {
        if (callback != null) {
            try {
                callback.run();
            } catch (Exception ignored) {
                // Keep TTS cleanup resilient
            }
        }
    }
}
