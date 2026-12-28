package com.nadia.plugin.telegram;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import org.pf4j.Extension;

import java.util.List;

/**
 * PF4J {@link NadiaDiagnosticExtension} verifying Telegram Bot API token and target Chat ID configuration.
 */
@Extension
public class TelegramDiagnosticExtension implements NadiaDiagnosticExtension {

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(PluginDiagnosticProbe.of(
                "configuration",
                "Telegram: Bot Token & Chat ID Configuration",
                PluginDiagnosticCategory.EXTERNAL,
                "Verifies Telegram bot token and default chat ID configuration.",
                this::probeConfiguration
        ));
    }

    private PluginDiagnosticResult probeConfiguration(NadiaPluginContext context) {
        if (context == null) {
            return PluginDiagnosticResult.warning("Plugin context not bound.");
        }
        String botToken = context.getProperty(TelegramIntegrationPlugin.PROP_BOT_TOKEN, "").trim();
        String chatId = context.getProperty(TelegramIntegrationPlugin.PROP_CHAT_ID, "").trim();

        String details = "Bot Token Configured: " + !botToken.isEmpty()
                + "\nDefault Chat ID Configured: " + !chatId.isEmpty();

        if (botToken.isEmpty() || chatId.isEmpty()) {
            return PluginDiagnosticResult.warning(
                    "Telegram bot configuration incomplete",
                    details + "\nConfigure " + TelegramIntegrationPlugin.PROP_BOT_TOKEN
                            + " and " + TelegramIntegrationPlugin.PROP_CHAT_ID + " in Settings -> Properties.");
        }
        return PluginDiagnosticResult.passed("Telegram bot configuration valid", details);
    }
}
