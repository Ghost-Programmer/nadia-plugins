# Agent Development Guidelines: Nadia Plugins (`nadia-plugins`)

This document defines mandatory standards for agents and developers building, maintaining, and localizing PF4J plugins in the `nadia-plugins` multi-module repository.

---

## 1. Mandatory Internationalization (i18n) & Plugin Language Files

All plugins that expose user-facing UI elements (BentoFX dockable titles, Settings tabs, labels, buttons, prompts, tooltips, dialogs, or status text) **MUST** be localized and use plugin-scoped language files:

1. **Always Resolve UI Text via `NadiaPluginContext.translate(...)`**:
   - Never hardcode English-only strings in `NadiaUiExtension` dockable titles, Settings tabs, or JavaFX views.
   - Use `context.translate("plugin.<id>.<key>", args...)` with a safe fallback helper when `context` is `null` or a key is unresolved:
     ```java
     private static String tr(NadiaPluginContext ctx, String key, String fallback, Object... args) {
         if (ctx == null) return fallback;
         String resolved = ctx.translate(key, args);
         return (resolved == null || resolved.equals(key)) ? fallback : resolved;
     }
     ```
2. **Bundle Plugin-Scoped `i18n/messages_*.properties` Files in Every UI Plugin**:
   - Place UTF-8 (no BOM) translation files under `src/main/resources/i18n/` inside each UI plugin module:
     - `src/main/resources/i18n/messages_en_US.properties` *(required English US baseline)*
     - `src/main/resources/i18n/messages_en_GB.properties` *(English UK)*
     - `src/main/resources/i18n/messages_es.properties` *(Spanish)*
     - `src/main/resources/i18n/messages_de.properties` *(German)*
     - `src/main/resources/i18n/messages_fr.properties` *(French)*
   - Namespace all plugin keys with `plugin.<short-plugin-name>.*` (e.g., `plugin.map.*`, `plugin.bambu.*`, `plugin.db.*`, `plugin.wp.*`, `plugin.hue.*`, `plugin.camera.*`, `plugin.network.*`, `plugin.pa.*`) to avoid collisions with core Nadia keys.
   - `NadiaPluginService` automatically discovers and loads these `i18n/messages_*.properties` files from every started plugin's classloader into `I18n.registerPluginTranslations(...)` and unloads them when the plugin stops—no extra `NadiaLanguageExtension` boilerplate is required for feature/UI plugins.
3. **Keep All 5 Core Language Pack Plugins in 100% Key Parity**:
   - Whenever any core Nadia UI key is added, renamed, or removed in `nadia/src/main/resources/i18n/messages_en_US.properties`, update **all 5** language pack plugins in the same change set:
     - `lang-en-us/src/main/resources/i18n/messages_en_US.properties`
     - `lang-en-gb/src/main/resources/i18n/messages_en_GB.properties`
     - `lang-es/src/main/resources/i18n/messages_es.properties`
     - `lang-de/src/main/resources/i18n/messages_de.properties`
     - `lang-fr/src/main/resources/i18n/messages_fr.properties`
   - Ensure zero missing or orphaned keys across all 5 bundles, and preserve apostrophe-safe indexed placeholders (`{0}`, `{1}`, ...).
4. **Rebuild & Install Updated Plugins**:
   - After modifying plugin code or `i18n/*.properties` files, run `./gradlew :<plugin>:test :<plugin>:installPlugin` so updated JARs are tested and installed into `~/.nadia/plugins/`.

---

## 2. Code Quality, Javadoc & Inline Comment Standards

Every agent and developer modifying Java source files in `nadia-plugins` (across all plugin modules under `<plugin>/src/main/java`) **MUST** maintain complete, accurate documentation:

1. **Mandatory Class/Type-Level Javadoc**: Every class, interface, enum, annotation, and record must have comprehensive Javadoc explaining its responsibility, lifecycle, key state invariants, and threading model (e.g., JavaFX Application Thread vs. virtual threads / background services / PF4J extension lifecycle).
2. **Mandatory Property & Field-Level Javadoc**: Every field, constant, enum constant, and record component must have concise, meaningful Javadoc (`/** ... */`, or `@param` tags on record headers) explaining what the property represents, its units/constraints, and any default or nullability guarantees.
3. **Mandatory Constructor & Method-Level Javadoc**: Every constructor and method (public, protected, package-private, and private helpers) must include clear Javadoc describing its behavior along with accurate `@param`, `@return`, and `@throws` tags.
4. **Mandatory Explanatory Inline Comments**: Non-trivial logic, branching conditions, regex/parsing rules, concurrency/locking boundaries, guardrail enforcement points, network/HTTP retry or auth logic, and algorithm steps must include concise inline comments (`// ...`) explaining *why* the code operates the way it does.
5. **Continuous Maintenance Rule**: Whenever you add, modify, or refactor any class, field, constructor, method, or control flow, you **MUST** add or update its Javadoc and inline comments in the same change set so documentation never drifts from implementation.

---

## 3. Mandatory Architecture (`ARCHITECTURE.md`), ADR, README & Staff Synchronization Rules

To keep system and plugin documentation accurate and auditable as `nadia-plugins` evolves, every agent and developer making code changes **MUST** follow these rules:

