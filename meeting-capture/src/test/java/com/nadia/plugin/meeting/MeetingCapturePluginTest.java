package com.nadia.plugin.meeting;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginChatTurn;
import com.nadia.plugin.meeting.capture.DualAudioCaptureEngine;
import com.nadia.plugin.meeting.capture.ScreenCaptureManager;
import com.nadia.plugin.meeting.model.MeetingSession;
import com.nadia.plugin.meeting.service.MeetingAnalysisService;
import com.nadia.plugin.meeting.storage.MeetingStorageRepository;
import com.nadia.plugin.meeting.tool.MeetingCaptureTool;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests for the {@code meeting-capture} PF4J plugin.
 */
public class MeetingCapturePluginTest {

    @Test
    public void testStorageRepositoryCrudAndSearch(@TempDir Path tempDir) {
        MeetingStorageRepository repo = new MeetingStorageRepository(tempDir);
        MeetingSession s = repo.createSession("Q4 Architecture Review", "Display 2 — 2560x1440");
        s.durationSeconds = 185;
        s.transcript.add(new MeetingSession.TranscriptLine("Me (Mic)", "00:05", "Action: ship the meeting capture plugin."));
        s.summaryMarkdown = "Reviewed Q4 architecture and approved plugin rollout.";
        repo.saveSession(s);

        MeetingSession reloaded = repo.loadSession(s.id);
        assertNotNull(reloaded);
        assertEquals("Q4 Architecture Review", reloaded.title);
        assertEquals(185, reloaded.durationSeconds);
        assertEquals(1, reloaded.transcript.size());
        assertTrue(repo.getSessionDir(s.id).resolve("report.md").toFile().exists());

        List<MeetingSession> hits = repo.searchSessions("plugin rollout");
        assertEquals(1, hits.size());
        assertEquals(s.id, hits.get(0).id);

        assertTrue(repo.deleteSession(s.id));
        assertNull(repo.loadSession(s.id));
    }

    @Test
    public void testDualAudioPcmMixingAndWavCreation(@TempDir Path tempDir) {
        byte[] trackA = new byte[320];
        byte[] trackB = new byte[320];
        for (int i = 0; i < 320; i += 2) {
            short a = 20000;
            short b = 20000; // sum = 40000 -> must clamp cleanly to 32767
            trackA[i] = (byte) (a & 0xFF);
            trackA[i + 1] = (byte) ((a >> 8) & 0xFF);
            trackB[i] = (byte) (b & 0xFF);
            trackB[i + 1] = (byte) ((b >> 8) & 0xFF);
        }
        byte[] mixed = DualAudioCaptureEngine.mixPcm16(trackA, trackB);
        short firstSample = (short) ((mixed[1] << 8) | (mixed[0] & 0xFF));
        assertEquals(Short.MAX_VALUE, firstSample, "PCM mixer must clamp overflow cleanly");

        File micWav = tempDir.resolve("mic.wav").toFile();
        File spkWav = tempDir.resolve("speakers.wav").toFile();
        File outWav = tempDir.resolve("meeting-mixed.wav").toFile();
        DualAudioCaptureEngine.writePcmToWav(trackA, micWav);
        DualAudioCaptureEngine.writePcmToWav(trackB, spkWav);
        assertTrue(DualAudioCaptureEngine.mixWavFiles(micWav, spkWav, outWav));
        assertTrue(outWav.exists() && outWav.length() > 320);
    }

    @Test
    public void testMonitorEnumerationAndAnalysisService(@TempDir Path tempDir) {
        ScreenCaptureManager mgr = new ScreenCaptureManager();
        List<ScreenCaptureManager.MonitorInfo> monitors = mgr.listMonitors();
        assertFalse(monitors.isEmpty());
        assertTrue(monitors.get(0).width() > 0 && monitors.get(0).height() > 0);

        NadiaPluginContext ctx = mock(NadiaPluginContext.class);
        when(ctx.getPluginDataDir(anyString())).thenReturn(tempDir);
        when(ctx.submitChatQuery(anyString(), anyString(), anyList(), isNull(), isNull()))
                .thenReturn(List.of(new PluginChatTurn("Nadia",
                        "## Executive Summary\nAligned on rollout.\n\n## Action Items (with Owners)\n- Action: Jeff will test multi-monitor snap.")));

        MeetingCaptureRuntime.getInstance().initialize(ctx);
        MeetingSession s = MeetingCaptureRuntime.getInstance().getStorage().createSession("Sync", monitors.get(0).label());
        s.transcript.add(new MeetingSession.TranscriptLine("Me (Mic)", "00:01", "Action: Jeff will test multi-monitor snap."));
        MeetingCaptureRuntime.getInstance().getStorage().saveSession(s);

        MeetingAnalysisService analysisService = new MeetingAnalysisService();
        MeetingAnalysisService.AnalysisResult res = analysisService.summarizeAndAnalyze(s, ctx);
        assertTrue(res.analysisMarkdown().contains("Executive Summary"));
        assertFalse(res.actionItems().isEmpty());

        MeetingCaptureTool tool = new MeetingCaptureTool();
        assertTrue(tool.listCapturedMeetings().contains("Sync"));
        assertTrue(tool.searchMeetingTranscripts("multi-monitor").contains(s.id));
    }
}
