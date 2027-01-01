package com.nadia.plugin.genealogy.service;

import com.nadia.plugin.genealogy.model.GedcomDocument;
import com.nadia.plugin.genealogy.model.GedcomPerson;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for {@link GedcomReportService} verifying Descendant and Ancestor
 * Markdown report generation and project file saving.
 */
class GedcomReportServiceTest {

    private GedcomDocument buildThreeGenerationTree() {
        GedcomDocument doc = new GedcomDocument();

        GedcomPerson gp1 = new GedcomPerson("@I1@");
        gp1.setGivenName("William"); gp1.setSurname("Smith"); gp1.setSex("M");
        gp1.setBirthDate("14 MAY 1892"); gp1.setBirthPlace("Columbus, Ohio");
        gp1.getNotes().add("Master carpenter.");
        doc.putPerson(gp1);

        GedcomPerson gp2 = new GedcomPerson("@I2@");
        gp2.setGivenName("Margaret"); gp2.setSurname("Allen"); gp2.setSex("F");
        gp2.setBirthDate("22 AUG 1895"); gp2.setBirthPlace("Cincinnati, Ohio");
        doc.putPerson(gp2);

        GedcomPerson parent = new GedcomPerson("@I3@");
        parent.setGivenName("Arthur"); parent.setSurname("Smith"); parent.setSex("M");
        parent.setBirthDate("10 JAN 1921"); parent.setBirthPlace("Columbus, Ohio");
        doc.putPerson(parent);

        GedcomPerson child = new GedcomPerson("@I4@");
        child.setGivenName("Clara"); child.setSurname("Smith"); child.setSex("F");
        child.setBirthDate("5 APR 1948"); child.setBirthPlace("Cleveland, Ohio");
        doc.putPerson(child);

        doc.linkSpouses("@I1@", "@I2@", "18 JUN 1918", "Columbus, Ohio");
        doc.linkParentChild("@I1@", "@I3@");
        doc.linkParentChild("@I2@", "@I3@");
        doc.linkParentChild("@I3@", "@I4@");
        return doc;
    }

    @Test
    void buildsDescendantAndAncestorReportsAndSavesToProject(@TempDir Path tempDir) throws Exception {
        GedcomDocument doc = buildThreeGenerationTree();

        Path descPath = GedcomReportService.saveReportToProject(
                doc, "@I1@", GedcomReportService.ReportType.DESCENDANT, 5, true, tempDir);
        assertTrue(Files.exists(descPath));
        String descMd = Files.readString(descPath);
        assertTrue(descMd.contains("# Descendant Report: William Smith"));
        assertTrue(descMd.contains("Generation 2 — Children"));
        assertTrue(descMd.contains("Arthur Smith"));
        assertTrue(descMd.contains("Generation 3 — Grandchildren"));
        assertTrue(descMd.contains("Clara Smith"));
        assertTrue(descMd.contains("Master carpenter."));

        Path ancPath = GedcomReportService.saveReportToProject(
                doc, "@I4@", GedcomReportService.ReportType.ANCESTOR, 5, true, tempDir);
        assertTrue(Files.exists(ancPath));
        String ancMd = Files.readString(ancPath);
        assertTrue(ancMd.contains("# Ancestor (Ahnentafel) Report: Clara Smith"));
        assertTrue(ancMd.contains("#1 — Clara Smith"));
        assertTrue(ancMd.contains("#2 — Arthur Smith"));
        assertTrue(ancMd.contains("#4 — William Smith"));
        assertTrue(ancMd.contains("#5 — Margaret Allen"));
    }
}
