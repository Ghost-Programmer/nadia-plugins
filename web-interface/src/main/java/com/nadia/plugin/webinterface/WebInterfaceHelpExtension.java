package com.nadia.plugin.webinterface;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code web-interface} plugin into {@code ~/.nadia/help/web-interface/}.
 */
@Extension
public class WebInterfaceHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Web Interface";
    }

    @Override
    public String getHelpSummary() {
        return "Browser-accessible Web Chat Interface PF4J plugin for Nadia with multi-session chat, @Staff autocomplete, file attachments, Markdown/Mermaid rendering, RAG i...";
    }

    @Override
    public String getHelpCategory() {
        return "Messaging & Omnichannel";
    }
}
