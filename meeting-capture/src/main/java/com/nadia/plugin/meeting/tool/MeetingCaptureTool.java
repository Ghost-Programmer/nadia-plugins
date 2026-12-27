package com.nadia.plugin.meeting.tool;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nadia.app.annotation.NadiaTool;
import com.nadia.app.annotation.NadiaToolParam;
import com.nadia.app.plugin.api.NadiaToolExtension;
import com.nadia.plugin.meeting.MeetingCaptureRuntime;
import com.nadia.plugin.meeting.model.MeetingSession;
import org.pf4j.Extension;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * PF4J {@link NadiaToolExtension} enabling Nadia and Staff Specialists to search and inspect
 * captured meetings, transcripts, summaries, and action items.
 */
@Extension
public class MeetingCaptureTool implements NadiaToolExtension {

    private final ObjectMapper mapper = new ObjectMapper();

    @NadiaTool(name = "listCapturedMeetings", description = "Lists archived meetings captured by the Meeting Capture plugin with titles, durations, slide counts, and summaries.")
    public String listCapturedMeetings() {
        List<MeetingSession> sessions = MeetingCaptureRuntime.getInstance().getStorage().listAllSessions();
        List<Map<String, Object>> out = new ArrayList<>();
        for (MeetingSession s : sessions) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", s.id);
            m.put("title", s.title);
            m.put("startedAt", s.startedAtIso);
            m.put("durationSeconds", s.durationSeconds);
            m.put("slides", s.slidePaths != null ? s.slidePaths.size() : 0);
            m.put("summary", s.summaryMarkdown);
            out.add(m);
        }
        try {
            return mapper.writeValueAsString(out);
        } catch (Exception e) {
            return "[]";
        }
    }

    @NadiaTool(name = "getMeetingDetails", description = "Retrieves the full transcript, executive summary, action items, and analysis for a specific captured meeting ID.")
    public String getMeetingDetails(
            @NadiaToolParam(description = "Meeting session ID (from listCapturedMeetings)") String sessionId) {
        MeetingSession s = MeetingCaptureRuntime.getInstance().getStorage().loadSession(sessionId);
        if (s == null) {
            return "{\"status\":\"NOT_FOUND\",\"sessionId\":\"" + sessionId + "\"}";
        }
        try {
            return mapper.writeValueAsString(s);
        } catch (Exception e) {
            return "{\"status\":\"ERROR\",\"message\":\"" + e.getMessage() + "\"}";
        }
    }

    @NadiaTool(name = "searchMeetingTranscripts", description = "Searches across all captured meeting transcripts, summaries, and AI analyses for a keyword or topic.")
    public String searchMeetingTranscripts(
            @NadiaToolParam(description = "Keyword or topic to search across captured meetings") String query) {
        List<MeetingSession> hits = MeetingCaptureRuntime.getInstance().getStorage().searchSessions(query);
        List<Map<String, Object>> out = new ArrayList<>();
        for (MeetingSession s : hits) {
            out.add(Map.of(
                    "id", s.id,
                    "title", s.title,
                    "startedAt", s.startedAtIso != null ? s.startedAtIso : "",
                    "summary", s.summaryMarkdown != null ? s.summaryMarkdown : "",
                    "actionItems", s.actionItems != null ? s.actionItems : List.of()));
        }
        try {
            return mapper.writeValueAsString(out);
        } catch (Exception e) {
            return "[]";
        }
    }
}
