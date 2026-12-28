package com.nadia.plugin.meeting;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import org.pf4j.Extension;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * PF4J {@link NadiaDiagnosticExtension} verifying Meeting Capture Whisper transcription
 * and FFmpeg loopback capture configuration.
 */
@Extension
public class MeetingCaptureDiagnosticExtension implements NadiaDiagnosticExtension {

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(PluginDiagnosticProbe.of(
                "configuration",
                "Meeting Capture: Transcription & FFmpeg Configuration",
                PluginDiagnosticCategory.PLUGINS,
                "Verifies Whisper transcription endpoint/model settings and optional FFmpeg executable path.",
                this::probeConfiguration
        ));
    }

    private PluginDiagnosticResult probeConfiguration(NadiaPluginContext context) {
        if (context == null) {
            return PluginDiagnosticResult.warning("Plugin context not bound.");
        }
        String whisperUrl = context.getProperty(MeetingCapturePlugin.PROP_WHISPER_URL, "").trim();
        String whisperKey = context.getProperty(MeetingCapturePlugin.PROP_WHISPER_API_KEY, "").trim();
        String whisperModel = context.getProperty(MeetingCapturePlugin.PROP_WHISPER_MODEL, "whisper-1").trim();
        String ffmpegPath = context.getProperty(MeetingCapturePlugin.PROP_FFMPEG_PATH, "").trim();

        boolean whisperValid = whisperUrl.isEmpty()
                || whisperUrl.startsWith("http://")
                || whisperUrl.startsWith("https://");
        boolean ffmpegValid = ffmpegPath.isEmpty() || Files.isRegularFile(Path.of(ffmpegPath));

        String details = "Transcription Mode: " + (whisperUrl.isEmpty() ? "Offline STT (default)" : "Whisper API")
                + "\nWhisper URL: " + (whisperUrl.isEmpty() ? "(not set — using offline STT)" : whisperUrl)
                + "\nWhisper API Key Set: " + !whisperKey.isEmpty()
                + "\nWhisper Model: " + (whisperModel.isEmpty() ? "whisper-1" : whisperModel)
                + "\nFFmpeg Path: " + (ffmpegPath.isEmpty() ? "(system PATH)" : ffmpegPath);

        if (!whisperValid) {
            return PluginDiagnosticResult.failed(
                    "Invalid Whisper URL (must start with http:// or https://)", details);
        }
        if (!ffmpegValid) {
            return PluginDiagnosticResult.warning(
                    "Configured FFmpeg executable not found at " + ffmpegPath,
                    details + "\nUpdate " + MeetingCapturePlugin.PROP_FFMPEG_PATH + " or leave blank to use system PATH.");
        }
        return PluginDiagnosticResult.passed("Meeting Capture configuration valid", details);
    }
}
