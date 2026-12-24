package com.nadia.plugin.lang.es;

import com.nadia.app.plugin.api.AbstractLanguagePackExtension;
import org.pf4j.Extension;

/** PF4J language pack extension providing Spanish ({@code es}) UI and AI localization. */
@Extension
public class SpanishLanguageExtension extends AbstractLanguagePackExtension {
    public SpanishLanguageExtension() {
        super("es", "Spanish", "Español", "🇪🇸", "i18n/messages_es.properties");
    }
}
