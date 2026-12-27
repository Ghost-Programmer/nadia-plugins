package com.nadia.plugin.meeting;

import com.nadia.app.plugin.api.NadiaPlugin;
import com.nadia.app.plugin.api.NadiaPluginContext;
import org.pf4j.PluginWrapper;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * PF4J plugin lifecycle entry point for {@code meeting-capture}.
 */
public class MeetingCapturePlugin extends NadiaPlugin {

    public static final String PLUGIN_ID = "meeting-capture";
    public static final String PROP_WHISPER_URL = "nadia.prop.meeting.whisper_url";
    public static final String PROP_WHISPER_API_KEY = "nadia.prop.meeting.whisper_api_key";
    public static final String PROP_WHISPER_MODEL = "nadia.prop.meeting.whisper_model";
    public static final String PROP_FFMPEG_PATH = "nadia.prop.meeting.ffmpeg_path";

    public MeetingCapturePlugin(PluginWrapper wrapper) {
        super(wrapper);
    }

    @Override
    protected void onStart(NadiaPluginContext context) {
        if (context != null) {
            Map<String, String> props = new LinkedHashMap<>();
            props.put(PROP_WHISPER_URL, "Optional Whisper / OpenAI-compatible /v1/audio/transcriptions URL (leave blank to use Windows Offline STT)");
            props.put(PROP_WHISPER_API_KEY, "Optional Bearer API key for the Whisper transcription endpoint");
            props.put(PROP_WHISPER_MODEL, "Whisper model name (default: whisper-1)");
            props.put(PROP_FFMPEG_PATH, "Optional full path to ffmpeg.exe for WASAPI speaker loopback capture");
            context.registerPropertiesWithDescriptions(props, "Plugin: " + PLUGIN_ID);
        }
        MeetingCaptureRuntime.getInstance().initialize(context);
    }

    @Override
    protected void onStop(NadiaPluginContext context) {
        MeetingCaptureRuntime.getInstance().shutdown();
    }
}
