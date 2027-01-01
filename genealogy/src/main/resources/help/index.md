# Genealogy Plugin

![Genealogy Overview](images/overview.png)

## 1. What This Plugin Does

The **Genealogy** plugin adds full GEDCOM (`.ged` / `.gedcom`) family tree visualization, editing, and AI-assisted lineage research to Nadia:

- **Interactive 3-Pane Genealogy View (`🌳 Genealogy`)**: Browse a searchable people directory, explore a zoomable/pannable family tree canvas with person cards and parent-child connectors, and inspect or edit every detail of the selected individual.
- **Bundled Genealogist Staff Persona**: Moves the specialist **Genealogist** staff member directly into this plugin with native access to all GEDCOM tools and historical research skills.
- **Bundled GEDCOM Skills**: Provides **`ReadGedcomSkill`** (`read-gedcom`) and **`WriteGedcomSkill`** (`write-gedcom`) so Nadia and the Genealogist can read, edit, and write standards-compliant UTF-8 GEDCOM 5.5.1 files while keeping the UI synchronized.
- **Project Files Integration**: Double-click any `.ged` or `.gedcom` file in Project Files to open it directly in the Genealogy workspace, or create new `.ged` files from the Project Files menu.

---

## 2. Using the Genealogy Interface

Open the view from **View → 🌳 Genealogy** or by opening any `.ged` file.

### Top Toolbar
- **📂 Open .ged**: Load any GEDCOM 5.5 / 5.5.1 / 7.0 file from disk. Automatically creates (or opens) a Nadia **Project** named after the GEDCOM file.
- **⭐ Make Default**: Copies the currently loaded `.ged` file into the matching project folder under `~/.nadia/session/projects/<filename>/` and sets it as the default GEDCOM file automatically loaded whenever the Genealogy view opens.
- **✨ New Tree**: Start a blank family tree.
- **💾 Save / Save As...**: Write the current tree to disk as UTF-8 GEDCOM 5.5.1.
- **➕ Add Person**: Open a dialog to add a new individual to the tree.
- **📄 Reports**: Build a **Descendant Report** (Register-style generation hierarchy) or **Ancestor Report** (Ahnentafel-numbered pedigree) starting from the currently selected person, saved directly into the project's `reports/` folder and opened automatically.
- **🔍 Analyze Tree**: Triggers a full **Genealogist** audit checking date/timeline anomalies (e.g., death before birth), missing records, disconnected individuals & branches, malformed/inconsistent place names, and potential duplicates, with prioritized improvement suggestions saved as a Markdown report under the project and opened automatically.
- **🧠 Add to RAG**: Ingests the entire GEDCOM dataset (tree overview, every individual with full parent/grandparent/sibling/spouse/child/grandchild links, and every family unit) into Nadia's RAG vector database with live progress counts.
- **− / 100% / +**: Zoom the family tree canvas (you can also hold **Ctrl + Mouse Wheel** or drag to pan).

### Left Panel — People Directory
- Lists every individual in the GEDCOM file sorted **`Last Name, First Name`**.
- Displays each person's **birth–death years** and **📍 birthplace**.
- Type in the **Filter** box to narrow by surname, given name, year, birthplace, or ID (`@I1@`).
- **Click any person** in the list to automatically locate them in the tree, pan/center the canvas on their card, select them, and open all of their details on the right.

### Center View — Interactive Family Tree
- Displays every person as a color-coded card (blue for Male, rose for Female, violet for Non-binary/X, slate for Unknown) showing full name, lifespan, and birthplace.
- Draws orthogonal connector lines linking spouses together and connecting parents to their children across generations.
- Click any card to select that person and inspect/edit their details.

### Right Panel — Person Details & Editor
- Shows **all** recorded information for the selected person:
  - **Identity**: Given Name, Surname, Suffix, Title, Sex.
  - **Vital Events**: Birth, Death, and Burial dates and places.
  - **Family & Relationships**: Clickable buttons for every Parent, Spouse (with marriage date/place), and Child, plus **+ Add Parent**, **+ Add Spouse**, and **+ Add Child** (create a new person or link an existing one).
  - **Events & Facts**: View, remove, or add `OCCU`, `RESI`, `EDUC`, `CENS`, `BAPM`, `MILT`, `EMIG`, `IMMI`, `EVEN`, and more.
  - **Notes & Sources**: View, remove, or add biographical notes and source citations.
- Click **💾 Save Person Details** after editing identity or vital fields to update the tree immediately. All changes are automatically saved back to the open `.ged` file.

### Chatting Directly with the Genealogist
- Open **Chat → 💬 Chat With → 🌳 Genealogist** from the main menu bar to open a bottom-panel chat session that defaults directly to the **Genealogist** staff persona. Any edits the Genealogist makes via tools immediately refresh the tree and auto-save back to the `.ged` file.

---

## 3. Using Genealogy with AI & Chat Examples

Switch to the **Genealogist** staff persona (or ask Nadia directly) to work with GEDCOM files conversationally:

- *"Read `family-tree.ged` and list everyone born in Ohio before 1900."*
- *"Show me all details, parents, children, and sources for `@I4@`."*
- *"Create a new GEDCOM file `smith-lineage.ged` with John Smith (born 1875 in Boston, MA) and Mary Allen (born 1878), link them as spouses married in 1898, and add their son Robert Smith (born 1900)."*
- *"Add a 1920 US Census fact and a carpenter occupation to `@I1@`, then save the GEDCOM file."*

---

## 4. Events & Scheduled Cron Jobs

This plugin does not register any background cron jobs or staff event triggers. All GEDCOM reads, edits, and saves occur interactively on user or AI tool request.

---

## 5. Step-by-Step Quickstart

1. Open **View → 🌳 Genealogy**.
2. Click **📂 Open .ged** and select an existing GEDCOM file (or click **➕ Add Person** to start a new tree).
3. Use the **Left Panel** filter to find an ancestor by surname, birth year, or birthplace, then click their row to center the tree on their card.
4. Inspect their full record in the **Right Panel**, add a parent/spouse/child or a new census/occupation fact, and click **💾 Save** in the top toolbar to write the updated `.ged` file.
