package com.nadia.plugin.meeting.storage;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.nadia.plugin.meeting.model.MeetingSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Persistent filesystem repository storing captured meeting sessions under
 * {@code ~/.nadia/plugins/data/meeting-capture/sessions/<session-id>/}.
 */
public class MeetingStorageRepository {

    private static final Logger logger = LoggerFactory.getLogger(MeetingStorageRepository.class);
    private static final DateTimeFormatter ID_TS =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneId.systemDefault());

    private final Path sessionsRoot;
    private final ObjectMapper mapper;

    public MeetingStorageRepository(Path pluginDataDir) {
        this.sessionsRoot = pluginDataDir.resolve("sessions");
        this.mapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
        try {
            Files.createDirectories(this.sessionsRoot);
        } catch (IOException ex) {
            logger.warn("[MeetingStorage] Unable to create sessions root: {}", ex.getMessage());
        }
    }

    public Path getSessionsRoot() {
        return sessionsRoot;
    }

    public Path getSessionDir(String sessionId) {
        return sessionsRoot.resolve(sessionId);
    }

    /**
     * Allocates a new session directory and persists the initial {@link MeetingSession} manifest.
     */
    public MeetingSession createSession(String title, String monitorLabel) {
        String id = "mtg-" + ID_TS.format(Instant.now()) + "-" + UUID.randomUUID().toString().substring(0, 4);
        Path dir = getSessionDir(id);
        try {
            Files.createDirectories(dir.resolve("slides"));
        } catch (IOException ex) {
            logger.warn("[MeetingStorage] Failed to create session dir {}: {}", dir, ex.getMessage());
        }
        MeetingSession session = new MeetingSession();
        session.id = id;
        session.title = (title != null && !title.isBlank()) ? title.trim() : "Meeting " + id;
        session.startedAtIso = Instant.now().toString();
        session.monitorLabel = monitorLabel != null ? monitorLabel : "Primary Display";
        session.micAudioPath = dir.resolve("mic.wav").toAbsolutePath().toString();
        session.speakerAudioPath = dir.resolve("speakers.wav").toAbsolutePath().toString();
        session.mixedAudioPath = dir.resolve("meeting-mixed.wav").toAbsolutePath().toString();
        saveSession(session);
        return session;
    }

    public void saveSession(MeetingSession session) {
        if (session == null || session.id == null) return;
        Path dir = getSessionDir(session.id);
        try {
            Files.createDirectories(dir);
            mapper.writeValue(dir.resolve("session.json").toFile(), session);
            writeMarkdownReport(session, dir.resolve("report.md"));
        } catch (IOException ex) {
            logger.warn("[MeetingStorage] Failed to save session {}: {}", session.id, ex.getMessage());
        }
    }

    public MeetingSession loadSession(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) return null;
        Path json = getSessionDir(sessionId).resolve("session.json");
        if (!Files.isRegularFile(json)) return null;
        try {
            return mapper.readValue(json.toFile(), MeetingSession.class);
        } catch (IOException ex) {
            logger.warn("[MeetingStorage] Failed to read session {}: {}", sessionId, ex.getMessage());
            return null;
        }
    }

    public List<MeetingSession> listAllSessions() {
        List<MeetingSession> list = new ArrayList<>();
        if (!Files.isDirectory(sessionsRoot)) return list;
        try (Stream<Path> dirs = Files.list(sessionsRoot)) {
            dirs.filter(Files::isDirectory).forEach(d -> {
                Path json = d.resolve("session.json");
                if (Files.isRegularFile(json)) {
                    try {
                        list.add(mapper.readValue(json.toFile(), MeetingSession.class));
                    } catch (Exception ignored) {}
                }
            });
        } catch (IOException ex) {
            logger.warn("[MeetingStorage] Failed listing sessions: {}", ex.getMessage());
        }
        list.sort(Comparator.comparing((MeetingSession s) -> s.startedAtIso != null ? s.startedAtIso : "").reversed());
        return list;
    }

    public List<MeetingSession> searchSessions(String query) {
        if (query == null || query.isBlank()) return listAllSessions();
        String q = query.trim().toLowerCase(Locale.ROOT);
        List<MeetingSession> matches = new ArrayList<>();
        for (MeetingSession s : listAllSessions()) {
            String hay = ((s.title != null ? s.title : "") + "\n"
                    + s.fullTranscriptText() + "\n"
                    + (s.summaryMarkdown != null ? s.summaryMarkdown : "") + "\n"
                    + (s.analysisMarkdown != null ? s.analysisMarkdown : "")).toLowerCase(Locale.ROOT);
            if (hay.contains(q)) {
                matches.add(s);
            }
        }
        return matches;
    }

    public boolean deleteSession(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) return false;
        Path dir = getSessionDir(sessionId);
        if (!Files.exists(dir)) return false;
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try { Files.deleteIfExists(p); } catch (IOException ignored) {}
            });
            return true;
        } catch (IOException ex) {
            logger.warn("[MeetingStorage] Failed deleting session {}: {}", sessionId, ex.getMessage());
            return false;
        }
    }

    private void writeMarkdownReport(MeetingSession s, Path outFile) throws IOException {
        StringBuilder md = new StringBuilder();
        md.append("# ").append(s.title).append("\n\n");
        md.append("- **Session ID:** `").append(s.id).append("`\n");
        md.append("- **Started:** ").append(s.startedAtIso).append("\n");
        md.append("- **Duration:** ").append(s.durationSeconds).append("s\n");
        md.append("- **Focused Display:** ").append(s.monitorLabel).append("\n");
        md.append("- **Slides Captured:** ").append(s.slidePaths != null ? s.slidePaths.size() : 0).append("\n\n");
        if (s.summaryMarkdown != null && !s.summaryMarkdown.isBlank()) {
            md.append("## Summary\n\n").append(s.summaryMarkdown).append("\n\n");
        }
        if (s.analysisMarkdown != null && !s.analysisMarkdown.isBlank()) {
            md.append("## Analysis\n\n").append(s.analysisMarkdown).append("\n\n");
        }
        if (s.transcript != null && !s.transcript.isEmpty()) {
            md.append("## Transcript\n\n").append(s.fullTranscriptText()).append("\n");
        }
        Files.writeString(outFile, md.toString(), StandardCharsets.UTF_8);
    }
}
