# Diary Plugin (`diary`)

Per-user daily Markdown diary, live CommonMark preview, ongoing **Therapist** AI Staff conversation mode with verbatim transcript recording, and AI diary inspection tools for Nadia.

## Features

- **Per-User Isolation**: Automatically tracks Nadia's active user profile (`NadiaPluginContext.getCurrentUserId()` / `registerUserChangeListener`) and stores each user's daily logs in isolated directories under `~/.nadia/plugins/data/diary/users/<userId>/<YYYY-MM-DD>.json` (with a human-readable `<YYYY-MM-DD>.md` mirror).
- **Daily Log Markdown Editor & Viewer**:
  - Date picker, previous/next day navigation, `Today` / `Yesterday` shortcuts, and chronological daily entries sidebar.
  - Markdown editor with formatting toolbar (`B`, `I`, `H2`, `List`, `Quote`, `Divider`) and `Write` / `Split` / `Preview` modes using Nadia's `PluginMarkdownRenderer`.
- **Therapist Conversation Mode**:
  - Click **💬 Chat with Therapist** to enter active Conversation Mode for the selected day.
  - Directs every message entered in Conversation Mode exclusively to the `Therapist` AI Staff persona (`explicitStaffName = "Therapist"`).
  - Supports **✨ Prompt Me** so the Therapist can initiate or continue reflection with empathetic, open-ended questions.
  - Records the **entire conversation** (every user message and Therapist response with timestamps) verbatim into the daily diary entry.
  - Displays an always-visible AI Staff disclaimer & crisis hotline banner (`988`, `741741`, `911`).
- **AI Diary Tools (`@NadiaTool`)**:
  - `getDiaryEntry(date, userId)` — reads a user's full daily entry (personal thoughts + complete Therapist transcript).
  - `listDiaryEntries(userId, startDate, endDate, limit)` — lists a user's saved diary dates and summaries.
  - `searchDiaryEntries(query, userId)` — searches across a user's personal notes and recorded Therapist conversations.
  - `getPreviousDayDiaryEntries(date)` — inspects all users' previous-day entries (used by the Therapist nightly safety screening cron job `recurring-therapist-nightly-diary-safety`).
  - `getDiaryConversationHistory(date, userId)` — retrieves the complete recorded conversation transcript for a date.
  - `appendDiaryNote(content, date, userId)` — appends a Markdown reflection/note to a daily entry.
- **5-Language Localization**: Bundled UTF-8 translations for `en_US`, `en_GB`, `es`, `de`, and `fr`.
- **Diagnostics Probe**: Registers `diary_storage` in Nadia's Diagnostics view to verify writable per-user storage and `Therapist` staff availability.

## Building & Installing

```powershell
.\gradlew.bat :diary:test :diary:installPlugin
```
