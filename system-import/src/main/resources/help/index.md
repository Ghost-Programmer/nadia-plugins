# System Import

Full Nadia System Import plugin: validates export archives, enforces mandatory Action Inbox HITL approval, restores configuration, database, plugins, skills, and staff with a Command-Palette-style progress dialog.

![System Import Overview](images/overview.png)

## 1. What This Plugin Does

- **Plugin ID**: `system-import`
- **Category**: System & Utilities
- **Core Purpose**: Full Nadia System Import plugin: validates export archives, enforces mandatory Action Inbox HITL approval, restores configuration, database, plugins, skills, and staff with a Command-Palette-style progress dialog.
- **Diagnostics Probe**: Registers health checks in **System → Diagnostics** to verify connectivity and credentials.

## 2. Using With AI & Example Chat Prompts

Ask any authorized **Staff Persona** in a **Chat** session to work with **System Import**. Nadia can summarize its data, trigger actions, or combine its output with Kanban tasks, Executive Briefs, and other plugins.

### Example Chat Prompts

- *"Validate a Nadia backup archive before importing and list what will be restored."*
- *"Guide me through safely importing staff and settings from an exported bundle."*

## 3. How to Use All Provided Interfaces

### Workspace UI View

- **Open the View**: Click **View → System Import** in the top menu bar to open the plugin's dockable workspace tab.
- **Docking & Layout**: Drag the tab header to split side-by-side with Chat, World Map, or other panels; close the tab anytime and reopen from **View**.

## 4. Events & Cron Jobs

This plugin runs **on-demand** when invoked from the UI, an AI Chat session, a Skill, or a custom Cron Job. It does not register standalone Staff Events or background Cron Jobs of its own.

## 5. Step-by-Step Instructions

1. **Enable the Plugin**: Go to **File → Settings → Plugins** and verify `system-import` is enabled.
2. **Run Diagnostics**: Open **System → Diagnostics** and click **Run All** to verify the plugin's health probe passes.
3. **Use the UI**: Open **View → System Import** to explore live data, run actions, and manage settings visually.
4. **Automate (Optional)**: Combine this plugin's AI tools with a recurring schedule in **System → Scheduled Jobs** or a reactive rule in **File → Settings → Staff Events**.
