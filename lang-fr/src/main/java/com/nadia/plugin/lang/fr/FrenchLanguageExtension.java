package com.nadia.plugin.lang.fr;

import com.nadia.app.plugin.api.AbstractLanguagePackExtension;
import org.pf4j.Extension;

/** PF4J language pack extension providing French ({@code fr}) UI and AI localization. */
@Extension
public class FrenchLanguageExtension extends AbstractLanguagePackExtension {
    public FrenchLanguageExtension() {
        super("fr", "French", "Français", "🇫🇷", "i18n/messages_fr.properties");
    }
}
