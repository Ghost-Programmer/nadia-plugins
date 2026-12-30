# Personal Assistant

Executive Personal Assistant dashboard, Gmail IMAP IDLE push listener, Google Drive sync, and Calendar alarm scheduler PF4J plugin for Nadia.

![Personal Assistant Overview](images/overview.png)

## 1. What This Plugin Does

- **Plugin ID**: `personal-assistant`
- **Category**: Productivity & Content
- **Core Purpose**: Executive Personal Assistant dashboard, Gmail IMAP IDLE push listener, Google Drive sync, and Calendar alarm scheduler PF4J plugin for Nadia.
- **Health Diagnostics**: Registers automated health probes in **System → Diagnostics** to verify configuration and runtime connectivity.

## 2. How to Use All Interfaces

Access this plugin through **View** (for UI dockables), **File → Settings** (for configuration), and **Chat** (for AI-assisted workflows).

## 3. Events & Cron Jobs

This plugin operates **on-demand** when invoked by the user, a Staff Persona, or an external Skill/Workflow. It does not register standalone Staff Events or background Cron Jobs of its own.

## 4. Step-by-Step Instructions

1. **Enable the Plugin**: Open **File → Settings → Plugins** and ensure `personal-assistant` is installed and enabled.
2. **Verify Configuration**: Open **System → Diagnostics** and run the plugin's health probe (if available) to confirm readiness.
3. **Use in Workflows**: Interact with **Personal Assistant** via the workspace UI or Chat.
4. **Optional Automation**: Pair this plugin's tools with a custom Staff Event Trigger (**File → Settings → Staff Events**) or Cron Job (**System → Scheduled Jobs**) to automate recurring checks.
