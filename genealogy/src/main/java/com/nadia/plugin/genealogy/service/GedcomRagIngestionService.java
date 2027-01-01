package com.nadia.plugin.genealogy.service;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.plugin.genealogy.model.GedcomDocument;
import com.nadia.plugin.genealogy.model.GedcomFact;
import com.nadia.plugin.genealogy.model.GedcomFamily;
import com.nadia.plugin.genealogy.model.GedcomPerson;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;

/**
 * Ingests an entire {@link GedcomDocument} into Nadia's RAG vector database via
 * {@link NadiaPluginContext#ingestDocumentIntoRag(String, Map)}, preserving explicit
 * multi-hop family connectivity (parents, grandparents, siblings, spouses, children,
 * grandchildren, and family unit cross-references) on every document and metadata payload.
 */
public final class GedcomRagIngestionService {

    /**
     * Summary of a completed RAG ingestion run.
     *
     * @param totalDocuments    total documents submitted
     * @param ingestedDocuments documents accepted by the active RAG vector store
     * @param individualsCount  individual records processed
     * @param familiesCount     family unit records processed
     */
    public record IngestionResult(
            int totalDocuments,
            int ingestedDocuments,
            int individualsCount,
            int familiesCount
    ) {}

    private GedcomRagIngestionService() {}

    /**
     * Ingests a tree overview, every individual (with full relational connectivity), and every
     * family unit into Nadia's RAG vector database while reporting live progress and counts.
     *
     * @param doc              loaded GEDCOM document
     * @param context          Nadia plugin context providing {@code ingestDocumentIntoRag}
     * @param progressCallback optional callback receiving {@code (progress 0.0..1.0, statusMessage)}
     * @return {@link IngestionResult} summary
     */
    public static IngestionResult ingestDocument(
            GedcomDocument doc,
            NadiaPluginContext context,
            BiConsumer<Double, String> progressCallback) {
        if (doc == null || doc.getIndividuals().isEmpty()) {
            return new IngestionResult(0, 0, 0, 0);
        }
        if (context == null) {
            throw new IllegalStateException("Nadia plugin context is unavailable for RAG ingestion.");
        }

        String sourceName = doc.getSourcePath() != null
                ? doc.getSourcePath().getFileName().toString()
                : "Unsaved Genealogy Tree";

        int totalIndi = doc.getIndividuals().size();
        int totalFam = doc.getFamilies().size();
        int totalDocs = 1 + totalIndi + totalFam;
        int done = 0;
        int ingested = 0;
        int indiDone = 0;
        int famDone = 0;

        // 1. Tree Overview document
        report(progressCallback, 0.02,
                String.format("Ingesting overview — People: 0 / %,d | Families: 0 / %,d", totalIndi, totalFam));
        String overviewText = buildOverviewDocument(doc, sourceName);
        Map<String, Object> overviewMeta = new LinkedHashMap<>();
        overviewMeta.put("category", "genealogy");
        overviewMeta.put("type", "tree_overview");
        overviewMeta.put("source", sourceName);
        overviewMeta.put("individualCount", totalIndi);
        overviewMeta.put("familyCount", totalFam);
        if (context.ingestDocumentIntoRag(overviewText, overviewMeta)) {
            ingested++;
        }
        done++;

        // 2. Per-Individual relational documents
        int reportStep = Math.max(1, totalDocs / 50);
        for (GedcomPerson person : doc.getIndividuals().values()) {
            String text = buildIndividualDocument(doc, person, sourceName);
            Map<String, Object> meta = buildIndividualMetadata(doc, person, sourceName);
            if (context.ingestDocumentIntoRag(text, meta)) {
                ingested++;
            }
            indiDone++;
            done++;
            if (done % reportStep == 0 || indiDone == totalIndi) {
                report(progressCallback, (double) done / totalDocs,
                        String.format("Ingesting into RAG (%,d / %,d) — People: %,d / %,d | Families: %,d / %,d",
                                done, totalDocs, indiDone, totalIndi, famDone, totalFam));
            }
        }

        // 3. Per-Family unit connectivity documents
        for (GedcomFamily family : doc.getFamilies().values()) {
            String text = buildFamilyDocument(doc, family, sourceName);
            Map<String, Object> meta = buildFamilyMetadata(doc, family, sourceName);
            if (context.ingestDocumentIntoRag(text, meta)) {
                ingested++;
            }
            famDone++;
            done++;
            if (done % reportStep == 0 || famDone == totalFam) {
                report(progressCallback, (double) done / totalDocs,
                        String.format("Ingesting into RAG (%,d / %,d) — People: %,d / %,d | Families: %,d / %,d",
                                done, totalDocs, indiDone, totalIndi, famDone, totalFam));
            }
        }

        report(progressCallback, 1.0,
                String.format("RAG ingestion complete — Ingested: %,d / %,d (People: %,d | Families: %,d)",
                        ingested, totalDocs, indiDone, famDone));
        return new IngestionResult(totalDocs, ingested, indiDone, famDone);
    }

