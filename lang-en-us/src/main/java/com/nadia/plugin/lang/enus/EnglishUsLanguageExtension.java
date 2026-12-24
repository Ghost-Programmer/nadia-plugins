package com.nadia.plugin.lang.enus;

import com.nadia.app.plugin.api.AbstractLanguagePackExtension;
import org.pf4j.Extension;

/** PF4J language pack extension providing English (US) ({@code en-US}) UI and AI localization. */
@Extension
public class EnglishUsLanguageExtension extends AbstractLanguagePackExtension {
    public EnglishUsLanguageExtension() {
        super("en-US", "English (US)", "English (US)", "🇺🇸", "i18n/messages_en_US.properties");
    }
}
