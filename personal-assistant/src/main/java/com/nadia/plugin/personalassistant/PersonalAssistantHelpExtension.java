package com.nadia.plugin.personalassistant;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code personal-assistant} plugin into {@code ~/.nadia/help/personal-assistant/}.
 */
@Extension
public class PersonalAssistantHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Personal Assistant";
    }

    @Override
    public String getHelpSummary() {
        return "Executive Personal Assistant dashboard, Gmail IMAP IDLE push listener, Google Drive sync, and Calendar alarm scheduler PF4J plugin for Nadia.";
    }

    @Override
    public String getHelpCategory() {
        return "Productivity & Content";
    }
}
