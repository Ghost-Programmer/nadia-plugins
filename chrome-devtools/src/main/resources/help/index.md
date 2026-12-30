# Chrome Devtools

Chrome DevTools Protocol (CDP) browser automation, accessibility snapshots, vision screenshots, and web search/scrape PF4J plugin for Nadia.

![Chrome Devtools Overview](images/overview.png)

## 1. What This Plugin Does

- **Plugin ID**: `chrome-devtools`
- **Category**: Productivity & Content
- **Core Purpose**: Chrome DevTools Protocol (CDP) browser automation, accessibility snapshots, vision screenshots, and web search/scrape PF4J plugin for Nadia.
- **Diagnostics Probe**: Registers health checks in **System → Diagnostics** to verify connectivity and credentials.

## 2. Using With AI & Example Chat Prompts

Ask any authorized **Staff Persona** in a **Chat** session to work with **Chrome Devtools**. Nadia can summarize its data, trigger actions, or combine its output with Kanban tasks, Executive Briefs, and other plugins.

### Example Chat Prompts

- *"Inspect the active Chrome tab, capture any console errors, and summarize failed network requests."*
- *"Extract the main text and links from the currently loaded page in Chrome."*

## 3. How to Use All Provided Interfaces

## 4. Events & Cron Jobs

This plugin runs **on-demand** when invoked from the UI, an AI Chat session, a Skill, or a custom Cron Job. It does not register standalone Staff Events or background Cron Jobs of its own.

## 5. Step-by-Step Instructions

1. **Enable the Plugin**: Go to **File → Settings → Plugins** and verify `chrome-devtools` is enabled.
2. **Run Diagnostics**: Open **System → Diagnostics** and click **Run All** to verify the plugin's health probe passes.
3. **Run via AI Chat**: Open a **Chat** tab, pick a Staff Persona, and paste one of the Example Chat Prompts from Section 2.
4. **Automate (Optional)**: Combine this plugin's AI tools with a recurring schedule in **System → Scheduled Jobs** or a reactive rule in **File → Settings → Staff Events**.