1. **Always Update Plugin & Host Architecture Docs (`README.md` and `nadia/ARCHITECTURE.md`)**:
   - Whenever you add a new plugin module, `@NadiaTool`, `NadiaUiExtension`, `NadiaBackgroundServiceExtension`, `NadiaDiagnosticExtension`, or change a plugin's configuration properties (`nadia.prop.*`), update the plugin's `README.md` (and root `nadia-plugins/README.md`) as well as [`nadia/ARCHITECTURE.md`](file:///c:/Users/jeff/Source/nadia/ARCHITECTURE.md) in the same change set so they remain authoritative.
2. **Always Create or Update Architecture Decision Records (`nadia/doc/adr/`)**:
   - For every significant architectural decision, new plugin subsystem, security/guardrail policy, concurrency pattern, or breaking behavior change, create a new sequentially numbered ADR file at `nadia/doc/adr/NNNN-<kebab-case-title>.md` (following the existing `Status` / `Context` / `Decision` / `Consequences` template).
   - When an existing decision is amended, superseded, or expanded, update the relevant ADR (or add a new ADR referencing and superseding the prior one).
3. **Synchronize `STAFF.md` Tool Lists**:
   - Whenever `@NadiaTool` names are added, renamed, or removed in any plugin, update the affected `tools: [...]` frontmatter in both `nadia-staff/staff/<StaffName>/STAFF.md` and `~/.nadia/staff/<StaffName>/STAFF.md` so `ToolPolicyGuard` runtime allowlists remain accurate.

---

## 4. General Plugin Engineering Standards

1. **Pure-Java Language Extensions**: `lang-*` plugins implementing `NadiaLanguageExtension` must remain pure Java (no JavaFX dependencies) so they load cleanly in headless test/CLI modes.
2. **UTF-8 Properties Loading**: Always load `.properties` files using `NadiaLanguageExtension.loadUtf8Properties(...)` (never raw `Properties.load(InputStream)`, which defaults to ISO-8859-1).
3. **Diagnostics Probes**: Include a `NadiaDiagnosticExtension` health probe when adding or updating plugins so runtime readiness and credentials are verifiable from Nadia's Diagnostics view.

---

## 5. Mandatory UI Styling & Theme Consistency Standards

Every plugin UI component (`NadiaUiExtension` dockables, Settings tabs, Smart Home & Devices Hub cards, side panel sections, and dialogs) **MUST** match Nadia's unified theme system (`nadia/src/main/resources/style.css`) — never leave default JavaFX Modena white inputs, unstyled lists/tables, grey dividers, or illegible labels:

1. **Theme Variables & Cards**:
   - Use Nadia CSS variables (`-window-bg`, `-window-border`, `-input-bg`, `-input-border`, `-title-color`, `-text-color`, `-text-muted`, `-accent-color`, `-btn-bg`) on all containers, `ScrollPane`s (`-fx-background-color: -window-bg; -fx-background: -window-bg;`), labels, and checkboxes.
   - Organize Settings tab controls into bordered cards (`-fx-background-color: -window-bg; -fx-border-color: -window-border; -fx-border-radius: 8px; -fx-background-radius: 8px; -fx-padding: 14px;`) inside a `settings-tab-content` root.
2. **Inputs, Lists, Tables, Tabs & Buttons**:
   - Apply `settings-input` to all `TextField`, `PasswordField`, and editable `ComboBox.getEditor()` controls; apply `settings-choice-box` to all `ComboBox`/`ChoiceBox` controls.
   - Apply `settings-list-view` (and `staff-config-profile-list` where appropriate) to `ListView` controls, `settings-table-view` to `TableView` controls, and `wave5-tab-pane` to any nested `TabPane`.
   - Use consistent button accents: primary (`-accent-color` with `#ffffff` text), secondary (`-window-border` with `-text-color`), destructive/delete (`rgba(239, 68, 68, 0.2)` with `#f87171` text), and start/positive (`rgba(16, 185, 129, 0.22)` with `#6ee7b7` text).
3. **Dialogs & Icons**:
   - Always configure modal dialogs via `FxUi.configureDialog(...)` so they inherit Nadia's active theme stylesheet.
   - Use clean single-codepoint Unicode icons on tabs, cards, and buttons; avoid multi-codepoint ZWJ emoji sequences that render inconsistently in JavaFX on Windows.

---

## 6. Mandatory System Export & Import Synchronization Rules

Every agent and developer building or modifying plugins in `nadia-plugins` **MUST** keep the companion [`system-export`](./system-export) and [`system-import`](./system-import) plugins accurate and up to date:

1. **Store Persistent Plugin State in Canonical Locations**:
   - Always store plugin configuration in `nadia.prop.*` (`~/.nadia/nadia.properties`) and plugin data inside `context.getPluginDataDir(pluginId)` (`~/.nadia/plugins/data/<pluginId>`), so `system-export` and `system-import` automatically include them without special-case hacks.
   - If a plugin introduces a new top-level configuration file or directory under `~/.nadia`, update `SystemExportService` and `SystemImportService` in the same change set.
2. **Maintain Manifest Schema & Checksum Parity**:
   - Any change to `SystemExportManifest` or the archive layout in `system-export` MUST be mirrored immediately in `system-import` (`SystemImportModels` & `SystemImportService`), preserving SHA-256 verification, Zip-Slip protection, and the mandatory **Action Inbox** HITL approval gate.
3. **Keep Command-Palette Progress Dialog & Tests Updated**:
   - When adding or reordering export/import stages, update the localized step lists across all 5 language files (`en_US`, `en_GB`, `es`, `de`, `fr`) in both plugins and verify `./gradlew :system-export:test :system-import:test` passes.
