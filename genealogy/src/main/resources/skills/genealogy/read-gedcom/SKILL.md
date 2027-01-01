---
name: ReadGedcomSkill
description: Read, parse, search, and inspect GEDCOM (.ged / .gedcom) genealogy files using the Genealogy plugin tools and interactive 3-pane family tree view.
category: genealogy
---

# Read GEDCOM File Skill (`ReadGedcomSkill`)

## Purpose

Use this skill whenever the user asks to open, read, summarize, search, or inspect a GEDCOM (`.ged` or `.gedcom`) family tree file. This skill uses the native **Genealogy** plugin tools so the parsed tree is simultaneously loaded into Nadia's interactive 3-pane **Genealogy** view.

## Available Tools

1. **`readGedcomFile(filePath, limit)`**
   - Parses a UTF-8 GEDCOM 5.5 / 5.5.1 / 7.0 file from an absolute or project-relative path.
   - Loads it into the active Genealogy view and returns total individuals, total families, and a directory sorted `Last Name, First Name` with birth/death years and birthplaces.
2. **`searchGedcomPeople(query)`**
   - Filters the active GEDCOM tree by surname, given name, birth/death year, birthplace, or individual ID (`@I1@`).
3. **`getGedcomPersonDetails(personId)`**
   - Returns **all** recorded fields for an individual: identity, birth/death/burial dates and places, parents, spouses, children, custom events/facts (`OCCU`, `RESI`, `CENS`, `MILT`, `EDUC`, `EVEN`, etc.), notes, and source citations.
4. **`openGenealogyView(filePath)`**
   - Opens the specified `.ged` file directly in the interactive Genealogy tree view.

## Standard Procedure

1. **Load the file**: Call `readGedcomFile(filePath: "<path.ged>")` to parse and activate the dataset.
2. **Locate individuals of interest**: If the user mentions a person, surname, year, or birthplace, call `searchGedcomPeople(query: "<term>")`.
3. **Inspect full records**: Call `getGedcomPersonDetails(personId: "@I...@")` for each person the user wants analyzed, and follow parent/spouse/child IDs to trace lineages.
4. **Present findings clearly**: Format names as `Last Name, First Name` (or natural order in narrative prose), cite exact birth/death dates and birthplaces, and note any missing vital dates or source citations.
