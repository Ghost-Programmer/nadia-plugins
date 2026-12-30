# System Export

Full Nadia System Export plugin: packages System Settings, configuration files, relational database, plugins, skills, and staff into a verified archive with a Command-Palette-style progress dialog.

![System Export Overview](images/overview.png)

## 1. What This Plugin Does

- **Plugin ID**: `system-export`
- **Category**: System & Utilities
- **Core Purpose**: Full Nadia System Export plugin: packages System Settings, configuration files, relational database, plugins, skills, and staff into a verified archive with a Command-Palette-style progress dialog.
- **Health Diagnostics**: Registers automated health probes in **System → Diagnostics** to verify configuration and runtime connectivity.

## 2. How to Use All Interfaces

Access this plugin through **View** (for UI dockables), **File → Settings** (for configuration), and **Chat** (for AI-assisted workflows).

## 3. Events & Cron Jobs

This plugin operates **on-demand** when invoked by the user, a Staff Persona, or an external Skill/Workflow. It does not register standalone Staff Events or background Cron Jobs of its own.

## 4. Step-by-Step Instructions

1. **Enable the Plugin**: Open **File → Settings → Plugins** and ensure `system-export` is installed and enabled.
2. **Verify Configuration**: Open **System → Diagnostics** and run the plugin's health probe (if available) to confirm readiness.
3. **Use in Workflows**: Interact with **System Export** via the workspace UI or Chat.
4. **Optional Automation**: Pair this plugin's tools with a custom Staff Event Trigger (**File → Settings → Staff Events**) or Cron Job (**System → Scheduled Jobs**) to automate recurring checks.