    static String buildOverviewDocument(GedcomDocument doc, String sourceName) {
        StringBuilder sb = new StringBuilder();
        sb.append("Genealogy Tree Overview: ").append(sourceName).append("\n");
        sb.append("Total Individuals: ").append(doc.getIndividuals().size())
                .append(" | Total Families: ").append(doc.getFamilies().size()).append("\n");

        // Top surnames
        Map<String, Integer> surnameCounts = new LinkedHashMap<>();
        List<String> rootAncestors = new ArrayList<>();
        for (GedcomPerson p : doc.getPeopleSortedLastFirst()) {
            if (!p.getSurname().isBlank()) {
                surnameCounts.merge(p.getSurname(), 1, Integer::sum);
            }
            if (doc.getParents(p.getId()).isEmpty() && !doc.getChildren(p.getId()).isEmpty()) {
                rootAncestors.add(formatRef(p));
            }
        }
        String topSurnames = surnameCounts.entrySet().stream()
                .sorted((a, b) -> Integer.compare(b.getValue(), a.getValue()))
                .limit(20)
                .map(e -> e.getKey() + " (" + e.getValue() + ")")
                .collect(Collectors.joining(", "));
        if (!topSurnames.isBlank()) {
            sb.append("Primary Surnames: ").append(topSurnames).append("\n");
        }
        if (!rootAncestors.isEmpty()) {
            sb.append("Root Ancestors: ")
                    .append(rootAncestors.stream().limit(25).collect(Collectors.joining("; ")))
                    .append("\n");
        }
        return sb.toString();
    }

