package com.nadia.plugin.meeting.capture;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.Mixer;
import javax.sound.sampled.TargetDataLine;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.DoubleConsumer;

/**
 * Simultaneous Dual-Channel Audio Capture Engine:
 * <ul>
 *     <li><b>Microphone Channel ({@code mic.wav})</b> — 16 kHz 16-bit mono PCM via {@link TargetDataLine}.</li>
 *     <li><b>System Speakers / Loopback Channel ({@code speakers.wav})</b> — captures via Java Sound loopback
 *         mixer (Stereo Mix / VB-Audio CABLE) when selected, or Windows WASAPI loopback via {@code ffmpeg}
 *         when available on PATH or configured via {@code nadia.prop.meeting.ffmpeg_path}.</li>
 *     <li><b>Mixed Track ({@code meeting-mixed.wav})</b> — pure-Java sample-clamped 16-bit PCM mix of both tracks.</li>
 * </ul>
 */
public class DualAudioCaptureEngine {

    private static final Logger logger = LoggerFactory.getLogger(DualAudioCaptureEngine.class);
    public static final AudioFormat CAPTURE_FORMAT = new AudioFormat(16000.0f, 16, 1, true, false);

    public static final String DEFAULT_MIC_LABEL = "Default Microphone";
    public static final String AUTO_SPEAKER_LABEL = "Auto (System Speakers / WASAPI Loopback)";
    public static final String DISABLED_SPEAKER_LABEL = "Disabled (Microphone Only)";

    private final AtomicBoolean recording = new AtomicBoolean(false);
    private final AtomicReference<TargetDataLine> micLine = new AtomicReference<>();
    private final AtomicReference<TargetDataLine> speakerLine = new AtomicReference<>();
    private final AtomicReference<ByteArrayOutputStream> micBuffer = new AtomicReference<>();
    private final AtomicReference<ByteArrayOutputStream> speakerBuffer = new AtomicReference<>();
    private final AtomicReference<Process> ffmpegSpeakerProcess = new AtomicReference<>();

    private volatile File activeMicWav;
    private volatile File activeSpeakerWav;
    private volatile File activeMixedWav;

    public boolean isRecording() {
        return recording.get();
    }

    public List<String> listMicrophoneDevices() {
        List<String> out = new ArrayList<>();
        out.add(DEFAULT_MIC_LABEL);
        DataLine.Info info = new DataLine.Info(TargetDataLine.class, CAPTURE_FORMAT);
        for (Mixer.Info mi : AudioSystem.getMixerInfo()) {
            try {
                Mixer m = AudioSystem.getMixer(mi);
                if (m.isLineSupported(info)) {
                    String name = mi.getName();
                    if (!isLoopbackName(name)) {
                        out.add(name);
                    }
                }
            } catch (Exception ignored) {}
        }
        return out;
    }

    public List<String> listSpeakerLoopbackOptions() {
        List<String> out = new ArrayList<>();
        out.add(AUTO_SPEAKER_LABEL);
        DataLine.Info info = new DataLine.Info(TargetDataLine.class, CAPTURE_FORMAT);
        for (Mixer.Info mi : AudioSystem.getMixerInfo()) {
            try {
                Mixer m = AudioSystem.getMixer(mi);
                if (m.isLineSupported(info) && isLoopbackName(mi.getName())) {
                    out.add(mi.getName());
                }
            } catch (Exception ignored) {}
        }
        out.add(DISABLED_SPEAKER_LABEL);
        return out;
    }

    /**
     * Starts simultaneous recording of Microphone and System Speakers.
     */
    public boolean startCapture(String micDeviceName,
                                String speakerOption,
                                String configuredFfmpegPath,
                                File micOutWav,
                                File speakerOutWav,
                                File mixedOutWav,
                                DoubleConsumer micLevelCb,
                                DoubleConsumer speakerLevelCb) {
        if (!recording.compareAndSet(false, true)) {
            return false;
        }
        this.activeMicWav = micOutWav;
        this.activeSpeakerWav = speakerOutWav;
        this.activeMixedWav = mixedOutWav;

        boolean micOk = startTargetLineCapture(micDeviceName, micLine, micBuffer, micLevelCb, "nadia-mtg-mic");
        boolean spkOk = startSpeakerCapture(speakerOption, configuredFfmpegPath, speakerOutWav, speakerLevelCb);

        if (!micOk && !spkOk) {
            recording.set(false);
            logger.warn("[DualAudioCapture] Neither microphone nor speaker loopback could be started.");
            return false;
        }
        return true;
    }

