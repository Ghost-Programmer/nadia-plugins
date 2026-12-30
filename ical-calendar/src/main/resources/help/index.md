# ICAL Calendar

Interactive iCalendar (.ics/.ical) file viewer, editor, and AI scheduling tools PF4J plugin for Nadia with Day, Week, Month, and Year views and Project Files integration.

![ICAL Calendar Overview](images/overview.png)

## 1. What This Plugin Does

- **Plugin ID**: `ical-calendar`
- **Category**: Productivity & Content
- **Core Purpose**: Interactive iCalendar (.ics/.ical) file viewer, editor, and AI scheduling tools PF4J plugin for Nadia with Day, Week, Month, and Year views and Project Files integration.

## 2. Using With AI & Example Chat Prompts

Ask any authorized **Staff Persona** in a **Chat** session to work with **ICAL Calendar**. Nadia can summarize its data, trigger actions, or combine its output with Kanban tasks, Executive Briefs, and other plugins.

### Example Chat Prompts

- *"What meetings and events do I have on my calendar for today and tomorrow?"*
- *"Summarize this week's schedule and flag any back-to-back conflicts."*

## 3. How to Use All Provided Interfaces

### Workspace UI View

- **Open the View**: Click **View → 📅 iCal Calendar** (dockable ID `ical-calendar`) or select it from the collapsible Left Side Panel.
- **Docking & Layout**: Drag the tab header to split side-by-side with Chat, World Map, or other panels; close the tab anytime and reopen from **View**.

## 4. Events & Cron Jobs

This plugin runs **on-demand** when invoked from the UI, an AI Chat session, a Skill, or a custom Cron Job. It does not register standalone Staff Events or background Cron Jobs of its own.

## 5. Step-by-Step Instructions

1. **Enable the Plugin**: Go to **File → Settings → Plugins** and verify `ical-calendar` is enabled.
2. **Run Diagnostics**: Open **System → Diagnostics** and click **Run All** to verify the plugin's health probe passes.
3. **Use the UI**: Open **View → 📅 iCal Calendar** to explore live data, run actions, and manage settings visually.
4. **Automate (Optional)**: Combine this plugin's AI tools with a recurring schedule in **System → Scheduled Jobs** or a reactive rule in **File → Settings → Staff Events**.
