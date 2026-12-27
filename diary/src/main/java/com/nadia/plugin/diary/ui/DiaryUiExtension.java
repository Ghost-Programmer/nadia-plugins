package com.nadia.plugin.diary.ui;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaUiExtension;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import com.nadia.app.plugin.api.PluginDockableDescriptor;
import com.nadia.plugin.diary.DiaryRuntime;
import com.nadia.plugin.diary.storage.DiaryStorageRepository;
import org.pf4j.Extension;

import java.nio.file.Files;
import java.util.List;
import java.util.Optional;

/**
 * PF4J {@link NadiaUiExtension} and {@link NadiaDiagnosticExtension} contributing the dedicated
 * {@code 📓 Diary} BentoFX dockable workspace window and its storage readiness diagnostic probe.
 */
@Extension
public class DiaryUiExtension implements NadiaUiExtension, NadiaDiagnosticExtension {

    /**
     * Resolves a localized string via {@link NadiaPluginContext#translate(String, Object...)},
     * falling back to {@code fallback} when no context is bound or the key is undefined.
     *
     * @param ctx      optional host plugin context
     * @param key      i18n message key
     * @param fallback default English label when translation is unavailable
     * @param args     optional indexed message format arguments
     * @return localized string or fallback
     */
    static String tr(NadiaPluginContext ctx, String key, String fallback, Object... args) {
        if (ctx == null) {
            return fallback;
        }
        String resolved = ctx.translate(key, args);
        return (resolved == null || resolved.equals(key)) ? fallback : resolved;
    }

    /**
     * Contributes the per-user {@code 📓 Diary} BentoFX dockable window to Nadia's workspace.
     *
     * @param context host {@link NadiaPluginContext}
     * @return optional {@link PluginDockableDescriptor} for the Diary window
     */
    @Override
    public Optional<PluginDockableDescriptor> createDockableWindow(NadiaPluginContext context) {
        return Optional.of(new PluginDockableDescriptor(
                DiaryRuntime.DOCKABLE_ID,
                tr(context, "plugin.diary.title", "📓 Diary"),
                "center-right",
                () -> new DiaryView(context)
        ));
    }

    /**
     * Exposes a diagnostic health probe verifying per-user diary storage initialization and writeability.
     *
     * @param context host {@link NadiaPluginContext}
     * @return list containing the diary storage diagnostic probe
     */
    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(
                PluginDiagnosticProbe.of(
                        "diary_storage",
                        "Diary: Per-User Storage & Therapist Readiness",
                        PluginDiagnosticCategory.PLUGINS,
                        "Verifies per-user diary storage directory is writable and Therapist persona is discoverable",
                        ctx -> {
                            DiaryStorageRepository repo = DiaryRuntime.getInstance().getStorage();
                            boolean dirOk = repo != null && Files.isDirectory(repo.getUsersRootDir())
                                    && Files.isWritable(repo.getUsersRootDir());
                            if (!dirOk) {
                                return PluginDiagnosticResult.failed("Diary storage directory is not writable");
                            }
                            boolean therapistInstalled = ctx != null && ctx.getAvailableStaff().stream()
                                    .anyMatch(s -> DiaryRuntime.THERAPIST_STAFF_NAME.equalsIgnoreCase(s.name()));
                            if (!therapistInstalled) {
                                return PluginDiagnosticResult.warning(
                                        "Diary storage is ready at " + repo.getUsersRootDir()
                                                + ", but Therapist staff persona is not installed yet");
                            }
                            return PluginDiagnosticResult.passed(
                                    "Per-user diary storage ready (" + repo.listAllUserIds().size()
                                            + " user(s)) and Therapist staff persona available");
                        }
                )
        );
    }
}
