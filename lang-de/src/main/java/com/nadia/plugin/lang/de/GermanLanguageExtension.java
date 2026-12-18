package com.nadia.plugin.lang.de;

import com.nadia.app.plugin.api.LanguagePackDescriptor;
import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaLanguageExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import org.pf4j.Extension;

import java.util.List;

/**
 * PF4J {@link NadiaLanguageExtension} and {@link NadiaDiagnosticExtension} providing German
 * ({@code de}) UI and AI localization.
 */
@Extension
public class GermanLanguageExtension implements NadiaLanguageExtension, NadiaDiagnosticExtension {

    private static final String RESOURCE_PATH = "i18n/messages_de.properties";
    private volatile LanguagePackDescriptor cached;

    @Override
    public LanguagePackDescriptor getLanguagePack() {
        LanguagePackDescriptor result = cached;
        if (result == null) {
            synchronized (this) {
                result = cached;
                if (result == null) {
                    result = new LanguagePackDescriptor(
                            "de",
                            "German",
                            "Deutsch",
                            "🇩🇪",
                            NadiaLanguageExtension.loadUtf8Properties(getClass().getClassLoader(), RESOURCE_PATH)
                    );
                    cached = result;
                }
            }
        }
        return result;
    }

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(PluginDiagnosticProbe.of(
                "language_pack",
                "Language Pack: German (de)",
                PluginDiagnosticCategory.PLUGINS,
                "Verifies the bundled German UTF-8 localization bundle loads with translation keys",
                ctx -> {
                    LanguagePackDescriptor pack = getLanguagePack();
                    int keyCount = pack.translations() != null ? pack.translations().size() : 0;
                    if (keyCount > 0) {
                        return PluginDiagnosticResult.passed(
                                "Loaded " + pack.formatSelectorLabel() + " (" + keyCount + " translation keys)",
                                "Resource: " + RESOURCE_PATH + "\nLocale Code: " + pack.localeCode());
                    }
                    return PluginDiagnosticResult.failed(
                            "German language pack loaded with zero translation keys",
                            "Resource: " + RESOURCE_PATH);
                }
        ));
    }
}

