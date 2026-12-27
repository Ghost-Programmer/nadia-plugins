package com.nadia.plugin.meeting.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.plugin.meeting.MeetingCapturePlugin;
import com.nadia.plugin.meeting.model.MeetingSession;
import com.nadia.plugin.meeting.model.MeetingSession.TranscriptLine;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Dual-track Meeting Transcription service.
 * <p>
 * Automatically uses a configured Whisper / OpenAI-compatible {@code /v1/audio/transcriptions}
 * endpoint when {@code nadia.prop.meeting.whisper_url} is set, and defaults cleanly to
 * <b>Windows Offline Speech Recognition ({@code System.Speech.Recognition})</b> when no Whisper URL
 * is configured.
 * </p>
 */
public class MeetingTranscriptionService {

    private static final Logger logger = LoggerFactory.getLogger(MeetingTranscriptionService.class);
    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .build();

    /**
     * Transcribes both {@code mic.wav} (attributed to {@code Me (Mic)}) and {@code speakers.wav}
     * (attributed to {@code Speakers / Remote}) into speaker-attributed {@link TranscriptLine} entries.
     */
    public List<TranscriptLine> transcribeSession(MeetingSession session, NadiaPluginContext context) {
        List<TranscriptLine> lines = new ArrayList<>();
        if (session == null) return lines;

        String whisperUrl = context != null
                ? context.getProperty(MeetingCapturePlugin.PROP_WHISPER_URL, "").trim() : "";
        String whisperKey = context != null
                ? context.getProperty(MeetingCapturePlugin.PROP_WHISPER_API_KEY, "").trim() : "";
        String whisperModel = context != null
                ? context.getProperty(MeetingCapturePlugin.PROP_WHISPER_MODEL, "whisper-1").trim() : "whisper-1";
        if (whisperModel.isBlank()) whisperModel = "whisper-1";

        boolean useWhisper = whisperUrl.startsWith("http://") || whisperUrl.startsWith("https://");

        File micWav = session.micAudioPath != null ? new File(session.micAudioPath) : null;
        File spkWav = session.speakerAudioPath != null ? new File(session.speakerAudioPath) : null;

        if (micWav != null && micWav.exists() && micWav.length() > 44) {
            String micText = useWhisper
                    ? transcribeViaWhisper(micWav, whisperUrl, whisperKey, whisperModel)
                    : transcribeViaWindowsOfflineStt(micWav);
            if (!micText.isBlank()) {
                lines.addAll(splitIntoLines("Me (Mic)", micText));
            }
        }

        if (spkWav != null && spkWav.exists() && spkWav.length() > 44) {
            String spkText = useWhisper
                    ? transcribeViaWhisper(spkWav, whisperUrl, whisperKey, whisperModel)
                    : transcribeViaWindowsOfflineStt(spkWav);
            if (!spkText.isBlank()) {
                lines.addAll(splitIntoLines("Speakers / Remote", spkText));
            }
        }

        if (lines.isEmpty()) {
            String backend = useWhisper ? "Whisper (" + whisperUrl + ")" : "Windows Offline STT";
            lines.add(new TranscriptLine("System", "00:00",
                    "No speech recognized via " + backend + ". Audio files are saved — you can configure a Whisper URL in Settings and click Re-Transcribe."));
        }
        return lines;
    }

    private List<TranscriptLine> splitIntoLines(String speaker, String fullText) {
        List<TranscriptLine> out = new ArrayList<>();
        String[] parts = fullText.trim().split("(?<=[.!?])\\s+|\\r?\\n");
        int sec = 0;
        for (String p : parts) {
            String clean = p.trim();
            if (clean.isBlank()) continue;
            String ts = String.format(Locale.ROOT, "%02d:%02d", sec / 60, sec % 60);
            out.add(new TranscriptLine(speaker, ts, clean));
            sec += 6;
        }
        return out;
    }

    private String transcribeViaWhisper(File wavFile, String endpointUrl, String apiKey, String model) {
        try {
            String boundary = "----NadiaWhisper" + UUID.randomUUID().toString().replace("-", "");
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            writeFormField(baos, boundary, "model", model);
            writeFileField(baos, boundary, "file", wavFile.getName(), "audio/wav", Files.readAllBytes(wavFile.toPath()));
            baos.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));

            HttpRequest.Builder req = HttpRequest.newBuilder()
                    .uri(URI.create(endpointUrl))
                    .timeout(Duration.ofMinutes(3))
                    .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(baos.toByteArray()));
            if (!apiKey.isBlank()) {
                req.header("Authorization", "Bearer " + apiKey);
            }
            HttpResponse<String> resp = httpClient.send(req.build(), HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() >= 200 && resp.statusCode() < 300) {
                String body = resp.body();
                if (body != null && body.trim().startsWith("{")) {
                    JsonNode root = mapper.readTree(body);
                    if (root.has("text")) {
                        return root.get("text").asText("").trim();
                    }
                }
                return body != null ? body.trim() : "";
            }
            logger.warn("[MeetingTranscription] Whisper returned HTTP {}: {}", resp.statusCode(), resp.body());
        } catch (Exception ex) {
            logger.warn("[MeetingTranscription] Whisper transcription failed, falling back to Windows Offline STT: {}", ex.getMessage());
            return transcribeViaWindowsOfflineStt(wavFile);
        }
        return "";
    }

    private String transcribeViaWindowsOfflineStt(File wavFile) {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (!os.contains("win") || wavFile == null || !wavFile.exists()) {
            return "";
        }
        String escapedPath = wavFile.getAbsolutePath().replace("'", "''");
        String ps = "Add-Type -AssemblyName System.Speech; "
                + "$rec = New-Object System.Speech.Recognition.SpeechRecognitionEngine; "
                + "$rec.LoadGrammar((New-Object System.Speech.Recognition.DictationGrammar)); "
                + "$rec.SetInputToWaveFile('" + escapedPath + "'); "
                + "$out = @(); "
                + "while ($true) { $r = $rec.Recognize(); if ($null -eq $r) { break }; $out += $r.Text }; "
                + "Write-Output ($out -join '. ')";

        Process proc = null;
        try {
            proc = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-Command", ps)
                    .redirectErrorStream(true)
                    .start();
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (!line.startsWith("Add-Type") && !line.contains("Exception") && !line.contains("At line:")) {
                        if (!sb.isEmpty()) sb.append(' ');
                        sb.append(line.trim());
                    }
                }
            }
            proc.waitFor(45, TimeUnit.SECONDS);
            return sb.toString().trim();
        } catch (Exception ex) {
            logger.debug("[MeetingTranscription] Windows Offline STT failed: {}", ex.getMessage());
            return "";
        } finally {
            if (proc != null && proc.isAlive()) proc.destroyForcibly();
        }
    }

    private static void writeFormField(ByteArrayOutputStream out, String boundary, String name, String value) throws Exception {
        out.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
        out.write(("Content-Disposition: form-data; name=\"" + name + "\"\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        out.write((value + "\r\n").getBytes(StandardCharsets.UTF_8));
    }

    private static void writeFileField(ByteArrayOutputStream out, String boundary, String fieldName,
                                       String fileName, String contentType, byte[] data) throws Exception {
        out.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
        out.write(("Content-Disposition: form-data; name=\"" + fieldName + "\"; filename=\"" + fileName + "\"\r\n").getBytes(StandardCharsets.UTF_8));
        out.write(("Content-Type: " + contentType + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        out.write(data);
        out.write("\r\n".getBytes(StandardCharsets.UTF_8));
    }
}
