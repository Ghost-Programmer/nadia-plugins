package com.nadia.plugin.genealogy.service;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.plugin.genealogy.model.GedcomDocument;
import com.nadia.plugin.genealogy.model.GedcomPerson;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for {@link GedcomRagIngestionService} verifying full relational connectivity
 * (parents, grandparents, siblings, spouses, children, grandchildren, and family units)
 * in ingested RAG documents and metadata.
 */
class GedcomRagIngestionServiceTest {

    @Test
    void ingestsAllIndividualsAndFamiliesWithRelationalConnectivity() {
        GedcomDocument doc = new GedcomDocument();
        doc.setSourcePath(Path.of("smith-family.ged"));

        GedcomPerson gp = new GedcomPerson("@I1@");
        gp.setGivenName("William"); gp.setSurname("Smith"); gp.setSex("M"); gp.setBirthDate("1892");
        doc.putPerson(gp);

        GedcomPerson gm = new GedcomPerson("@I2@");
        gm.setGivenName("Margaret"); gm.setSurname("Allen"); gm.setSex("F"); gm.setBirthDate("1895");
        doc.putPerson(gm);

        GedcomPerson parent = new GedcomPerson("@I3@");
        parent.setGivenName("Arthur"); parent.setSurname("Smith"); parent.setSex("M"); parent.setBirthDate("1921");
        doc.putPerson(parent);

        GedcomPerson sibling = new GedcomPerson("@I4@");
        sibling.setGivenName("Helen"); sibling.setSurname("Smith"); sibling.setSex("F"); sibling.setBirthDate("1924");
        doc.putPerson(sibling);

        GedcomPerson child = new GedcomPerson("@I5@");
        child.setGivenName("Clara"); child.setSurname("Smith"); child.setSex("F"); child.setBirthDate("1948");
        doc.putPerson(child);

        doc.linkSpouses("@I1@", "@I2@", "18 JUN 1918", "Columbus, Ohio");
        doc.linkParentChild("@I1@", "@I3@");
        doc.linkParentChild("@I2@", "@I3@");
        doc.linkParentChild("@I1@", "@I4@");
        doc.linkParentChild("@I2@", "@I4@");
        doc.linkParentChild("@I3@", "@I5@");

        List<String> contents = new ArrayList<>();
        List<Map<String, Object>> metas = new ArrayList<>();
        NadiaPluginContext stubCtx = new NadiaPluginContext() {
            @Override public String getProperty(String key, String defaultValue) { return defaultValue; }
            @Override public void setProperty(String key, String value) {}
            @Override public void registerProperties(List<String> keys, String source) {}
            @Override public void publishEvent(String source, String eventType, String target, String details) {}
            @Override public void storeBrief(String category, String staffName, String code, String content) {}
            @Override public void saveMemory(String content, String category, String tags) {}
            @Override public List<String> searchMemory(String query, int topK) { return List.of(); }
            @Override public Path getPluginDataDir(String pluginId) { return Path.of("."); }
            @Override public Path getNadiaHomeDir() { return Path.of("."); }
            @Override public <T> Optional<T> getSpringBean(Class<T> beanClass) { return Optional.empty(); }
            @Override public boolean ingestDocumentIntoRag(String content, Map<String, Object> metadata) {
                contents.add(content);
                metas.add(metadata);
                return true;
            }
        };

        GedcomRagIngestionService.IngestionResult res = GedcomRagIngestionService.ingestDocument(doc, stubCtx, null);
        // 1 overview + 5 individuals + 2 families = 8 documents
        assertEquals(8, res.totalDocuments());
        assertEquals(8, res.ingestedDocuments());
        assertEquals(5, res.individualsCount());
        assertEquals(2, res.familiesCount());

        // Verify Clara's document preserves parent (Arthur) AND grandparents (William & Margaret)
        String claraDoc = contents.stream().filter(c -> c.contains("ID: @I5@")).findFirst().orElseThrow();
        assertTrue(claraDoc.contains("Parents: Arthur Smith (@I3@"));
        assertTrue(claraDoc.contains("Grandparents:"));
        assertTrue(claraDoc.contains("William Smith (@I1@"));
        assertTrue(claraDoc.contains("Margaret Allen (@I2@"));

        // Verify Arthur's document preserves sibling (Helen) AND child (Clara)
        String arthurDoc = contents.stream().filter(c -> c.contains("ID: @I3@")).findFirst().orElseThrow();
        assertTrue(arthurDoc.contains("Siblings: Helen Smith (@I4@"));
        assertTrue(arthurDoc.contains("Children: Clara Smith (@I5@"));

        // Verify William's document preserves spouse marriage & grandchild (Clara)
        String williamDoc = contents.stream().filter(c -> c.contains("ID: @I1@")).findFirst().orElseThrow();
        assertTrue(williamDoc.contains("Married: 18 JUN 1918 — Columbus, Ohio"));
        assertTrue(williamDoc.contains("Grandchildren: Clara Smith (@I5@"));
    }
}
