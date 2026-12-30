# Bambu Printer

Bambu Lab 3D Printer Hub (MQTT telemetry, AMS, TLS chamber camera, 1-minute vision inspection, HMS fault analysis, and monitor UI) PF4J plugin for Nadia.

![Bambu Printer Overview](images/overview.png)

## 1. What This Plugin Does

- **Plugin ID**: `bambu-printer`
- **Category**: Smart Home & Hardware
- **Core Purpose**: Bambu Lab 3D Printer Hub (MQTT telemetry, AMS, TLS chamber camera, 1-minute vision inspection, HMS fault analysis, and monitor UI) PF4J plugin for Nadia.
- **Smart Home & Devices Hub**: Surfaces live device status and quick-control cards in N.A.D.I.A.'s Devices Hub.
- **Diagnostics Probe**: Registers health checks in **System → Diagnostics** to verify connectivity and credentials.

## 2. Using With AI & Example Chat Prompts

Ask any authorized **Staff Persona** in a **Chat** session to work with **Bambu Printer**. Nadia can summarize its data, trigger actions, or combine its output with Kanban tasks, Executive Briefs, and other plugins.

### Example Chat Prompts

- *"Check the current status, temperatures, and progress of my Bambu 3D printer."*
- *"Inspect the latest print error or AMS filament state and recommend a fix."*

## 3. How to Use All Provided Interfaces

### Workspace UI View

- **Open the View**: Click **View → Bambu Printer** in the top menu bar to open the plugin's dockable workspace tab.
- **Docking & Layout**: Drag the tab header to split side-by-side with Chat, World Map, or other panels; close the tab anytime and reopen from **View**.

### Smart Home & Devices Hub

- Open the **Devices Hub** from the Left Side Panel or **View** menu to see live status cards and one-click controls provided by **Bambu Printer**.

## 4. Events & Cron Jobs

### Background Scheduled Tasks

- **bambu-print-inspection**: Executes periodically in the background while the plugin is enabled.

## 5. Step-by-Step Instructions

1. **Enable the Plugin**: Go to **File → Settings → Plugins** and verify `bambu-printer` is enabled.
2. **Run Diagnostics**: Open **System → Diagnostics** and click **Run All** to verify the plugin's health probe passes.
3. **Use the UI**: Open **View → Bambu Printer** to explore live data, run actions, and manage settings visually.
4. **Automate (Optional)**: Combine this plugin's AI tools with a recurring schedule in **System → Scheduled Jobs** or a reactive rule in **File → Settings → Staff Events**.
