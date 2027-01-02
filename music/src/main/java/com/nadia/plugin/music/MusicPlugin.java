package com.nadia.plugin.music;

import com.nadia.app.plugin.api.NadiaPlugin;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.plugin.music.service.MusicPlaybackService;
import org.pf4j.PluginWrapper;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * PF4J plugin entrypoint for Nadia's {@code music} plugin.
 *
 * <p>Bundles the {@code Musician} specialist staff persona, ABC Notation composition and playback
 * skills, AI music tools, diagnostics, help documentation, and the interactive {@code Music Studio}
 * dockable workspace with instrument-aware prompt composition and {@code abc2midi} +
 * {@code javax.sound.midi} playback.</p>
 */
public final class MusicPlugin extends NadiaPlugin {

    /** PF4J plugin identifier. */
    public static final String PLUGIN_ID = "music";

    /** Property key for custom {@code abc2midi} executable path. */
    public static final String PROP_ABC2MIDI_PATH = "music.abc2midiPath";

    /** Property key for default General MIDI instrument name. */
    public static final String PROP_DEFAULT_INSTRUMENT = "music.defaultInstrument";

    /** Property key for default composition tempo (BPM). */
    public static final String PROP_DEFAULT_TEMPO = "music.defaultTempo";

    /** Property key for default musical key signature. */
    public static final String PROP_DEFAULT_KEY = "music.defaultKey";

    /** Property key for custom Audiveris OMR executable path. */
    public static final String PROP_AUDIVERIS_PATH = "music.audiverisPath";

    /** Property key for preferred PDF/image sheet import engine ({@code AUTO}, {@code AUDIVERIS}, {@code VISION_LLM}). */
    public static final String PROP_PDF_IMPORT_ENGINE = "music.pdfImportEngine";

    /** Active host plugin context captured at plugin start. */
    private static volatile NadiaPluginContext currentPluginContext;

    /** Shared singleton playback service for UI and AI tools. */
    private static volatile MusicPlaybackService sharedPlaybackService;

    /** Optional listener notified when an AI tool loads or updates the active ABC score. */
    private static volatile Consumer<String> activeScoreListener;

    /** Last active ABC score string shared between AI tools and the Music Studio view. */
    private static volatile String activeAbcScore;

    /**
     * Constructs the Music plugin wrapper.
     *
     * @param wrapper PF4J plugin wrapper
     */
    public MusicPlugin(PluginWrapper wrapper) {
        super(wrapper);
    }

    /**
     * Registers Music plugin configuration properties with Nadia's Settings -&gt; Properties tab.
     */
    @Override
    public void start() {
        super.start();
        currentPluginContext = getPluginContext();
        if (currentPluginContext != null) {
            Map<String, String> props = new LinkedHashMap<>();
            props.put(PROP_ABC2MIDI_PATH, "Optional full path to the abc2midi executable (auto-detected on PATH if blank)");
            props.put(PROP_DEFAULT_INSTRUMENT, "Default General MIDI instrument name used in Music Studio (e.g., Acoustic Grand Piano, Violin)");
            props.put(PROP_DEFAULT_TEMPO, "Default composition tempo in BPM (e.g., 120)");
            props.put(PROP_DEFAULT_KEY, "Default musical key signature (e.g., C, G, D, Am)");
            props.put(PROP_AUDIVERIS_PATH, "Optional full path to the Audiveris CLI executable (auto-detected on PATH / OS install paths if blank)");
            props.put(PROP_PDF_IMPORT_ENGINE, "Preferred sheet music PDF/image import engine: AUTO (Audiveris if installed, else Vision AI), AUDIVERIS, or VISION_LLM");
            currentPluginContext.registerPropertiesWithDescriptions(props, "Plugin: Music");
        }
    }

    /**
     * Stops any active MIDI playback and releases static state on plugin unload.
     */
    @Override
    public void stop() {
        if (sharedPlaybackService != null) {
            sharedPlaybackService.stop();
        }
        activeScoreListener = null;
        sharedPlaybackService = null;
        currentPluginContext = null;
        super.stop();
    }

    /**
     * Returns the current host {@link NadiaPluginContext}.
     *
     * @return active plugin context or {@code null}
     */
    public static NadiaPluginContext getCurrentPluginContext() {
        return currentPluginContext;
    }

    /**
     * Returns or lazily initializes the shared {@link MusicPlaybackService}.
     *
     * @param context optional plugin context
     * @return shared {@link MusicPlaybackService}
     */
    public static synchronized MusicPlaybackService getOrCreatePlaybackService(NadiaPluginContext context) {
        if (context != null) {
            currentPluginContext = context;
        }
        if (sharedPlaybackService == null) {
            sharedPlaybackService = new MusicPlaybackService(currentPluginContext);
        }
        return sharedPlaybackService;
    }

    /**
     * Registers a UI listener notified whenever an AI tool updates the active ABC score.
     *
     * @param listener consumer receiving updated ABC notation, or {@code null} to clear
     */
    public static void setActiveScoreListener(Consumer<String> listener) {
        activeScoreListener = listener;
    }

    /**
     * Updates the shared active ABC score and notifies any open Music Studio view.
     *
     * @param abcNotation updated ABC score text
     */
    public static void updateActiveAbcScore(String abcNotation) {
        activeAbcScore = abcNotation;
        Consumer<String> listener = activeScoreListener;
        if (listener != null && abcNotation != null) {
            listener.accept(abcNotation);
        }
    }

    /**
     * Returns the most recently loaded or generated ABC score, if any.
     *
     * @return active ABC score or {@code null}
     */
    public static String getActiveAbcScore() {
        return activeAbcScore;
    }

    /**
     * Resolves the default directory for saving scores: active Nadia project's {@code music/} folder,
     * falling back to {@code ~/.nadia/plugins/data/music/scores}.
     *
     * @param context optional plugin context
     * @return directory path for saved scores
     */
    public static Path resolveDefaultMusicDir(NadiaPluginContext context) {
        NadiaPluginContext ctx = context != null ? context : currentPluginContext;
        if (ctx != null && ctx.getActiveProjectDir().isPresent()) {
            return ctx.getActiveProjectDir().get().resolve("music");
        }
        if (ctx != null && ctx.getPluginDataDir(PLUGIN_ID) != null) {
            return ctx.getPluginDataDir(PLUGIN_ID).resolve("scores");
        }
        return Path.of(System.getProperty("user.home", "."), ".nadia", "plugins", "data", PLUGIN_ID, "scores");
    }
}
