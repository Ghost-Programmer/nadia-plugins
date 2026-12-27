package com.nadia.plugin.meeting.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * Persistent DTO representing a captured meeting session, its dual-channel audio recordings,
 * captured slide keyframes, speaker-attributed transcript, and AI summary/analysis.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class MeetingSession {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TranscriptLine(String speaker, String timestamp, String text) {}

    public String id;
    public String title;
    public String startedAtIso;
    public String endedAtIso;
    public long durationSeconds;
    public String monitorLabel;
    public String micAudioPath;
    public String speakerAudioPath;
    public String mixedAudioPath;
    public List<String> slidePaths = new ArrayList<>();
    public List<TranscriptLine> transcript = new ArrayList<>();
    public String summaryMarkdown = "";
    public String analysisMarkdown = "";
    public List<String> actionItems = new ArrayList<>();

    public String fullTranscriptText() {
        if (transcript == null || transcript.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (TranscriptLine line : transcript) {
            if (!sb.isEmpty()) sb.append("\n");
            sb.append("[").append(line.timestamp() != null ? line.timestamp() : "00:00").append("] ")
                    .append(line.speaker() != null ? line.speaker() : "Speaker")
                    .append(": ").append(line.text() != null ? line.text() : "");
        }
        return sb.toString();
    }
}
