# System Import Plugin (`system-import`)

Validates Nadia System Export archives (`.zip`), enforces **mandatory Human-in-the-Loop approval via Nadia's Action Inbox**, and restores configuration files, System Settings, relational database tables, plugins + plugin data, procedural skills, and specialist staff personas with a Command-Palette-style progress overlay.

## 8-Step Import Pipeline

1. **Validate Archive & SHA-256 Checksums** — Blocks Zip-Slip traversal, checks `manifest.json` schema `1.0`, and verifies every entry's SHA-256 digest.
2. **Action Inbox Approval (Required)** — Submits a HITL approval card to Nadia's Action Inbox and opens the drawer alongside the progress overlay. Nothing is modified until the user clicks **Approve**; clicking **Deny** aborts cleanly.
3. **Restore Configuration Files** — Backs up existing `nadia.properties` to `nadia.properties.pre-import.bak` and restores `config/**` into `~/.nadia/`.
4. **Restore System Settings** — Persists `system-settings.json` into `system_setting`.
5. **Populate Relational Database** — Restores all `database/tables/*.json` tables in FK parent-first order inside a transaction.
6. **Install Plugins & Plugin Data** — Restores `plugins/data/**`, installs plugin archives with their exported enabled/disabled state, and reloads PF4J plugins.
7. **Install Procedural Skills** — Extracts `skills/**` into `~/.nadia/skills/` and reloads `SkillRegistry`.
8. **Install Staff & Reconfigure App** — Extracts `staff/**` into `~/.nadia/staff/`, refreshes `StaffChatClientManager`, and reloads `nadia.properties` & `mcp_config.json`.

## Extensions & Tools

- **UI (`SystemImportUiExtension`)**: BentoFX dockable (`system-import`), Settings tab, and Command Palette (`Ctrl+K`) entry launching the Command-Palette-style progress dialog.
- **Agent Tools (`SystemImportTool`)**: `inspectSystemExportArchive(archivePath)` and `importSystemBackup(archivePath)` (always gated by Action Inbox approval).
- **Diagnostics (`SystemImportDiagnosticExtension`)**: `plugin.system-import.readiness`
