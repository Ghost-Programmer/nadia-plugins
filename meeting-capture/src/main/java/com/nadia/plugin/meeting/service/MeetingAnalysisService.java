package com.nadia.plugin.meeting.service;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginChatTurn;
import com.nadia.plugin.meeting.model.MeetingSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * AI Meeting Summarization &amp; Deep Analysis service powered by Nadia's cognitive orchestrator
 * ({@link NadiaPluginContext#submitChatQuery}).
 */
public class MeetingAnalysisService {

    private static final Logger logger = LoggerFactory.getLogger(MeetingAnalysisService.class);

    public record AnalysisResult(String summaryMarkdown, String analysisMarkdown, List<String> actionItems) {}

    /**
     * Generates an executive summary, key decisions, action items, risks, and topic breakdown
     * from a meeting's transcript and up to 4 captured slide keyframes.
     */
    public AnalysisResult summarizeAndAnalyze(MeetingSession session, NadiaPluginContext context) {
        if (session == null) {
            return new AnalysisResult("", "", List.of());
        }
        String transcript = session.fullTranscriptText();
        List<String> heuristicActions = extractActionItems(transcript);

        if (context != null && !transcript.isBlank()) {
            try {
                List<File> attachedSlides = new ArrayList<>();
                if (session.slidePaths != null) {
                    for (String p : session.slidePaths) {
                        File f = new File(p);
                        if (f.exists() && attachedSlides.size() < 4) {
                            attachedSlides.add(f);
                        }
                    }
                }
                String prompt = buildAnalysisPrompt(session, transcript, attachedSlides.size());
                List<PluginChatTurn> turns = context.submitChatQuery(
                        "meeting-analysis-" + session.id, prompt, attachedSlides, null, null);
                if (turns != null && !turns.isEmpty()) {
                    String reply = turns.get(turns.size() - 1).text();
                    if (reply != null && !reply.isBlank()) {
                        List<String> parsedActions = extractActionItems(reply);
                        if (parsedActions.isEmpty()) parsedActions = heuristicActions;
                        String summary = extractFirstSection(reply);
                        return new AnalysisResult(summary, reply, parsedActions);
                    }
                }
            } catch (Exception ex) {
                logger.warn("[MeetingAnalysis] Orchestrator analysis unavailable, using local fallback: {}", ex.getMessage());
            }
        }

        // Deterministic local fallback when LLM is offline or transcript is minimal
        String fallbackSummary = "Captured **" + session.title + "** (" + session.durationSeconds + "s, "
                + (session.slidePaths != null ? session.slidePaths.size() : 0) + " slide snapshot(s), "
                + (session.transcript != null ? session.transcript.size() : 0) + " transcript segment(s)).";
        StringBuilder fallbackAnalysis = new StringBuilder();
        fallbackAnalysis.append("### Executive Summary\n").append(fallbackSummary).append("\n\n");
        fallbackAnalysis.append("### Extracted Action Items\n");
        if (heuristicActions.isEmpty()) {
            fallbackAnalysis.append("- No explicit action items detected automatically.\n");
        } else {
            for (String a : heuristicActions) {
                fallbackAnalysis.append("- ").append(a).append("\n");
            }
        }
        return new AnalysisResult(fallbackSummary, fallbackAnalysis.toString(), heuristicActions);
    }

    public static String buildAnalysisPrompt(MeetingSession session, String transcript, int slideCount) {
        return "Analyze the following captured meeting and produce a structured Markdown report with these exact sections:\n"
                + "## Executive Summary\n"
                + "## Key Decisions\n"
                + "## Action Items (with Owners)\n"
                + "## Risks, Blockers & Open Questions\n"
                + "## Topic & Sentiment Analysis\n\n"
                + "Meeting Title: " + session.title + "\n"
                + "Focused Display: " + session.monitorLabel + "\n"
                + "Duration: " + session.durationSeconds + " seconds\n"
                + "Attached Slide Snapshots: " + slideCount + "\n\n"
                + "### Transcript\n" + transcript;
    }

    public static List<String> extractActionItems(String text) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isBlank()) return out;
        for (String line : text.split("\\r?\\n")) {
            String trimmed = line.trim().replaceFirst("^[-*•]\\s*", "");
            String lower = trimmed.toLowerCase(Locale.ROOT);
            if (trimmed.length() < 8) continue;
            if (lower.startsWith("action:") || lower.startsWith("todo:") || lower.contains("will send")
                    || lower.contains("will update") || lower.contains("need to ") || lower.contains("follow up")
                    || lower.contains("assigned to ") || lower.contains("owner:")) {
                out.add(trimmed);
            }
        }
        return out;
    }

    private static String extractFirstSection(String markdown) {
        int idx = markdown.indexOf("\n## ");
        if (idx > 0) {
            int next = markdown.indexOf("\n## ", idx + 4);
            if (next > idx) {
                return markdown.substring(idx, next).trim();
            }
        }
        return markdown.length() > 420 ? markdown.substring(0, 419) + "…" : markdown;
    }
}
