# Bambu Printer

Bambu Lab 3D Printer Hub (MQTT telemetry, AMS, TLS chamber camera, 1-minute vision inspection, HMS fault analysis, and monitor UI) PF4J plugin for Nadia.

![Bambu Printer Overview](images/overview.png)

## 1. What This Plugin Does

- **Plugin ID**: `bambu-printer`
- **Category**: Smart Home & Hardware
- **Core Purpose**: Bambu Lab 3D Printer Hub (MQTT telemetry, AMS, TLS chamber camera, 1-minute vision inspection, HMS fault analysis, and monitor UI) PF4J plugin for Nadia.
- **Health Diagnostics**: Registers automated health probes in **System → Diagnostics** to verify configuration and runtime connectivity.

## 2. How to Use All Interfaces

Access this plugin through **View** (for UI dockables), **File → Settings** (for configuration), and **Chat** (for AI-assisted workflows).

## 3. Events & Cron Jobs

### Background Scheduled Tasks

- **bambu-print-inspection**: Runs automatically in the background while the plugin is enabled.

## 4. Step-by-Step Instructions

1. **Enable the Plugin**: Open **File → Settings → Plugins** and ensure `bambu-printer` is installed and enabled.
2. **Verify Configuration**: Open **System → Diagnostics** and run the plugin's health probe (if available) to confirm readiness.
3. **Use in Workflows**: Interact with **Bambu Printer** via the workspace UI or Chat.
4. **Review Automation**: Inspect active triggers under **File → Settings → Staff Events** and recurring schedules under **System → Scheduled Jobs**.
