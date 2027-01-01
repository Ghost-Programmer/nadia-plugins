package com.nadia.plugin.genealogy.service;

import com.nadia.plugin.genealogy.model.GedcomDocument;
import com.nadia.plugin.genealogy.model.GedcomPerson;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for {@link GedcomAuditService} verifying detection of date anomalies,
 * disconnected individuals, missing records, malformed place names, and Markdown report generation.
 */
class GedcomAuditServiceTest {

    @Test
    void detectsAnomaliesDisconnectedPeoplePlacesAndWritesReport(@TempDir Path tempDir) throws Exception {
        GedcomDocument doc = new GedcomDocument();
        doc.setSourcePath(Path.of("audit-sample.ged"));

        // Death before birth + incomplete single-token place
        GedcomPerson p1 = new GedcomPerson("@I1@");
        p1.setGivenName("John"); p1.setSurname("Doe"); p1.setSex("M");
        p1.setBirthDate("1900"); p1.setDeathDate("1890");
        p1.setBirthPlace("Ohio");
        doc.putPerson(p1);

        // Child born before parent
        GedcomPerson p2 = new GedcomPerson("@I2@");
        p2.setGivenName("Jane"); p2.setSurname("Doe"); p2.setSex("F");
        p2.setBirthDate("1895"); p2.setBirthPlace(", , Kentucky");
        doc.putPerson(p2);
        doc.linkParentChild("@I1@", "@I2@");

        // Completely disconnected individual with missing birth date/place
        GedcomPerson lone = new GedcomPerson("@I3@");
        lone.setGivenName("Mystery"); lone.setSurname("Person"); lone.setSex("U");
        doc.putPerson(lone);

        GedcomAuditService.AuditFindings findings = GedcomAuditService.audit(doc, null);

        assertTrue(findings.dateAnomalies().stream().anyMatch(s -> s.contains("Death before birth")));
        assertTrue(findings.dateAnomalies().stream().anyMatch(s -> s.contains("Child born before father")));
        assertEquals(1, findings.disconnectedIndividuals().size());
        assertTrue(findings.disconnectedIndividuals().get(0).contains("Mystery Person"));
        assertTrue(findings.placeIssues().stream().anyMatch(s -> s.contains("Incomplete hierarchy")));
        assertTrue(findings.placeIssues().stream().anyMatch(s -> s.contains("Malformed comma")));
        assertTrue(findings.missingRecords().stream().anyMatch(s -> s.contains("Mystery Person")));

        Path reportPath = GedcomAuditService.runFullAnalysisAndSave(doc, null, tempDir, null);
        assertTrue(Files.exists(reportPath));
        String md = Files.readString(reportPath);
        assertTrue(md.contains("# Genealogist GEDCOM Analysis Report"));
        assertTrue(md.contains("## Genealogist Review & Improvement Suggestions"));
        assertTrue(md.contains("Death before birth"));
        assertTrue(md.contains("Mystery Person"));
    }
}
