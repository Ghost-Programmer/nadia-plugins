# Wordpress Connector

WordPress REST API site connection profiles, credential validation, Settings tab, and agent tools PF4J plugin for Nadia.

![Wordpress Connector Overview](images/overview.png)

## 1. What This Plugin Does

- **Plugin ID**: `wordpress-connector`
- **Category**: Productivity & Content
- **Core Purpose**: WordPress REST API site connection profiles, credential validation, Settings tab, and agent tools PF4J plugin for Nadia.
- **Diagnostics Probe**: Registers health checks in **System → Diagnostics** to verify connectivity and credentials.

## 2. Using With AI & Example Chat Prompts

Ask any authorized **Staff Persona** in a **Chat** session to work with **Wordpress Connector**. Nadia can summarize its data, trigger actions, or combine its output with Kanban tasks, Executive Briefs, and other plugins.

### Example Chat Prompts

- *"List my recent WordPress drafts and summarize which posts are ready to publish."*
- *"Create a new WordPress draft post from my latest Markdown document."*

## 3. How to Use All Provided Interfaces

### Workspace UI View

- **Open the View**: Click **View → Wordpress Connector** in the top menu bar to open the plugin's dockable workspace tab.
- **Docking & Layout**: Drag the tab header to split side-by-side with Chat, World Map, or other panels; close the tab anytime and reopen from **View**.

## 4. Events & Cron Jobs

This plugin runs **on-demand** when invoked from the UI, an AI Chat session, a Skill, or a custom Cron Job. It does not register standalone Staff Events or background Cron Jobs of its own.

## 5. Step-by-Step Instructions

1. **Enable the Plugin**: Go to **File → Settings → Plugins** and verify `wordpress-connector` is enabled.
2. **Run Diagnostics**: Open **System → Diagnostics** and click **Run All** to verify the plugin's health probe passes.
3. **Use the UI**: Open **View → Wordpress Connector** to explore live data, run actions, and manage settings visually.
4. **Automate (Optional)**: Combine this plugin's AI tools with a recurring schedule in **System → Scheduled Jobs** or a reactive rule in **File → Settings → Staff Events**.
