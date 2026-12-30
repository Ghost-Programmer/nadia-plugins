# Webhook Integration

Generic HTTP Webhook Omnichannel Messaging & Notification PF4J plugin for Nadia.

![Webhook Integration Overview](images/overview.png)

## 1. What This Plugin Does

- **Plugin ID**: `webhook-integration`
- **Category**: Messaging & Omnichannel
- **Core Purpose**: Generic HTTP Webhook Omnichannel Messaging & Notification PF4J plugin for Nadia.
- **Omnichannel Messaging**: Bridges external messaging traffic into N.A.D.I.A.'s Omnichannel Gateway so staff personas can receive and respond to messages.
- **Health Diagnostics**: Registers automated health probes in **System → Diagnostics** to verify configuration and runtime connectivity.

## 2. How to Use All Interfaces

### Settings & Configuration Interface

- **File → Settings → Plugins**: Enable/disable the plugin and configure its properties in its Settings tab.

Access this plugin through **View** (for UI dockables), **File → Settings** (for configuration), and **Chat** (for AI-assisted workflows).

## 3. Events & Cron Jobs

This plugin operates **on-demand** when invoked by the user, a Staff Persona, or an external Skill/Workflow. It does not register standalone Staff Events or background Cron Jobs of its own.

## 4. Step-by-Step Instructions

1. **Enable the Plugin**: Open **File → Settings → Plugins** and ensure `webhook-integration` is installed and enabled.
2. **Configure Credentials / Endpoints**: Open **File → Settings** and fill in any required API keys, tokens, or connection URLs for **Webhook Integration**, then click **Save**.
3. **Use in Workflows**: Interact with **Webhook Integration** via the workspace UI or Chat.
4. **Optional Automation**: Pair this plugin's tools with a custom Staff Event Trigger (**File → Settings → Staff Events**) or Cron Job (**System → Scheduled Jobs**) to automate recurring checks.
