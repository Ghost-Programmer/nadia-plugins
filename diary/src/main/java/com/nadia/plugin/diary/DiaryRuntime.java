package com.nadia.plugin.diary;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.plugin.diary.storage.DiaryStorageRepository;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Singleton runtime coordinator for the {@code diary} PF4J plugin.
 *
 * <p>Holds the active {@link NadiaPluginContext}, the per-user {@link DiaryStorageRepository},
 * and lightweight change listeners so the JavaFX Diary view refreshes immediately when AI tools
 * or background tasks update a diary entry.</p>
 */
public final class DiaryRuntime {

    /** BentoFX dockable identifier for the Diary workspace window. */
    public static final String DOCKABLE_ID = "plugin-diary";

    /** Target staff persona name for Therapist conversations. */
    public static final String THERAPIST_STAFF_NAME = "Therapist";

    /** Singleton runtime instance shared across plugin extensions. */
    private static final DiaryRuntime INSTANCE = new DiaryRuntime();

    /** Active host plugin context (may be {@code null} in isolated unit tests). */
    private volatile NadiaPluginContext context;

    /** Per-user diary storage repository. */
    private volatile DiaryStorageRepository storage;

    /** Listeners notified whenever a diary entry is saved or appended. */
    private final List<Runnable> changeListeners = new CopyOnWriteArrayList<>();

    /** Private constructor enforcing singleton access. */
    private DiaryRuntime() {
    }

    /**
     * Returns the singleton {@link DiaryRuntime} instance.
     *
     * @return shared {@code DiaryRuntime}
     */
    public static DiaryRuntime getInstance() {
        return INSTANCE;
    }

    /**
     * Initializes the runtime with the host {@link NadiaPluginContext} and resolves the plugin's
     * persistent data directory ({@code ~/.nadia/plugins/data/diary}).
     *
     * @param pluginContext host plugin context (may be {@code null} in standalone tests)
     */
    public synchronized void initialize(NadiaPluginContext pluginContext) {
        this.context = pluginContext;
        Path dataDir = pluginContext != null
                ? pluginContext.getPluginDataDir(DiaryPlugin.PLUGIN_ID)
                : Path.of(System.getProperty("user.home"), ".nadia", "plugins", "data", DiaryPlugin.PLUGIN_ID);
        this.storage = new DiaryStorageRepository(dataDir);
    }

    /**
     * Initializes the runtime against a custom storage directory (primarily for isolated unit tests).
     *
     * @param pluginContext optional mock or test {@link NadiaPluginContext}
     * @param customDataDir temporary directory for test diary storage
     */
    public synchronized void initializeForTest(NadiaPluginContext pluginContext, Path customDataDir) {
        this.context = pluginContext;
        this.storage = new DiaryStorageRepository(customDataDir);
    }

    /**
     * Shuts down runtime listeners when the plugin stops.
     */
    public synchronized void shutdown() {
        changeListeners.clear();
    }

    /**
     * Returns the bound {@link NadiaPluginContext}, or {@code null} if not initialized with a host.
     *
     * @return host plugin context
     */
    public NadiaPluginContext getContext() {
        return context;
    }

    /**
     * Returns the per-user {@link DiaryStorageRepository}, lazily initializing a default directory
     * if accessed before {@link #initialize(NadiaPluginContext)}.
     *
     * @return active {@link DiaryStorageRepository}
     */
    public DiaryStorageRepository getStorage() {
        if (storage == null) {
            initialize(context);
        }
        return storage;
    }

    /**
     * Resolves the currently active Nadia user ID, falling back to {@code "default-user"}.
     *
     * @return active user ID
     */
    public String getCurrentUserId() {
        NadiaPluginContext ctx = this.context;
        if (ctx == null) {
            return "default-user";
        }
        String id = ctx.getCurrentUserId();
        return (id != null && !id.isBlank()) ? id : "default-user";
    }

    /**
     * Resolves the currently active Nadia user display name, falling back to {@code "Default User"}.
     *
     * @return active user display name
     */
    public String getCurrentUserName() {
        NadiaPluginContext ctx = this.context;
        if (ctx == null) {
            return "Default User";
        }
        String name = ctx.getCurrentUserName();
        return (name != null && !name.isBlank()) ? name : "Default User";
    }

    /**
     * Builds the deterministic orchestrator chat session identifier for a user's Therapist
     * conversation on a specific date so multi-turn memory persists across messages on that day.
     *
     * @param userId owning user identifier
     * @param date   normalized {@code YYYY-MM-DD} calendar date
     * @return session identifier string
     */
    public static String buildTherapistSessionId(String userId, String date) {
        return "diary-therapist-" + DiaryStorageRepository.sanitizeUserId(userId) + "-" + date;
    }

    /**
     * Registers a listener notified whenever a diary entry is modified.
     *
     * @param listener callback to invoke on diary changes
     * @return {@link AutoCloseable} handle that removes the listener when closed
     */
    public AutoCloseable addChangeListener(Runnable listener) {
        if (listener == null) {
            return () -> {};
        }
        changeListeners.add(listener);
        return () -> changeListeners.remove(listener);
    }

    /**
     * Notifies all registered diary change listeners.
     */
    public void notifyChanged() {
        for (Runnable listener : changeListeners) {
            try {
                listener.run();
            } catch (Exception ignored) {
                // Keep listener dispatch resilient
            }
        }
    }
}
