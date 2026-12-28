# System Export Plugin (`system-export`)

Packages a complete, portable, SHA-256 verified snapshot of a Nadia installation into a single `.zip` archive, accompanied by a Command-Palette-style progress overlay showing real-time progress across all 7 export steps.

## What Is Exported

| Archive Path | Contents |
| :--- | :--- |
| `manifest.json` | Schema version (`1.0`), Nadia/Java/OS metadata, counts, and SHA-256 checksums for every archive entry |
| `system-settings.json` | All rows from Nadia's `system_setting` table |
| `config/**` | `~/.nadia` configuration files (`nadia.properties`, `mcp_config.json`, `mcp_oauth_tokens.json`, `SOUL.md`, `screen_targets.json`, `typography.css`, `backgrounds/**`) |
| `database/db-manifest.json` & `database/tables/*.json` | All relational database tables discovered dynamically via JDBC `DatabaseMetaData`, ordered parent-first by foreign keys, with typed JSON rows |
| `plugins/*.jar`, `plugins/plugins-state.json`, `plugins/data/**` | Installed PF4J plugin archives, enabled/disabled state, and persistent plugin data |
| `skills/**` | All procedural skills under `~/.nadia/skills` |
| `staff/**` | All specialist staff personas and RAG knowledge bases under `~/.nadia/staff` |

## Extensions & Tools

- **UI (`SystemExportUiExtension`)**: BentoFX dockable (`system-export`), Settings tab, and Command Palette (`Ctrl+K`) entry launching the Command-Palette-style progress dialog.
- **Agent Tool (`SystemExportTool`)**: `exportSystemBackup(outputPath)`
- **Diagnostics (`SystemExportDiagnosticExtension`)**: `plugin.system-export.readiness`

## Configuration Properties

- `nadia.prop.system.export.defaultDir` *(optional)* — Custom default directory for saved export archives (defaults to `~/.nadia/exports`).