    static String buildIndividualDocument(GedcomDocument doc, GedcomPerson p, String sourceName) {
        StringBuilder sb = new StringBuilder();
        sb.append("Genealogy Individual Record [").append(sourceName).append("]\n");
        sb.append("Person: ").append(p.displayFullName())
                .append(" | Directory Name: ").append(p.displayLastFirst())
                .append(" | ID: ").append(p.getId())
                .append(" | Sex: ").append(p.getSex()).append("\n");

        if (!p.getBirthDate().isBlank() || !p.getBirthPlace().isBlank()) {
            sb.append("Birth: ").append(joinDatePlace(p.getBirthDate(), p.getBirthPlace())).append("\n");
        }
        if (!p.getDeathDate().isBlank() || !p.getDeathPlace().isBlank()) {
            sb.append("Death: ").append(joinDatePlace(p.getDeathDate(), p.getDeathPlace())).append("\n");
        }
        if (!p.getBurialDate().isBlank() || !p.getBurialPlace().isBlank()) {
            sb.append("Burial: ").append(joinDatePlace(p.getBurialDate(), p.getBurialPlace())).append("\n");
        }

        // Direct & multi-hop relational connectivity
        List<GedcomPerson> parents = doc.getParents(p.getId());
        List<GedcomPerson> grandparents = resolveGrandparents(doc, parents);
        List<GedcomPerson> siblings = resolveSiblings(doc, p);
        List<GedcomPerson> spouses = doc.getSpouses(p.getId());
        List<GedcomPerson> children = doc.getChildren(p.getId());
        List<GedcomPerson> grandchildren = resolveGrandchildren(doc, children);

        sb.append("Parents: ").append(formatRefList(parents)).append("\n");
        if (!grandparents.isEmpty()) {
            sb.append("Grandparents: ").append(formatRefList(grandparents)).append("\n");
        }
        if (!siblings.isEmpty()) {
            sb.append("Siblings: ").append(formatRefList(siblings)).append("\n");
        }
        if (!spouses.isEmpty()) {
            sb.append("Spouses: ");
            for (int i = 0; i < spouses.size(); i++) {
                if (i > 0) sb.append("; ");
                GedcomPerson sp = spouses.get(i);
                sb.append(formatRef(sp));
                String marr = findMarriageInfo(doc, p.getId(), sp.getId());
                if (!marr.isBlank()) sb.append(" [Married: ").append(marr).append("]");
            }
            sb.append("\n");
        } else {
            sb.append("Spouses: None recorded\n");
        }
        sb.append("Children: ").append(formatRefList(children)).append("\n");
        if (!grandchildren.isEmpty()) {
            sb.append("Grandchildren: ").append(formatRefList(grandchildren)).append("\n");
        }
        if (!p.getFamcIds().isEmpty()) {
            sb.append("Child-of Families (FAMC): ").append(String.join(", ", p.getFamcIds())).append("\n");
        }
        if (!p.getFamsIds().isEmpty()) {
            sb.append("Parent/Spouse-of Families (FAMS): ").append(String.join(", ", p.getFamsIds())).append("\n");
        }

        if (!p.getFacts().isEmpty()) {
            sb.append("Events & Facts:\n");
            for (GedcomFact f : p.getFacts()) {
                sb.append("- ").append(f.displayLabel());
                if (!f.getValue().isBlank()) sb.append(": ").append(f.getValue());
                String dp = joinDatePlace(f.getDate(), f.getPlace());
                if (!dp.isBlank()) sb.append(" (").append(dp).append(")");
                sb.append("\n");
            }
        }
        if (!p.getNotes().isEmpty()) {
            sb.append("Notes: ").append(String.join(" | ", p.getNotes())).append("\n");
        }
        if (!p.getSources().isEmpty()) {
            sb.append("Sources: ").append(String.join(" | ", p.getSources())).append("\n");
        }
        return sb.toString();
    }

