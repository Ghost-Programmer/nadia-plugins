# Slack Integration

Slack Socket Mode Bot, Automated System Alerting, Markdown-to-mrkdwn Converter, Agent Notification Tools, and Settings Tab PF4J plugin for Nadia.

![Slack Integration Overview](images/overview.png)

## 1. What This Plugin Does

- **Plugin ID**: `slack-integration`
- **Category**: Messaging & Omnichannel
- **Core Purpose**: Slack Socket Mode Bot, Automated System Alerting, Markdown-to-mrkdwn Converter, Agent Notification Tools, and Settings Tab PF4J plugin for Nadia.
- **Omnichannel Bridge**: Connects external messaging channels to N.A.D.I.A.'s Omnichannel Gateway so AI Staff Personas can receive, route, and reply to messages automatically.
- **Diagnostics Probe**: Registers health checks in **System → Diagnostics** to verify connectivity and credentials.

## 2. Using With AI & Example Chat Prompts

When enabled and configured, **Slack Integration** lets AI Staff Personas both **receive** inbound messages through N.A.D.I.A.'s Omnichannel Gateway and **send** outbound replies or alerts using the plugin's agent tools.

### Example Chat Prompts

- *"Send a status update via Slack Integration summarizing today's Executive Brief."*
- *"Check recent inbound messages received from Slack Integration and draft replies for my approval."*
- *"Verify my Slack Integration connection health and report any delivery errors."*

## 3. How to Use All Provided Interfaces

### Workspace UI View

- **Open the View**: Click **View → Slack Integration** in the top menu bar to open the plugin's dockable workspace tab.
- **Available UI Tabs / Sections**: 💬.
- **Docking & Layout**: Drag the tab header to split side-by-side with Chat, World Map, or other panels; close the tab anytime and reopen from **View**.

### Settings UI

- **File → Settings → Plugins**: Configure credentials and toggle the plugin on or off.

## 4. Events & Cron Jobs

### Background Service Listeners

- Runs a managed PF4J background service while enabled to listen for incoming events/messages and keep telemetry synchronized.

## 5. Step-by-Step Instructions

1. **Enable the Plugin**: Go to **File → Settings → Plugins** and verify `slack-integration` is enabled.
2. **Configure Settings**: Open **File → Settings** → **Slack Integration** tab, enter any required API keys, tokens, or endpoints, and click **Save**.
3. **Use the UI**: Open **View → Slack Integration** to explore live data, run actions, and manage settings visually.
4. **Automate (Optional)**: Combine this plugin's AI tools with a recurring schedule in **System → Scheduled Jobs** or a reactive rule in **File → Settings → Staff Events**.
