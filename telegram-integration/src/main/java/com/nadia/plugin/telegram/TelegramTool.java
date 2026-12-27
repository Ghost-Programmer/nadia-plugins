package com.nadia.plugin.telegram;

import com.nadia.app.annotation.NadiaTool;
import com.nadia.app.annotation.NadiaToolParam;
import com.nadia.app.plugin.api.NadiaToolExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaToolExtension} exposing {@code sendTelegramMessage} to Nadia agents.
 */
@Extension
public class TelegramTool implements NadiaToolExtension {

    private final TelegramOmnichannelExtension channel = new TelegramOmnichannelExtension();

    @NadiaTool(name = "sendTelegramMessage", description = "Sends a message to a Telegram chat using the configured Telegram Bot plugin.")
    public String sendTelegramMessage(
            @NadiaToolParam(description = "Message text to send to Telegram") String message,
            @NadiaToolParam(description = "Optional Telegram chat ID override", required = false) String chatId) {
        boolean ok = channel.sendOutboundMessage(chatId, message, TelegramIntegrationPlugin.currentContext());
        return ok ? "{\"status\":\"OK\",\"channel\":\"telegram\"}"
                : "{\"status\":\"ERROR\",\"message\":\"Telegram bot token or chat_id not configured or request failed.\"}";
    }
}