    /**
     * Stops active recording, flushes {@code mic.wav} and {@code speakers.wav}, and produces {@code meeting-mixed.wav}.
     */
    public void stopCapture() {
        if (!recording.compareAndSet(true, false)) {
            return;
        }
        closeLine(micLine.getAndSet(null));
        closeLine(speakerLine.getAndSet(null));
        stopFfmpegProcess();

        // Flush mic PCM buffer -> mic.wav
        ByteArrayOutputStream mBuf = micBuffer.getAndSet(null);
        if (mBuf != null && activeMicWav != null) {
            byte[] bytes;
            synchronized (mBuf) { bytes = mBuf.toByteArray(); }
            if (bytes.length > 0) writePcmToWav(bytes, activeMicWav);
        }

        // Flush Java Sound speaker loopback buffer -> speakers.wav (when not using ffmpeg)
        ByteArrayOutputStream sBuf = speakerBuffer.getAndSet(null);
        if (sBuf != null && activeSpeakerWav != null) {
            byte[] bytes;
            synchronized (sBuf) { bytes = sBuf.toByteArray(); }
            if (bytes.length > 0) writePcmToWav(bytes, activeSpeakerWav);
        }

        // Mix mic.wav + speakers.wav -> meeting-mixed.wav
        if (activeMixedWav != null) {
            mixWavFiles(activeMicWav, activeSpeakerWav, activeMixedWav);
        }
    }

    private boolean startTargetLineCapture(String deviceName,
                                           AtomicReference<TargetDataLine> lineRef,
                                           AtomicReference<ByteArrayOutputStream> bufRef,
                                           DoubleConsumer levelCb,
                                           String threadName) {
        try {
            TargetDataLine line = openTargetLine(deviceName);
            if (line == null) return false;
            line.open(CAPTURE_FORMAT);
            line.start();
            ByteArrayOutputStream buf = new ByteArrayOutputStream(128 * 1024);
            lineRef.set(line);
            bufRef.set(buf);

            Thread.ofVirtual().name(threadName).start(() -> {
                byte[] chunk = new byte[1600]; // 50ms
                try {
                    while (recording.get()) {
                        int read = line.read(chunk, 0, chunk.length);
                        if (read > 0) {
                            synchronized (buf) { buf.write(chunk, 0, read); }
                            if (levelCb != null) levelCb.accept(computeNormalizedRms(chunk, read));
                        }
                    }
                } catch (Exception ex) {
                    logger.debug("[DualAudioCapture] {} loop ended: {}", threadName, ex.getMessage());
                } finally {
                    closeLine(line);
                    if (levelCb != null) levelCb.accept(0.0);
                }
            });
            return true;
        } catch (Exception ex) {
            logger.warn("[DualAudioCapture] Could not start {}: {}", threadName, ex.getMessage());
            return false;
        }
    }

    private boolean startSpeakerCapture(String speakerOption,
                                        String configuredFfmpegPath,
                                        File speakerOutWav,
                                        DoubleConsumer speakerLevelCb) {
        if (DISABLED_SPEAKER_LABEL.equals(speakerOption)) {
            return false;
        }
        // 1. Explicit Java Sound loopback mixer (Stereo Mix / VB-Audio CABLE)
        if (speakerOption != null && !AUTO_SPEAKER_LABEL.equals(speakerOption)) {
            return startTargetLineCapture(speakerOption, speakerLine, speakerBuffer, speakerLevelCb, "nadia-mtg-spk");
        }
        // 2. Auto mode: prefer an available Java Sound Stereo Mix / Loopback mixer first (zero external deps, live VU!)
        String autoLoopbackMixer = findFirstLoopbackMixerName();
        if (autoLoopbackMixer != null) {
            logger.info("[DualAudioCapture] Using Java Sound loopback mixer: {}", autoLoopbackMixer);
            return startTargetLineCapture(autoLoopbackMixer, speakerLine, speakerBuffer, speakerLevelCb, "nadia-mtg-spk");
        }
        // 3. Fallback: FFmpeg WASAPI loopback capture (Windows)
        String ffmpeg = (configuredFfmpegPath != null && !configuredFfmpegPath.isBlank())
                ? configuredFfmpegPath.trim() : "ffmpeg";
        if (speakerOutWav != null && startFfmpegWasapiLoopback(ffmpeg, speakerOutWav, speakerLevelCb)) {
            return true;
        }
        logger.info("[DualAudioCapture] No speaker loopback mixer or ffmpeg WASAPI available; continuing with microphone.");
        return false;
    }

