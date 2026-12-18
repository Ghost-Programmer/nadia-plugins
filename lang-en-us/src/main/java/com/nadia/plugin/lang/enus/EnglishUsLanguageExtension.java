package com.nadia.plugin.lang.enus;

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
 * PF4J {@link NadiaLanguageExtension} and {@link NadiaDiagnosticExtension} providing American English
 * ({@code en-US}) UI and AI localization.
 */
@Extension
public class EnglishUsLanguageExtension implements NadiaLanguageExtension, NadiaDiagnosticExtension {

    private static final String RESOURCE_PATH = "i18n/messages_en_US.properties";
    private volatile LanguagePackDescriptor cached;

    @Override
    public LanguagePackDescriptor getLanguagePack() {
        LanguagePackDescriptor result = cached;
        if (result == null) {
            synchronized (this) {
                result = cached;
                if (result == null) {
                    result = new LanguagePackDescriptor(
                            "en-US",
                            "English (US)",
                            "English (US)",
                            "🇺🇸",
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
                "Language Pack: English (US)",
                PluginDiagnosticCategory.PLUGINS,
                "Verifies the bundled en-US UTF-8 localization bundle loads with translation keys",
                ctx -> {
                    LanguagePackDescriptor pack = getLanguagePack();
                    int keyCount = pack.translations() != null ? pack.translations().size() : 0;
                    if (keyCount > 0) {
                        return PluginDiagnosticResult.passed(
                                "Loaded " + pack.formatSelectorLabel() + " (" + keyCount + " translation keys)",
                                "Resource: " + RESOURCE_PATH + "\nLocale Code: " + pack.localeCode());
                    }
                    return PluginDiagnosticResult.failed(
                            "English (US) language pack loaded with zero translation keys",
                            "Resource: " + RESOURCE_PATH);
                }
        ));
    }
}

