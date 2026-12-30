# Signal Integration

Signal CLI REST API Omnichannel Messaging PF4J plugin for Nadia.

![Signal Integration Overview](images/overview.png)

## 1. What This Plugin Does

- **Plugin ID**: `signal-integration`
- **Category**: Messaging & Omnichannel
- **Core Purpose**: Signal CLI REST API Omnichannel Messaging PF4J plugin for Nadia.
- **Omnichannel Bridge**: Connects external messaging channels to N.A.D.I.A.'s Omnichannel Gateway so AI Staff Personas can receive, route, and reply to messages automatically.
- **Diagnostics Probe**: Registers health checks in **System → Diagnostics** to verify connectivity and credentials.

## 2. Using With AI & Example Chat Prompts

When enabled and configured, **Signal Integration** lets AI Staff Personas both **receive** inbound messages through N.A.D.I.A.'s Omnichannel Gateway and **send** outbound replies or alerts using the plugin's agent tools.

### Example Chat Prompts

- *"Send a status update via Signal Integration summarizing today's Executive Brief."*
- *"Check recent inbound messages received from Signal Integration and draft replies for my approval."*
- *"Verify my Signal Integration connection health and report any delivery errors."*

## 3. How to Use All Provided Interfaces

### Settings UI

- **File → Settings → Plugins**: Configure credentials and toggle the plugin on or off.

## 4. Events & Cron Jobs

This plugin runs **on-demand** when invoked from the UI, an AI Chat session, a Skill, or a custom Cron Job. It does not register standalone Staff Events or background Cron Jobs of its own.

## 5. Step-by-Step Instructions

1. **Enable the Plugin**: Go to **File → Settings → Plugins** and verify `signal-integration` is enabled.
2. **Configure Settings**: Open **File → Settings** → **Signal Integration** tab, enter any required API keys, tokens, or endpoints, and click **Save**.
3. **Run via AI Chat**: Open a **Chat** tab, pick a Staff Persona, and paste one of the Example Chat Prompts from Section 2.
4. **Automate (Optional)**: Combine this plugin's AI tools with a recurring schedule in **System → Scheduled Jobs** or a reactive rule in **File → Settings → Staff Events**.