    private boolean startFfmpegWasapiLoopback(String ffmpegBin, File outWav, DoubleConsumer levelCb) {
        try {
            if (outWav.getParentFile() != null) outWav.getParentFile().mkdirs();
            ProcessBuilder pb = new ProcessBuilder(
                    ffmpegBin, "-y",
                    "-f", "wasapi", "-loopback", "1", "-i", "default",
                    "-ac", "1", "-ar", "16000", "-sample_fmt", "s16",
                    outWav.getAbsolutePath());
            pb.redirectErrorStream(true);
            Process proc = pb.start();
            ffmpegSpeakerProcess.set(proc);
            Thread.ofVirtual().name("nadia-mtg-ffmpeg-spk").start(() -> {
                try {
                    long lastSize = 0;
                    while (recording.get() && proc.isAlive()) {
                        Thread.sleep(200);
                        long cur = outWav.exists() ? outWav.length() : 0;
                        if (levelCb != null) {
                            levelCb.accept(cur > lastSize ? 0.35 : 0.05);
                        }
                        lastSize = cur;
                    }
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                } finally {
                    if (levelCb != null) levelCb.accept(0.0);
                }
            });
            logger.info("[DualAudioCapture] Started FFmpeg WASAPI speaker loopback -> {}", outWav.getName());
            return true;
        } catch (Exception ex) {
            logger.debug("[DualAudioCapture] FFmpeg WASAPI loopback unavailable ({}): {}", ffmpegBin, ex.getMessage());
            return false;
        }
    }

    private void stopFfmpegProcess() {
        Process proc = ffmpegSpeakerProcess.getAndSet(null);
        if (proc == null) return;
        try {
            // Send 'q' so ffmpeg finalizes the WAV RIFF header cleanly
            OutputStream os = proc.getOutputStream();
            os.write("q\n".getBytes(StandardCharsets.UTF_8));
            os.flush();
            if (!proc.waitFor(4, TimeUnit.SECONDS)) {
                proc.destroyForcibly();
            }
        } catch (Exception ex) {
            proc.destroyForcibly();
        }
    }

    private TargetDataLine openTargetLine(String deviceName) throws Exception {
        DataLine.Info info = new DataLine.Info(TargetDataLine.class, CAPTURE_FORMAT);
        if (deviceName != null && !deviceName.isBlank() && !DEFAULT_MIC_LABEL.equals(deviceName)) {
            for (Mixer.Info mi : AudioSystem.getMixerInfo()) {
                if (mi.getName().equals(deviceName)) {
                    Mixer m = AudioSystem.getMixer(mi);
                    if (m.isLineSupported(info)) {
                        return (TargetDataLine) m.getLine(info);
                    }
                }
            }
        }
        if (!AudioSystem.isLineSupported(info)) return null;
        return (TargetDataLine) AudioSystem.getLine(info);
    }

    private String findFirstLoopbackMixerName() {
        DataLine.Info info = new DataLine.Info(TargetDataLine.class, CAPTURE_FORMAT);
        for (Mixer.Info mi : AudioSystem.getMixerInfo()) {
            try {
                if (isLoopbackName(mi.getName()) && AudioSystem.getMixer(mi).isLineSupported(info)) {
                    return mi.getName();
                }
            } catch (Exception ignored) {}
        }
        return null;
    }

