package com.nadia.plugin.lang.engb;

import com.nadia.app.plugin.api.AbstractLanguagePackExtension;
import org.pf4j.Extension;

/** PF4J language pack extension providing English (UK) ({@code en-GB}) UI and AI localization. */
@Extension
public class EnglishUkLanguageExtension extends AbstractLanguagePackExtension {
    public EnglishUkLanguageExtension() {
        super("en-GB", "English (UK)", "English (UK)", "🇬🇧", "i18n/messages_en_GB.properties");
    }
}