    static Map<String, Object> buildIndividualMetadata(GedcomDocument doc, GedcomPerson p, String sourceName) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("category", "genealogy");
        meta.put("type", "individual");
        meta.put("source", sourceName);
        meta.put("personId", p.getId());
        meta.put("fullName", p.displayFullName());
        meta.put("surname", p.getSurname());
        meta.put("birthYear", p.getBirthYear());
        meta.put("deathYear", p.getDeathYear());
        meta.put("birthPlace", p.getBirthPlace());
        meta.put("parentIds", joinIds(doc.getParents(p.getId())));
        meta.put("spouseIds", joinIds(doc.getSpouses(p.getId())));
        meta.put("childIds", joinIds(doc.getChildren(p.getId())));
        meta.put("siblingIds", joinIds(resolveSiblings(doc, p)));
        meta.put("famcIds", String.join(",", p.getFamcIds()));
        meta.put("famsIds", String.join(",", p.getFamsIds()));
        return meta;
    }

    static String buildFamilyDocument(GedcomDocument doc, GedcomFamily f, String sourceName) {
        StringBuilder sb = new StringBuilder();
        sb.append("Genealogy Family Unit Record [").append(sourceName).append("]\n");
        sb.append("Family ID: ").append(f.getId()).append("\n");

        GedcomPerson husb = doc.getPerson(f.getHusbandId());
        GedcomPerson wife = doc.getPerson(f.getWifeId());
        sb.append("Husband / Partner 1: ").append(husb != null ? formatRef(husb) : "Unknown").append("\n");
        sb.append("Wife / Partner 2: ").append(wife != null ? formatRef(wife) : "Unknown").append("\n");
        if (!f.getMarriageDate().isBlank() || !f.getMarriagePlace().isBlank()) {
            sb.append("Marriage: ").append(joinDatePlace(f.getMarriageDate(), f.getMarriagePlace())).append("\n");
        }
        if (!f.getDivorceDate().isBlank()) {
            sb.append("Divorce: ").append(f.getDivorceDate()).append("\n");
        }

        List<GedcomPerson> children = new ArrayList<>();
        for (String cid : f.getChildIds()) {
            GedcomPerson c = doc.getPerson(cid);
            if (c != null) children.add(c);
        }
        sb.append("Children in Family ").append(f.getId()).append(": ").append(formatRefList(children)).append("\n");

        if (!f.getNotes().isEmpty()) {
            sb.append("Family Notes: ").append(String.join(" | ", f.getNotes())).append("\n");
        }
        if (!f.getSources().isEmpty()) {
            sb.append("Family Sources: ").append(String.join(" | ", f.getSources())).append("\n");
        }
        return sb.toString();
    }

    static Map<String, Object> buildFamilyMetadata(GedcomDocument doc, GedcomFamily f, String sourceName) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("category", "genealogy");
        meta.put("type", "family");
        meta.put("source", sourceName);
        meta.put("familyId", f.getId());
        meta.put("husbandId", f.getHusbandId());
        meta.put("wifeId", f.getWifeId());
        meta.put("childIds", String.join(",", f.getChildIds()));
        meta.put("marriageDate", f.getMarriageDate());
        meta.put("marriagePlace", f.getMarriagePlace());
        return meta;
    }

    private static List<GedcomPerson> resolveGrandparents(GedcomDocument doc, List<GedcomPerson> parents) {
        Set<GedcomPerson> set = new LinkedHashSet<>();
        for (GedcomPerson parent : parents) {
            set.addAll(doc.getParents(parent.getId()));
        }
        return new ArrayList<>(set);
    }

    private static List<GedcomPerson> resolveSiblings(GedcomDocument doc, GedcomPerson person) {
        Set<GedcomPerson> set = new LinkedHashSet<>();
        for (String famId : person.getFamcIds()) {
            GedcomFamily f = doc.getFamily(famId);
            if (f == null) continue;
            for (String cid : f.getChildIds()) {
                if (!cid.equals(person.getId())) {
                    GedcomPerson sib = doc.getPerson(cid);
                    if (sib != null) set.add(sib);
                }
            }
        }
        return new ArrayList<>(set);
    }

    private static List<GedcomPerson> resolveGrandchildren(GedcomDocument doc, List<GedcomPerson> children) {
        Set<GedcomPerson> set = new LinkedHashSet<>();
        for (GedcomPerson child : children) {
            set.addAll(doc.getChildren(child.getId()));
        }
        return new ArrayList<>(set);
    }

    private static String findMarriageInfo(GedcomDocument doc, String id1, String id2) {
        for (GedcomFamily f : doc.getFamilies().values()) {
            boolean match = (id1.equals(f.getHusbandId()) && id2.equals(f.getWifeId()))
                    || (id2.equals(f.getHusbandId()) && id1.equals(f.getWifeId()));
            if (match) {
                return joinDatePlace(f.getMarriageDate(), f.getMarriagePlace());
            }
        }
        return "";
    }

    private static String formatRef(GedcomPerson p) {
        StringBuilder sb = new StringBuilder();
        sb.append(p.displayFullName()).append(" (").append(p.getId()).append(", ").append(p.getLifeSpanLabel());
        if (!p.getBirthPlace().isBlank()) {
            sb.append(", ").append(p.getBirthPlace());
        }
        sb.append(")");
        return sb.toString();
    }

    private static String formatRefList(List<GedcomPerson> list) {
        if (list.isEmpty()) return "None recorded";
        return list.stream().map(GedcomRagIngestionService::formatRef).collect(Collectors.joining("; "));
    }

    private static String joinIds(List<GedcomPerson> list) {
        return list.stream().map(GedcomPerson::getId).collect(Collectors.joining(","));
    }

    private static String joinDatePlace(String date, String place) {
        boolean hasD = date != null && !date.isBlank();
        boolean hasP = place != null && !place.isBlank();
        if (hasD && hasP) return date.trim() + " — " + place.trim();
        if (hasD) return date.trim();
        if (hasP) return place.trim();
        return "";
    }

    private static void report(BiConsumer<Double, String> cb, double pct, String msg) {
        if (cb != null) {
            cb.accept(Math.max(0.0, Math.min(1.0, pct)), msg);
        }
    }
}
