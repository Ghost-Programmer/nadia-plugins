# Web Interface

Browser-accessible Web Chat Interface PF4J plugin for Nadia with multi-session chat, @Staff autocomplete, file attachments, Markdown/Mermaid rendering, RAG ingestion, scheduled cron streaming, and a dedicated System Settings tab.

![Web Interface Overview](images/overview.png)

## 1. What This Plugin Does

- **Plugin ID**: `web-interface`
- **Category**: Messaging & Omnichannel
- **Core Purpose**: Browser-accessible Web Chat Interface PF4J plugin for Nadia with multi-session chat, @Staff autocomplete, file attachments, Markdown/Mermaid rendering, RAG ingestion, scheduled cron streaming, and a dedicated System Settings tab.
- **Health Diagnostics**: Registers automated health probes in **System → Diagnostics** to verify configuration and runtime connectivity.

## 2. How to Use All Interfaces

Access this plugin through **View** (for UI dockables), **File → Settings** (for configuration), and **Chat** (for AI-assisted workflows).

## 3. Events & Cron Jobs

This plugin operates **on-demand** when invoked by the user, a Staff Persona, or an external Skill/Workflow. It does not register standalone Staff Events or background Cron Jobs of its own.

## 4. Step-by-Step Instructions

1. **Enable the Plugin**: Open **File → Settings → Plugins** and ensure `web-interface` is installed and enabled.
2. **Verify Configuration**: Open **System → Diagnostics** and run the plugin's health probe (if available) to confirm readiness.
3. **Use in Workflows**: Interact with **Web Interface** via the workspace UI or Chat.
4. **Optional Automation**: Pair this plugin's tools with a custom Staff Event Trigger (**File → Settings → Staff Events**) or Cron Job (**System → Scheduled Jobs**) to automate recurring checks.
