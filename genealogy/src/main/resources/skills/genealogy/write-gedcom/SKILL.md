---
name: WriteGedcomSkill
description: Create, edit, link family relationships, attach facts/notes/sources, and save standards-compliant UTF-8 GEDCOM 5.5.1 (.ged) files via the Genealogy plugin.
category: genealogy
---

# Write GEDCOM File Skill (`WriteGedcomSkill`)

## Purpose

Use this skill whenever the user asks to create a new GEDCOM (`.ged`) file, add people to a family tree, link parents/spouses/children, attach historical facts/events, notes, or sources, or export/save the active genealogy tree to disk.

## Available Tools

1. **`addGedcomPerson(givenName, surname, sex, birthDate, birthPlace, deathDate, deathPlace)`**
   - Creates a new individual (`@I<n>@`) in the active GEDCOM document and refreshes the Genealogy view.
2. **`linkGedcomRelationship(relationshipType, person1Id, person2Id, marriageDate, marriagePlace)`**
   - Links two individuals using `relationshipType: "PARENT_CHILD"` (person1 = parent, person2 = child) or `relationshipType: "SPOUSE"` (with optional marriage date and place).
3. **`addGedcomFactOrNote(personId, kind, tag, value, date, place)`**
   - Appends a structured record to an individual:
     - `kind: "FACT"` with GEDCOM tag (`OCCU`, `RESI`, `EDUC`, `CENS`, `BAPM`, `MILT`, `EMIG`, `IMMI`, `EVEN`, etc.), `value`, `date`, and `place`.
     - `kind: "NOTE"` for biographical or research notes.
     - `kind: "SOURCE"` for source citations.
4. **`writeGedcomFile(filePath, gedcomContent)`**
   - Serializes the active genealogy tree (or parses and writes supplied `gedcomContent`) as a UTF-8 GEDCOM 5.5.1 file (`0 HEAD` ... `0 TRLR`) with full `INDI`, `FAM`, `FAMC`/`FAMS`, `CONT`, `NOTE`, and `SOUR` records.

## Standard Procedure

1. **Ensure the target tree is active**: If modifying an existing file, call `readGedcomFile(filePath)` first so you append to the existing records rather than overwriting them.
2. **Add individuals**: Call `addGedcomPerson(...)` for each new person and note the returned `@I...@` IDs.
3. **Wire family links**: Call `linkGedcomRelationship("SPOUSE", ...)` for couples and `linkGedcomRelationship("PARENT_CHILD", parentId, childId)` for parent-child edges.
4. **Attach evidence**: Use `addGedcomFactOrNote(...)` to record occupations, census appearances, residences, notes, and source citations.
5. **Save to disk**: Call `writeGedcomFile(filePath: "<target.ged>")` and confirm the saved path and record counts to the user.
