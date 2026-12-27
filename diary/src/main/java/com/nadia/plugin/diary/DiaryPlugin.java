package com.nadia.plugin.diary;

import com.nadia.app.plugin.api.NadiaPlugin;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.plugin.diary.service.DiaryVoicePlayer;
import org.pf4j.PluginWrapper;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * PF4J plugin lifecycle entry point for the {@code diary} plugin.
 *
 * <p>Initializes the per-user {@link DiaryRuntime} storage directory, registers persistent
 * diary configuration properties (including Therapist TTS voice playback), and releases
 * runtime listeners and audio playback when the plugin stops.</p>
 */
public class DiaryPlugin extends NadiaPlugin {

    /** Unique PF4J plugin identifier matching the Gradle subproject name. */
    public static final String PLUGIN_ID = "diary";

    /** Persistent Nadia property storing whether Therapist voice readback is enabled (default {@code true}). */
    public static final String PROP_VOICE_ENABLED = "nadia.prop.diary.voice_enabled";

    /**
     * Constructs the {@code DiaryPlugin} with its PF4J {@link PluginWrapper}.
     *
     * @param wrapper PF4J plugin wrapper
     */
    public DiaryPlugin(PluginWrapper wrapper) {
        super(wrapper);
    }

    /**
     * Registers diary configuration properties and initializes {@link DiaryRuntime}.
     *
     * @param context host Nadia plugin context
     */
    @Override
    protected void onStart(NadiaPluginContext context) {
        if (context != null) {
            Map<String, String> props = new LinkedHashMap<>();
            props.put(PROP_VOICE_ENABLED,
                    "Enable automatic Text-to-Speech vocalization of Therapist responses in the Diary (true/false, default: true)");
            context.registerPropertiesWithDescriptions(props, "Plugin: " + PLUGIN_ID);
        }
        DiaryRuntime.getInstance().initialize(context);
    }

    /**
     * Stops any active TTS playback and cleans up {@link DiaryRuntime} listeners on plugin shutdown.
     *
     * @param context host Nadia plugin context
     */
    @Override
    protected void onStop(NadiaPluginContext context) {
        DiaryVoicePlayer.stop();
        if (context != null) {
            context.stopSpeaking();
        }
        DiaryRuntime.getInstance().shutdown();
    }
}
