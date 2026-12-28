# Project Cleanup Plugin (`project-cleanup`)

Inspects Nadia's Project Files (`~/.nadia/session` or active project directory), sorts directories by **date last accessed**, shows **created**, **modified**, and **last accessed** timestamps for every file, and lets users multi-select folders and files across directories for safe batch deletion.

## Features

- **Direct-Launch Dialog**: Opens a Command-Palette-style modal overlay directly from **Tools → 🧹 Project Cleanup** or **Command Palette (`Ctrl+K`)** — no intermediate view required.
- **Directories Sorted by Last Accessed**: Toggle between *Oldest First* (surfaces stale folders at the top) and *Newest First*, with folder-level checkboxes and recursive size totals.
- **File Timestamps & Multi-Select**: Displays `Created`, `Modified`, `Last Accessed`, and `Size` for every file; selections persist across directories so you can batch-delete folders and files from multiple locations in one action.
- **Safety Containment**: Strictly blocks any deletion target outside the scanned Project Files root and requires inline confirmation before permanently deleting items.

## Extensions & Tools

- **UI (`ProjectCleanupUiExtension`)**: Direct command action (`project-cleanup`) in Tools menu and `Ctrl+K` Command Palette.
- **Agent Tools (`ProjectCleanupTool`)**: `listProjectFilesForCleanup(newestFirst)` and `deleteProjectCleanupItems(relativePathsCsv)`.
- **Diagnostics (`ProjectCleanupDiagnosticExtension`)**: `plugin.project-cleanup.readiness`.
