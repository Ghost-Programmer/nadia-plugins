package com.nadia.plugin.telegramintegration;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code telegram-integration} plugin into {@code ~/.nadia/help/telegram-integration/}.
 */
@Extension
public class TelegramIntegrationHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Telegram Integration";
    }

    @Override
    public String getHelpSummary() {
        return "Telegram Bot Omnichannel Messaging & Notification Tool PF4J plugin for Nadia.";
    }

    @Override
    public String getHelpCategory() {
        return "Messaging & Omnichannel";
    }
}
