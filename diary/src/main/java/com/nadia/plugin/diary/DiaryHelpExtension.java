package com.nadia.plugin.diary;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code diary} plugin into {@code ~/.nadia/help/diary/}.
 */
@Extension
public class DiaryHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Diary";
    }

    @Override
    public String getHelpSummary() {
        return "Per-user daily Markdown diary, live preview, ongoing Therapist AI Staff conversation mode with full transcript recording, and AI diary inspection tools for N...";
    }

    @Override
    public String getHelpCategory() {
        return "Productivity & Content";
    }
}
