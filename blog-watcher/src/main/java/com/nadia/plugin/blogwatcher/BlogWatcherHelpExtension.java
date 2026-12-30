package com.nadia.plugin.blogwatcher;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code blog-watcher} plugin into {@code ~/.nadia/help/blog-watcher/}.
 */
@Extension
public class BlogWatcherHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Blog Watcher";
    }

    @Override
    public String getHelpSummary() {
        return "RSS/Atom and WordPress JSON blog feed auto-discovery, change tracking, AI summarization, and brief archiving PF4J plugin for Nadia.";
    }

    @Override
    public String getHelpCategory() {
        return "Productivity & Content";
    }
}
