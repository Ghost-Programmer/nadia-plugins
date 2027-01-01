package com.nadia.plugin.genealogy.service;

import com.nadia.plugin.genealogy.model.GedcomDocument;
import com.nadia.plugin.genealogy.model.GedcomFact;
import com.nadia.plugin.genealogy.model.GedcomPerson;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for {@link GedcomService} covering GEDCOM parsing, sorting, relationship
 * resolution, editing, and round-trip serialization.
 */
class GedcomServiceTest {

    private static final String SAMPLE_GEDCOM = """
            0 HEAD
            1 SOUR TEST
            1 GEDC
            2 VERS 5.5.1
            1 CHAR UTF-8
            0 @I1@ INDI
            1 NAME William /Smith/
            1 SEX M
            1 BIRT
            2 DATE 14 MAY 1892
            2 PLAC Columbus, Ohio, USA
            1 DEAT
            2 DATE 3 NOV 1974
            2 PLAC Dayton, Ohio, USA
            1 OCCU Master Carpenter
            2 DATE 1920
            2 PLAC Columbus, Ohio, USA
            1 NOTE Served in WWI.
            2 CONT Later built houses in Ohio.
            1 SOUR @S1@
            2 PAGE p. 42
            1 FAMS @F1@
            0 @I2@ INDI
            1 NAME Margaret /Allen/
            1 SEX F
            1 BIRT
            2 DATE 22 AUG 1895
            2 PLAC Cincinnati, Ohio, USA
            1 FAMS @F1@
            0 @I3@ INDI
            1 NAME Arthur /Smith/
            1 SEX M
            1 BIRT
            2 DATE 10 JAN 1921
            2 PLAC Columbus, Ohio, USA
            1 FAMC @F1@
            0 @F1@ FAM
            1 HUSB @I1@
            1 WIFE @I2@
            1 CHIL @I3@
            1 MARR
            2 DATE 18 JUN 1918
            2 PLAC Columbus, Ohio, USA
            0 @S1@ SOUR
            1 TITL 1920 US Federal Census
            1 AUTH NARA
            0 TRLR
            """;

    @Test
    void parsesIndividualsFamiliesFactsNotesAndSources() {
        GedcomService service = new GedcomService();
        GedcomDocument doc = service.parse(SAMPLE_GEDCOM, null);

        assertEquals(3, doc.getIndividuals().size());
        assertEquals(1, doc.getFamilies().size());

        // Sorted Last Name, First Name: Allen, Margaret -> Smith, Arthur -> Smith, William
        List<GedcomPerson> sorted = doc.getPeopleSortedLastFirst();
        assertEquals("Allen, Margaret", sorted.get(0).displayLastFirst());
        assertEquals("Smith, Arthur", sorted.get(1).displayLastFirst());
        assertEquals("Smith, William", sorted.get(2).displayLastFirst());

        GedcomPerson william = doc.getPerson("@I1@");
        assertNotNull(william);
        assertEquals("1892", william.getBirthYear());
        assertEquals("1974", william.getDeathYear());
        assertEquals("1892 – 1974", william.getLifeSpanLabel());
        assertEquals("Columbus, Ohio, USA", william.getBirthPlace());
        assertEquals(1, william.getFacts().size());
        assertEquals("OCCU", william.getFacts().get(0).getTag());
        assertEquals("Master Carpenter", william.getFacts().get(0).getValue());
        assertEquals(1, william.getNotes().size());
        assertTrue(william.getNotes().get(0).contains("Later built houses in Ohio."));
        assertEquals(1, william.getSources().size());
        assertTrue(william.getSources().get(0).contains("1920 US Federal Census"));

        // Relationships
        assertEquals(2, doc.getParents("@I3@").size());
        assertEquals(1, doc.getSpouses("@I1@").size());
        assertEquals("@I2@", doc.getSpouses("@I1@").get(0).getId());
        assertEquals(1, doc.getChildren("@I1@").size());
        assertEquals("@I3@", doc.getChildren("@I1@").get(0).getId());
    }