    private static boolean isLoopbackName(String name) {
        if (name == null) return false;
        String l = name.toLowerCase(Locale.ROOT);
        return l.contains("stereo mix") || l.contains("loopback") || l.contains("what u hear")
                || l.contains("cable output") || l.contains("vb-audio") || l.contains("wave out");
    }

    private static void closeLine(TargetDataLine line) {
        if (line == null) return;
        try { line.stop(); } catch (Exception ignored) {}
        try { line.close(); } catch (Exception ignored) {}
    }

    /**
     * Computes normalized RMS amplitude ({@code 0.0..1.0}) from 16-bit little-endian PCM bytes.
     */
    public static double computeNormalizedRms(byte[] pcm, int len) {
        if (pcm == null || len < 2) return 0.0;
        int samples = len / 2;
        double sumSq = 0.0;
        for (int i = 0; i < samples; i++) {
            int lo = pcm[i * 2] & 0xFF;
            int hi = pcm[i * 2 + 1];
            short s = (short) ((hi << 8) | lo);
            double n = s / 32768.0;
            sumSq += n * n;
        }
        return Math.min(1.0, Math.sqrt(sumSq / samples) * 3.5);
    }

    /**
     * Pure-Java sample-clamped mixer combining two 16-bit little-endian mono PCM buffers.
     */
    public static byte[] mixPcm16(byte[] a, byte[] b) {
        int lenA = a != null ? (a.length - (a.length % 2)) : 0;
        int lenB = b != null ? (b.length - (b.length % 2)) : 0;
        int maxLen = Math.max(lenA, lenB);
        byte[] out = new byte[maxLen];
        for (int i = 0; i < maxLen; i += 2) {
            int sA = (i < lenA) ? (short) (((a[i + 1]) << 8) | (a[i] & 0xFF)) : 0;
            int sB = (i < lenB) ? (short) (((b[i + 1]) << 8) | (b[i] & 0xFF)) : 0;
            int mixed = Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, sA + sB));
            out[i] = (byte) (mixed & 0xFF);
            out[i + 1] = (byte) ((mixed >> 8) & 0xFF);
        }
        return out;
    }

    public static void writePcmToWav(byte[] pcmBytes, File outFile) {
        if (pcmBytes == null || pcmBytes.length == 0 || outFile == null) return;
        try {
            if (outFile.getParentFile() != null) outFile.getParentFile().mkdirs();
            try (ByteArrayInputStream bais = new ByteArrayInputStream(pcmBytes);
                 AudioInputStream ais = new AudioInputStream(bais, CAPTURE_FORMAT,
                         pcmBytes.length / CAPTURE_FORMAT.getFrameSize())) {
                AudioSystem.write(ais, AudioFileFormat.Type.WAVE, outFile);
            }
        } catch (IOException ex) {
            logger.warn("[DualAudioCapture] Failed writing WAV {}: {}", outFile, ex.getMessage());
        }
    }

    /**
     * Mixes {@code micWav} and {@code speakerWav} into {@code outMixedWav}. If only one exists, copies it.
     */
    public static boolean mixWavFiles(File micWav, File speakerWav, File outMixedWav) {
        boolean hasMic = micWav != null && micWav.exists() && micWav.length() > 44;
        boolean hasSpk = speakerWav != null && speakerWav.exists() && speakerWav.length() > 44;
        if (!hasMic && !hasSpk) return false;
        try {
            if (hasMic && !hasSpk) {
                Files.copy(micWav.toPath(), outMixedWav.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                return true;
            }
            if (!hasMic) {
                Files.copy(speakerWav.toPath(), outMixedWav.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                return true;
            }
            byte[] pcmA = readWavPcm(micWav);
            byte[] pcmB = readWavPcm(speakerWav);
            writePcmToWav(mixPcm16(pcmA, pcmB), outMixedWav);
            return outMixedWav.exists();
        } catch (Exception ex) {
            logger.warn("[DualAudioCapture] Failed mixing WAV tracks: {}", ex.getMessage());
            return false;
        }
    }

    private static byte[] readWavPcm(File wavFile) throws Exception {
        try (AudioInputStream ais = AudioSystem.getAudioInputStream(wavFile)) {
            return ais.readAllBytes();
        }
    }
}
