# Database Query

External relational database connection manager (PostgreSQL, MySQL, MariaDB, SQLite, H2), schema introspection, SQL query tool with safety guardrails, and Settings tab PF4J plugin for Nadia.

![Database Query Overview](images/overview.png)

## 1. What This Plugin Does

- **Plugin ID**: `database-query`
- **Category**: Operations & Monitoring
- **Core Purpose**: External relational database connection manager (PostgreSQL, MySQL, MariaDB, SQLite, H2), schema introspection, SQL query tool with safety guardrails, and Settings tab PF4J plugin for Nadia.
- **Diagnostics Probe**: Registers health checks in **System → Diagnostics** to verify connectivity and credentials.

## 2. Using With AI & Example Chat Prompts

Ask any authorized **Staff Persona** in a **Chat** session to work with **Database Query**. Nadia can summarize its data, trigger actions, or combine its output with Kanban tasks, Executive Briefs, and other plugins.

### Example Chat Prompts

- *"List the configured database connections and show the tables in my primary schema."*
- *"Run a read-only SQL query to count records created in the last 24 hours and format the result as a Markdown table."*

## 3. How to Use All Provided Interfaces

### Workspace UI View

- **Open the View**: Click **View → Database Query** in the top menu bar to open the plugin's dockable workspace tab.
- **Docking & Layout**: Drag the tab header to split side-by-side with Chat, World Map, or other panels; close the tab anytime and reopen from **View**.

## 4. Events & Cron Jobs

This plugin runs **on-demand** when invoked from the UI, an AI Chat session, a Skill, or a custom Cron Job. It does not register standalone Staff Events or background Cron Jobs of its own.

## 5. Step-by-Step Instructions

1. **Enable the Plugin**: Go to **File → Settings → Plugins** and verify `database-query` is enabled.
2. **Run Diagnostics**: Open **System → Diagnostics** and click **Run All** to verify the plugin's health probe passes.
3. **Use the UI**: Open **View → Database Query** to explore live data, run actions, and manage settings visually.
4. **Automate (Optional)**: Combine this plugin's AI tools with a recurring schedule in **System → Scheduled Jobs** or a reactive rule in **File → Settings → Staff Events**.
