# Philips Hue

Philips Hue Smart Lighting discovery, pairing, room/light control, visual alerts, and JavaFX control panel PF4J plugin for Nadia.

![Philips Hue Overview](images/overview.png)

## 1. What This Plugin Does

- **Plugin ID**: `philips-hue`
- **Category**: Smart Home & Hardware
- **Core Purpose**: Philips Hue Smart Lighting discovery, pairing, room/light control, visual alerts, and JavaFX control panel PF4J plugin for Nadia.
- **Smart Home & Devices Hub**: Surfaces live device status and quick-control cards in N.A.D.I.A.'s Devices Hub.
- **Diagnostics Probe**: Registers health checks in **System → Diagnostics** to verify connectivity and credentials.

## 2. Using With AI & Example Chat Prompts

Ask any authorized **Staff Persona** in a **Chat** session to work with **Philips Hue**. Nadia can summarize its data, trigger actions, or combine its output with Kanban tasks, Executive Briefs, and other plugins.

### Example Chat Prompts

- *"List all Philips Hue lights and rooms, and dim the office lights to 40%."*
- *"Turn off all downstairs Hue lights and confirm their new state."*

## 3. How to Use All Provided Interfaces

### Workspace UI View

- **Open the View**: Click **View → Philips Hue** in the top menu bar to open the plugin's dockable workspace tab.
- **Docking & Layout**: Drag the tab header to split side-by-side with Chat, World Map, or other panels; close the tab anytime and reopen from **View**.

### Smart Home & Devices Hub

- Open the **Devices Hub** from the Left Side Panel or **View** menu to see live status cards and one-click controls provided by **Philips Hue**.

## 4. Events & Cron Jobs

This plugin runs **on-demand** when invoked from the UI, an AI Chat session, a Skill, or a custom Cron Job. It does not register standalone Staff Events or background Cron Jobs of its own.

## 5. Step-by-Step Instructions

1. **Enable the Plugin**: Go to **File → Settings → Plugins** and verify `philips-hue` is enabled.
2. **Run Diagnostics**: Open **System → Diagnostics** and click **Run All** to verify the plugin's health probe passes.
3. **Use the UI**: Open **View → Philips Hue** to explore live data, run actions, and manage settings visually.
4. **Automate (Optional)**: Combine this plugin's AI tools with a recurring schedule in **System → Scheduled Jobs** or a reactive rule in **File → Settings → Staff Events**.
