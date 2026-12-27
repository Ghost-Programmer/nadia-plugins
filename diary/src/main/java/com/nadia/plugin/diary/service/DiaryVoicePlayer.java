package com.nadia.plugin.diary.service;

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

    /**
     * Speaks {@code text} aloud asynchronously on a background virtual thread, stopping any prior
     * playback first and invoking {@code onFinished} when playback completes or is interrupted.
     *
     * @param text       sanitized text to vocalize
     * @param onFinished optional callback invoked when playback ends
     */
    public static void speakAsync(String text, Runnable onFinished) {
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
        Thread.ofVirtual().name("diary-therapist-tts").start(() -> {
            Process proc = null;
            try {
                String ps = "Add-Type -AssemblyName System.Speech; "
                        + "$s = New-Object System.Speech.Synthesis.SpeechSynthesizer; "
                        + "$s.Rate = 0; "
                        + "$s.Speak($env:NADIA_DIARY_TTS_TEXT);";
                ProcessBuilder pb = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-Command", ps)
                        .redirectErrorStream(true);
                pb.environment().put("NADIA_DIARY_TTS_TEXT", bounded);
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
