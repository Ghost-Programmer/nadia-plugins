package com.nadia.plugin.slack;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import com.nadia.plugin.slack.client.SlackSocketClient;
import com.nadia.plugin.slack.config.SlackConfig;
import com.nadia.plugin.slack.markdown.SlackMarkdownConverter;
import org.pf4j.Extension;

import java.util.List;

/**
 * PF4J {@link NadiaDiagnosticExtension} contributing Slack Socket Mode connectivity, credential
 * configuration, and Markdown-to-mrkdwn converter diagnostics to Nadia.
 */
@Extension
public class SlackDiagnosticExtension implements NadiaDiagnosticExtension {

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(
                PluginDiagnosticProbe.of(
                        "socket_mode",
                        "Slack: Socket Mode & Credentials",
                        PluginDiagnosticCategory.EXTERNAL,
                        "Verifies Slack plugin configuration, Bot/App tokens, and Socket Mode connection state",
                        this::probeSocketMode
                ),
                PluginDiagnosticProbe.of(
                        "markdown_converter",
                        "Slack: Markdown to mrkdwn Converter",
                        PluginDiagnosticCategory.PLUGINS,
                        "Verifies CommonMark AST to Slack mrkdwn rendering pipeline",
                        this::probeMarkdownConverter
                )
        );
    }

    /**
     * Probes Slack configuration, token presence, and live {@link SlackSocketClient} state.
     *
     * @param context host {@link NadiaPluginContext}
     * @return structured diagnostic outcome
     */
    private PluginDiagnosticResult probeSocketMode(NadiaPluginContext context) {
        SlackRuntime runtime = SlackRuntime.getInstance();
        SlackSocketClient client = runtime.getSocketClient();
        SlackConfig config = client != null ? client.getActiveConfig() : SlackConfig.load(context);
        if (config == null) {
            config = SlackConfig.defaults();
        }
        String status = client != null ? client.getConnectionStatus() : "Not initialized";
        String details = "Enabled: " + config.enabled()
                + "\nTokens Configured: " + config.hasSocketModeTokens()
                + "\nConnection Status: " + status
                + "\nAllowed Users: " + config.allowedUsersSet().size();

        if (!config.enabled()) {
            return PluginDiagnosticResult.skipped("Slack integration is disabled in Settings", details);
        }
        if (!config.hasSocketModeTokens()) {
            return PluginDiagnosticResult.warning(
                    "Slack is enabled but Bot/App tokens are missing",
                    details + "\nConfigure " + SlackConfig.PROP_BOT_TOKEN + " and " + SlackConfig.PROP_APP_TOKEN);
        }
        if (client != null && client.isRunning()) {
            return PluginDiagnosticResult.passed("Slack Socket Mode operational (" + status + ")", details);
        }
        return PluginDiagnosticResult.warning("Slack Socket Mode not running (" + status + ")", details);
    }

    /**
     * Verifies that {@link SlackMarkdownConverter} translates standard Markdown into Slack mrkdwn.
     *
     * @param context host {@link NadiaPluginContext}
     * @return passed if conversion succeeds, failed otherwise
     */
    private PluginDiagnosticResult probeMarkdownConverter(NadiaPluginContext context) {
        SlackMarkdownConverter converter = SlackRuntime.getInstance().getMarkdownConverter();
        String output = converter.toSlackMrkdwn("**Status**: _OK_");
        if (output != null && output.contains("*Status*")) {
            return PluginDiagnosticResult.passed("Slack mrkdwn converter operational", "Sample output: " + output.trim());
        }
        return PluginDiagnosticResult.failed("Slack mrkdwn converter returned unexpected output", String.valueOf(output));
    }
}
