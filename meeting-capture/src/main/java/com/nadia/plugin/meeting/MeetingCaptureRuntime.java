package com.nadia.plugin.meeting;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.plugin.meeting.capture.DualAudioCaptureEngine;
import com.nadia.plugin.meeting.capture.ScreenCaptureManager;
import com.nadia.plugin.meeting.service.MeetingAnalysisService;
import com.nadia.plugin.meeting.service.MeetingTranscriptionService;
import com.nadia.plugin.meeting.storage.MeetingStorageRepository;

import java.nio.file.Path;

/**
 * Shared singleton runtime coordinator for the {@code meeting-capture} PF4J plugin.
 */
public final class MeetingCaptureRuntime {

    private static final MeetingCaptureRuntime INSTANCE = new MeetingCaptureRuntime();

    private final ScreenCaptureManager screenManager = new ScreenCaptureManager();
    private final DualAudioCaptureEngine audioEngine = new DualAudioCaptureEngine();
    private final MeetingTranscriptionService transcriptionService = new MeetingTranscriptionService();
    private final MeetingAnalysisService analysisService = new MeetingAnalysisService();

    private volatile NadiaPluginContext context;
    private volatile MeetingStorageRepository storage;

    private MeetingCaptureRuntime() {}

    public static MeetingCaptureRuntime getInstance() {
        return INSTANCE;
    }

    public synchronized void initialize(NadiaPluginContext context) {
        this.context = context;
        Path dataDir = context != null
                ? context.getPluginDataDir(MeetingCapturePlugin.PLUGIN_ID)
                : Path.of(System.getProperty("user.home"), ".nadia", "plugins", "data", MeetingCapturePlugin.PLUGIN_ID);
        this.storage = new MeetingStorageRepository(dataDir);
    }

    public synchronized void shutdown() {
        if (audioEngine.isRecording()) {
            audioEngine.stopCapture();
        }
        this.context = null;
    }

    public NadiaPluginContext getContext() { return context; }
    public ScreenCaptureManager getScreenManager() { return screenManager; }
    public DualAudioCaptureEngine getAudioEngine() { return audioEngine; }
    public MeetingTranscriptionService getTranscriptionService() { return transcriptionService; }
    public MeetingAnalysisService getAnalysisService() { return analysisService; }

    public MeetingStorageRepository getStorage() {
        if (storage == null) {
            initialize(context);
        }
        return storage;
    }
}
