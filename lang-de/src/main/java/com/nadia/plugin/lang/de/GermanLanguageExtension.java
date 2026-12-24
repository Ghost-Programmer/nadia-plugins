package com.nadia.plugin.lang.de;

import com.nadia.app.plugin.api.AbstractLanguagePackExtension;
import org.pf4j.Extension;

/** PF4J language pack extension providing German ({@code de}) UI and AI localization. */
@Extension
public class GermanLanguageExtension extends AbstractLanguagePackExtension {
    public GermanLanguageExtension() {
        super("de", "German", "Deutsch", "🇩🇪", "i18n/messages_de.properties");
    }
}
