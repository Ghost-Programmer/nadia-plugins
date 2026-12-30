# Web Interface

Browser-accessible Web Chat Interface PF4J plugin for Nadia with multi-session chat, @Staff autocomplete, file attachments, Markdown/Mermaid rendering, RAG ingestion, scheduled cron streaming, and a dedicated System Settings tab.

![Web Interface Overview](images/overview.png)

## 1. What This Plugin Does

- **Plugin ID**: `web-interface`
- **Category**: Messaging & Omnichannel
- **Core Purpose**: Browser-accessible Web Chat Interface PF4J plugin for Nadia with multi-session chat, @Staff autocomplete, file attachments, Markdown/Mermaid rendering, RAG ingestion, scheduled cron streaming, and a dedicated System Settings tab.
- **Diagnostics Probe**: Registers health checks in **System → Diagnostics** to verify connectivity and credentials.

## 2. Using With AI & Example Chat Prompts

Ask any authorized **Staff Persona** in a **Chat** session to work with **Web Interface**. Nadia can summarize its data, trigger actions, or combine its output with Kanban tasks, Executive Briefs, and other plugins.

### Example Chat Prompts

- *"Summarize what Web Interface is currently monitoring or configured to do."*
- *"Run a quick status check using Web Interface and report any issues."*

## 3. How to Use All Provided Interfaces

### Workspace UI View

- **Open the View**: Click **View → Web Interface** in the top menu bar to open the plugin's dockable workspace tab.
- **Docking & Layout**: Drag the tab header to split side-by-side with Chat, World Map, or other panels; close the tab anytime and reopen from **View**.

## 4. Events & Cron Jobs

This plugin runs **on-demand** when invoked from the UI, an AI Chat session, a Skill, or a custom Cron Job. It does not register standalone Staff Events or background Cron Jobs of its own.

## 5. Step-by-Step Instructions

1. **Enable the Plugin**: Go to **File → Settings → Plugins** and verify `web-interface` is enabled.
2. **Run Diagnostics**: Open **System → Diagnostics** and click **Run All** to verify the plugin's health probe passes.
3. **Use the UI**: Open **View → Web Interface** to explore live data, run actions, and manage settings visually.
4. **Automate (Optional)**: Combine this plugin's AI tools with a recurring schedule in **System → Scheduled Jobs** or a reactive rule in **File → Settings → Staff Events**.
