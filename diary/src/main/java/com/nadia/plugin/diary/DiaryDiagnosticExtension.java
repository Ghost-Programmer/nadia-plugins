package com.nadia.plugin.diary;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import org.pf4j.Extension;

import java.util.List;

/**
 * PF4J {@link NadiaDiagnosticExtension} verifying Diary plugin configuration and voice preference settings.
 */
@Extension
public class DiaryDiagnosticExtension implements NadiaDiagnosticExtension {

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(PluginDiagnosticProbe.of(
                "configuration",
                "Diary: Configuration & Voice Settings",
                PluginDiagnosticCategory.PLUGINS,
                "Verifies Diary plugin context binding and voice-enabled configuration property.",
                this::probeConfiguration
        ));
    }

    private PluginDiagnosticResult probeConfiguration(NadiaPluginContext context) {
        if (context == null) {
            return PluginDiagnosticResult.warning("Plugin context not bound.");
        }
        String voiceRaw = context.getProperty(DiaryPlugin.PROP_VOICE_ENABLED, "true").trim();
        boolean validBool = "true".equalsIgnoreCase(voiceRaw) || "false".equalsIgnoreCase(voiceRaw) || voiceRaw.isEmpty();
        String details = DiaryPlugin.PROP_VOICE_ENABLED + " = " + (voiceRaw.isEmpty() ? "true (default)" : voiceRaw);

        if (!validBool) {
            return PluginDiagnosticResult.warning(
                    "Unrecognized boolean value for " + DiaryPlugin.PROP_VOICE_ENABLED + ": " + voiceRaw,
                    details + "\nSet to 'true' or 'false' in Settings -> Properties.");
        }
        return PluginDiagnosticResult.passed("Diary plugin configuration valid", details);
    }
}
