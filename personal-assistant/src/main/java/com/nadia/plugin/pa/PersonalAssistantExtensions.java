package com.nadia.plugin.pa;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaUiExtension;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import com.nadia.plugin.pa.ui.PersonalAssistantWindowView;
import org.pf4j.Extension;

import java.util.List;
import java.util.Optional;

/**
 * PF4J UI and Diagnostic extensions for {@code personal-assistant}.
 */
@Extension
public class PersonalAssistantExtensions implements NadiaUiExtension, NadiaDiagnosticExtension {

    /**
     * Resolves a localized string via {@link NadiaPluginContext#translate(String, Object...)},
     * falling back to {@code fallback} when no context is bound or the key is undefined.
     *
     * @param ctx      optional host plugin context
     * @param key      i18n message key
     * @param fallback default English label when translation is unavailable
     * @return localized string or fallback
     */
    private static String tr(NadiaPluginContext ctx, String key, String fallback) {
        if (ctx == null) return fallback;
        String resolved = ctx.translate(key);
        // NadiaPluginContext.translate returns the raw key when unresolved
        return (resolved == null || resolved.equals(key)) ? fallback : resolved;
    }

    @Override
    public Optional<com.nadia.app.plugin.api.PluginDockableDescriptor> createDockableWindow(NadiaPluginContext context) {
        PersonalAssistantRuntime runtime = PersonalAssistantRuntime.getOrCreate(context);
        return Optional.of(new com.nadia.app.plugin.api.PluginDockableDescriptor(
                PersonalAssistantRuntime.DOCKABLE_ID,
                tr(context, "plugin.pa.title", "👩‍💼 Personal Assistant"),
                "center-right",
                () -> new PersonalAssistantWindowView(runtime.getPersonalAssistantService())));
    }

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(
                PluginDiagnosticProbe.of(
                        "pa_services",
                        "Personal Assistant: Runtime & Google Workspace",
                        PluginDiagnosticCategory.EXTERNAL,
                        "Verifies Personal Assistant dashboard service, Google Drive/Gmail/Calendar runtime readiness",
                        ctx -> {
                            PersonalAssistantRuntime rt = PersonalAssistantRuntime.getOrCreate(ctx);
                            boolean ok = rt.getPersonalAssistantService() != null
                                    && rt.getGoogleDriveService() != null
                                    && rt.getGmailPushListenerService() != null
                                    && rt.getCalendarAlarmSchedulerService() != null;
                            return ok
                                    ? PluginDiagnosticResult.passed("Personal Assistant & Google Workspace services initialized")
                                    : PluginDiagnosticResult.failed("One or more Personal Assistant services failed to initialize");
                        }
                )
        );
    }
}
