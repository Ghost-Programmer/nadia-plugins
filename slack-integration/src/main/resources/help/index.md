# Slack Integration

Slack Socket Mode Bot, Automated System Alerting, Markdown-to-mrkdwn Converter, Agent Notification Tools, and Settings Tab PF4J plugin for Nadia.

![Slack Integration Overview](images/overview.png)

## 1. What This Plugin Does

- **Plugin ID**: `slack-integration`
- **Category**: Messaging & Omnichannel
- **Core Purpose**: Slack Socket Mode Bot, Automated System Alerting, Markdown-to-mrkdwn Converter, Agent Notification Tools, and Settings Tab PF4J plugin for Nadia.
- **Omnichannel Messaging**: Bridges external messaging traffic into N.A.D.I.A.'s Omnichannel Gateway so staff personas can receive and respond to messages.
- **Health Diagnostics**: Registers automated health probes in **System → Diagnostics** to verify configuration and runtime connectivity.

## 2. How to Use All Interfaces

### Settings & Configuration Interface

- **File → Settings → Plugins**: Enable/disable the plugin and configure its properties in its Settings tab.

Access this plugin through **View** (for UI dockables), **File → Settings** (for configuration), and **Chat** (for AI-assisted workflows).

## 3. Events & Cron Jobs

### Background Service Listeners

- Runs a managed PF4J `NadiaBackgroundServiceExtension` listener while enabled to handle real-time inbound/outbound messages and periodic polling.

## 4. Step-by-Step Instructions

1. **Enable the Plugin**: Open **File → Settings → Plugins** and ensure `slack-integration` is installed and enabled.
2. **Configure Credentials / Endpoints**: Open **File → Settings** and fill in any required API keys, tokens, or connection URLs for **Slack Integration**, then click **Save**.
3. **Use in Workflows**: Interact with **Slack Integration** via the workspace UI or Chat.
4. **Review Automation**: Inspect active triggers under **File → Settings → Staff Events** and recurring schedules under **System → Scheduled Jobs**.
