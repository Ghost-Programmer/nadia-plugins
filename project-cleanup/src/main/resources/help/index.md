# Project Cleanup

Project Files Cleanup plugin: lists Project Files, sorts directories by date last accessed, displays file created/modified/accessed dates, and allows multi-selecting folders and files for safe deletion.

![Project Cleanup Overview](images/overview.png)

## 1. What This Plugin Does

- **Plugin ID**: `project-cleanup`
- **Category**: System & Utilities
- **Core Purpose**: Project Files Cleanup plugin: lists Project Files, sorts directories by date last accessed, displays file created/modified/accessed dates, and allows multi-selecting folders and files for safe deletion.
- **Diagnostics Probe**: Registers health checks in **System → Diagnostics** to verify connectivity and credentials.

## 2. Using With AI & Example Chat Prompts

Ask any authorized **Staff Persona** in a **Chat** session to work with **Project Cleanup**. Nadia can summarize its data, trigger actions, or combine its output with Kanban tasks, Executive Briefs, and other plugins.

### Example Chat Prompts

- *"Scan my workspace for stale temporary files or build artifacts and show what can be safely cleaned."*
- *"Run a dry-run cleanup report before deleting any files."*

## 3. How to Use All Provided Interfaces

### Workspace UI View

- **Open the View**: Click **View → Project Cleanup** in the top menu bar to open the plugin's dockable workspace tab.
- **Docking & Layout**: Drag the tab header to split side-by-side with Chat, World Map, or other panels; close the tab anytime and reopen from **View**.

## 4. Events & Cron Jobs

This plugin runs **on-demand** when invoked from the UI, an AI Chat session, a Skill, or a custom Cron Job. It does not register standalone Staff Events or background Cron Jobs of its own.

## 5. Step-by-Step Instructions

1. **Enable the Plugin**: Go to **File → Settings → Plugins** and verify `project-cleanup` is enabled.
2. **Run Diagnostics**: Open **System → Diagnostics** and click **Run All** to verify the plugin's health probe passes.
3. **Use the UI**: Open **View → Project Cleanup** to explore live data, run actions, and manage settings visually.
4. **Automate (Optional)**: Combine this plugin's AI tools with a recurring schedule in **System → Scheduled Jobs** or a reactive rule in **File → Settings → Staff Events**.
