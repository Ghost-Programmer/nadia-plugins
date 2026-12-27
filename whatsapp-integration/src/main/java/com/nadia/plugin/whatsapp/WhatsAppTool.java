package com.nadia.plugin.whatsapp;

import com.nadia.app.annotation.NadiaTool;
import com.nadia.app.annotation.NadiaToolParam;
import com.nadia.app.plugin.api.NadiaToolExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaToolExtension} exposing {@code sendWhatsAppMessage} to Nadia agents.
 */
@Extension
public class WhatsAppTool implements NadiaToolExtension {

    private final WhatsAppOmnichannelExtension channel = new WhatsAppOmnichannelExtension();

    @NadiaTool(name = "sendWhatsAppMessage", description = "Sends a WhatsApp message via the configured WhatsApp Bridge/Cloud API plugin.")
    public String sendWhatsAppMessage(
            @NadiaToolParam(description = "Message body to send via WhatsApp") String message,
            @NadiaToolParam(description = "Optional recipient phone number or group ID override", required = false) String recipient) {
        boolean ok = channel.sendOutboundMessage(recipient, message, WhatsAppIntegrationPlugin.currentContext());
        return ok ? "{\"status\":\"OK\",\"channel\":\"whatsapp\"}"
                : "{\"status\":\"ERROR\",\"message\":\"WhatsApp bridge URL or recipient not configured or request failed.\"}";
    }
}
