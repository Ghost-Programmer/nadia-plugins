package com.nadia.plugin.slackintegration;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code slack-integration} plugin into {@code ~/.nadia/help/slack-integration/}.
 */
@Extension
public class SlackIntegrationHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Slack Integration";
    }

    @Override
    public String getHelpSummary() {
        return "Slack Socket Mode Bot, Automated System Alerting, Markdown-to-mrkdwn Converter, Agent Notification Tools, and Settings Tab PF4J plugin for Nadia.";
    }

    @Override
    public String getHelpCategory() {
        return "Messaging & Omnichannel";
    }
}