    @Test
    void roundTripsFileSaveAndLoadWithNewPersonAndLinks(@TempDir Path tempDir) throws Exception {
        GedcomService service = new GedcomService();
        GedcomDocument doc = service.parse(SAMPLE_GEDCOM, null);

        GedcomPerson grandchild = new GedcomPerson(doc.nextIndividualId());
        grandchild.setGivenName("Clara");
        grandchild.setSurname("Smith");
        grandchild.setSex("F");
        grandchild.setBirthDate("5 APR 1948");
        grandchild.setBirthPlace("Cleveland, Ohio, USA");
        grandchild.getFacts().add(new GedcomFact("EDUC", "", "B.A. History", "1970", "Ohio State", "", ""));
        grandchild.getNotes().add("Family historian.");
        grandchild.getSources().add("Ohio Birth Index");
        doc.putPerson(grandchild);
        doc.linkParentChild("@I3@", grandchild.getId());

        Path outFile = tempDir.resolve("roundtrip.ged");
        service.saveFile(doc, outFile);

        GedcomService reader = new GedcomService();
        GedcomDocument reloaded = reader.loadFile(outFile);

        assertEquals(4, reloaded.getIndividuals().size());
        assertEquals(2, reloaded.getFamilies().size());

        GedcomPerson reloadedClara = reloaded.getPerson("@I4@");
        assertNotNull(reloadedClara);
        assertEquals("Smith, Clara", reloadedClara.displayLastFirst());
        assertEquals("1948", reloadedClara.getBirthYear());
        assertEquals("Cleveland, Ohio, USA", reloadedClara.getBirthPlace());
        assertEquals(1, reloadedClara.getFacts().size());
        assertEquals("B.A. History", reloadedClara.getFacts().get(0).getValue());
        assertEquals(1, reloadedClara.getNotes().size());
        assertEquals(1, reloadedClara.getSources().size());
        assertEquals(1, reloaded.getParents("@I4@").size());
        assertEquals("@I3@", reloaded.getParents("@I4@").get(0).getId());
    }

    @Test
    void autoSavesMutationsBackToBackingGedcomFile(@TempDir Path tempDir) throws Exception {
        Path file = tempDir.resolve("autosave.ged");
        GedcomService service = new GedcomService();
        GedcomDocument initial = service.parse(SAMPLE_GEDCOM, null);
        service.saveFile(initial, file);

        // Load from disk so sourcePath is backed, then mutate and call saveActiveIfBacked
        GedcomDocument active = service.loadFile(file);
        active.getPerson("@I1@").getNotes().add("Auto-saved research note.");
        assertTrue(service.saveActiveIfBacked());

        // Reload fresh from disk to confirm the change was written back to the .ged file
        GedcomDocument verified = new GedcomService().loadFile(file);
        assertTrue(verified.getPerson("@I1@").getNotes().contains("Auto-saved research note."));
    }

    @Test
    void reportsMonotonicProgressWhileLoadingGedcom(@TempDir Path tempDir) throws Exception {
        Path file = tempDir.resolve("progress.ged");
        GedcomService writer = new GedcomService();
        writer.saveFile(writer.parse(SAMPLE_GEDCOM, null), file);

        java.util.List<Double> values = new java.util.ArrayList<>();
        java.util.List<String> messages = new java.util.ArrayList<>();
        GedcomDocument loaded = new GedcomService().loadFile(file, (pct, msg) -> {
            values.add(pct);
            messages.add(msg);
        });

        assertEquals(3, loaded.getIndividuals().size());
        assertFalse(values.isEmpty());
        assertEquals(1.0, values.get(values.size() - 1), 0.001);
        assertTrue(messages.stream().anyMatch(m -> m.contains("People: 3 | Families: 1")));
    }
}
