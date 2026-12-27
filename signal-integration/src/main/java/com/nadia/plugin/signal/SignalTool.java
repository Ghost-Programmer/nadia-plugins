package com.nadia.plugin.signal;

import com.nadia.app.annotation.NadiaTool;
import com.nadia.app.annotation.NadiaToolParam;
import com.nadia.app.plugin.api.NadiaToolExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaToolExtension} exposing {@code sendSignalMessage} to Nadia agents.
 */
@Extension
public class SignalTool implements NadiaToolExtension {

    private final SignalOmnichannelExtension channel = new SignalOmnichannelExtension();

    @NadiaTool(name = "sendSignalMessage", description = "Sends an encrypted Signal message via the configured signal-cli REST API plugin.")
    public String sendSignalMessage(
            @NadiaToolParam(description = "Message body to send via Signal") String message,
            @NadiaToolParam(description = "Optional recipient phone number override", required = false) String recipient) {
        boolean ok = channel.sendOutboundMessage(recipient, message, SignalIntegrationPlugin.currentContext());
        return ok ? "{\"status\":\"OK\",\"channel\":\"signal\"}"
                : "{\"status\":\"ERROR\",\"message\":\"Signal CLI API URL, sender, or recipient not configured or request failed.\"}";
    }
}
