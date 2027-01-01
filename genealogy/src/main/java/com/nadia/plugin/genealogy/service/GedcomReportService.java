package com.nadia.plugin.genealogy.service;

import com.nadia.plugin.genealogy.model.GedcomDocument;
import com.nadia.plugin.genealogy.model.GedcomFact;
import com.nadia.plugin.genealogy.model.GedcomFamily;
import com.nadia.plugin.genealogy.model.GedcomPerson;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Generates structured Markdown **Descendant Reports** (Register-style generation hierarchy)
 * and **Ancestor Reports** (Ahnentafel-numbered pedigree) from any selected individual in a
 * {@link GedcomDocument}.
 */
public final class GedcomReportService {

    public enum ReportType {
        DESCENDANT,
        ANCESTOR
    }

    private GedcomReportService() {}

    /**
     * Generates a comprehensive Markdown Descendant Report rooted at {@code rootPersonId}.
     *
     * @param doc            GEDCOM document
     * @param rootPersonId   starting individual ID (e.g., {@code "@I1@"})
     * @param maxGenerations maximum generations to include ({@code <= 0} for unlimited)
     * @param includeNotes   whether to include notes and source citations
     * @return Markdown report string
     */
    public static String buildDescendantReport(
            GedcomDocument doc,
            String rootPersonId,
            int maxGenerations,
            boolean includeNotes) {
        GedcomPerson root = doc != null ? doc.getPerson(rootPersonId) : null;
        if (root == null) {
            throw new IllegalArgumentException("Person not found: " + rootPersonId);
        }
        int limit = maxGenerations <= 0 ? 25 : maxGenerations;

        // BFS by generation while preventing cycles
        Map<Integer, List<GedcomPerson>> byGen = new TreeMap<>();
        Set<String> visited = new LinkedHashSet<>();
        Deque<Object[]> queue = new ArrayDeque<>();
        queue.add(new Object[]{root, 1});
        visited.add(root.getId());

        while (!queue.isEmpty()) {
            Object[] item = queue.poll();
            GedcomPerson p = (GedcomPerson) item[0];
            int gen = (int) item[1];
            byGen.computeIfAbsent(gen, k -> new ArrayList<>()).add(p);

            if (gen < limit) {
                for (GedcomPerson child : doc.getChildren(p.getId())) {
                    if (visited.add(child.getId())) {
                        queue.add(new Object[]{child, gen + 1});
                    }
                }
            }
        }

        int totalPeople = visited.size();
        int totalDescendants = Math.max(0, totalPeople - 1);

        StringBuilder sb = new StringBuilder();
        sb.append("# Descendant Report: ").append(root.displayFullName()).append("\n\n");
        sb.append("- **Subject**: ").append(root.displayFullName()).append(" (`").append(root.getId()).append("`) — ")
                .append(root.getLifeSpanLabel()).append("\n");
        if (!root.getBirthPlace().isBlank()) {
            sb.append("- **Birthplace**: ").append(root.getBirthPlace()).append("\n");
        }
        if (doc.getSourcePath() != null) {
            sb.append("- **GEDCOM Source**: `").append(doc.getSourcePath().getFileName()).append("`\n");
        }
        sb.append("- **Generations Covered**: ").append(byGen.size())
                .append(" | **Total Descendants**: ").append(totalDescendants).append("\n");
        sb.append("- **Generated**: ").append(LocalDate.now()).append("\n\n");

        // Compact outline tree
        sb.append("## Descendant Outline\n\n```text\n");
        appendDescendantOutline(sb, doc, root, 1, limit, new LinkedHashSet<>(), "");
        sb.append("```\n\n");

        // Detailed generation sections
        int personNumber = 1;
        Map<String, Integer> assignedNumbers = new LinkedHashMap<>();
        for (List<GedcomPerson> genList : byGen.values()) {
            for (GedcomPerson p : genList) {
                assignedNumbers.put(p.getId(), personNumber++);
            }
        }

        for (Map.Entry<Integer, List<GedcomPerson>> entry : byGen.entrySet()) {
            int gen = entry.getKey();
            sb.append("## Generation ").append(gen).append(" — ").append(descendantGenLabel(gen)).append("\n\n");
            for (GedcomPerson p : entry.getValue()) {
                int num = assignedNumbers.get(p.getId());
                sb.append("### ").append(num).append(". ").append(p.displayFullName())
                        .append(" (`").append(p.getId()).append("`)\n");
                appendPersonDetails(sb, doc, p, includeNotes);

                List<GedcomPerson> spouses = doc.getSpouses(p.getId());
                if (!spouses.isEmpty()) {
                    for (GedcomPerson sp : spouses) {
                        String marr = findMarriageInfo(doc, p.getId(), sp.getId());
                        sb.append("- **Spouse**: ").append(sp.displayFullName())
                                .append(" (").append(sp.getLifeSpanLabel()).append(")");
                        if (!marr.isBlank()) sb.append(" — Married ").append(marr);
                        sb.append("\n");
                    }
                }
                List<GedcomPerson> children = doc.getChildren(p.getId());
                if (!children.isEmpty()) {
                    sb.append("- **Children**:\n");
                    for (GedcomPerson c : children) {
                        Integer cNum = assignedNumbers.get(c.getId());
                        sb.append("  - ");
                        if (cNum != null) sb.append("**#").append(cNum).append("** ");
                        sb.append(c.displayFullName()).append(" (").append(c.getLifeSpanLabel()).append(")");
                        if (!c.getBirthPlace().isBlank()) sb.append(" — ").append(c.getBirthPlace());
                        sb.append("\n");
                    }
                }
                sb.append("\n");
            }
        }

        return sb.toString();
    }

    /**
     * Generates a comprehensive Ahnentafel-numbered Markdown Ancestor Report rooted at {@code rootPersonId}.
     *
     * @param doc            GEDCOM document
     * @param rootPersonId   starting individual ID
     * @param maxGenerations maximum generations to include ({@code <= 0} for unlimited)
     * @param includeNotes   whether to include notes and source citations
     * @return Markdown report string
     */
    public static String buildAncestorReport(
            GedcomDocument doc,
            String rootPersonId,
            int maxGenerations,
            boolean includeNotes) {
        GedcomPerson root = doc != null ? doc.getPerson(rootPersonId) : null;
        if (root == null) {
            throw new IllegalArgumentException("Person not found: " + rootPersonId);
        }
        int limit = maxGenerations <= 0 ? 15 : Math.min(maxGenerations, 20);

        // Ahnentafel numbering: 1 = subject, 2n = father, 2n+1 = mother
        Map<Integer, Map<Long, GedcomPerson>> byGen = new TreeMap<>();
        Set<String> uniqueAncestors = new LinkedHashSet<>();
        Deque<Object[]> queue = new ArrayDeque<>();
        queue.add(new Object[]{root, 1, 1L});
        uniqueAncestors.add(root.getId());

        while (!queue.isEmpty()) {
            Object[] item = queue.poll();
            GedcomPerson p = (GedcomPerson) item[0];
            int gen = (int) item[1];
            long ahn = (long) item[2];

            byGen.computeIfAbsent(gen, k -> new TreeMap<>()).put(ahn, p);
            uniqueAncestors.add(p.getId());

            if (gen < limit) {
                GedcomPerson father = findFather(doc, p);
                GedcomPerson mother = findMother(doc, p, father);
                if (father != null) {
                    queue.add(new Object[]{father, gen + 1, ahn * 2L});
                }
                if (mother != null) {
                    queue.add(new Object[]{mother, gen + 1, ahn * 2L + 1L});
                }
            }
        }

        int totalAncestors = Math.max(0, uniqueAncestors.size() - 1);

        StringBuilder sb = new StringBuilder();
        sb.append("# Ancestor (Ahnentafel) Report: ").append(root.displayFullName()).append("\n\n");
        sb.append("- **Subject**: ").append(root.displayFullName()).append(" (`").append(root.getId()).append("`) — ")
                .append(root.getLifeSpanLabel()).append("\n");
        if (!root.getBirthPlace().isBlank()) {
            sb.append("- **Birthplace**: ").append(root.getBirthPlace()).append("\n");
        }
        if (doc.getSourcePath() != null) {
            sb.append("- **GEDCOM Source**: `").append(doc.getSourcePath().getFileName()).append("`\n");
        }
        sb.append("- **Generations Covered**: ").append(byGen.size())
                .append(" | **Known Ancestors**: ").append(totalAncestors).append("\n");
        sb.append("- **Generated**: ").append(LocalDate.now()).append("\n\n");

        // Compact pedigree outline
        sb.append("## Pedigree Outline\n\n```text\n");
        appendAncestorOutline(sb, doc, root, 1, limit, new LinkedHashSet<>(), "");
        sb.append("```\n\n");

        // Detailed Ahnentafel sections by generation
        for (Map.Entry<Integer, Map<Long, GedcomPerson>> genEntry : byGen.entrySet()) {
            int gen = genEntry.getKey();
            sb.append("## Generation ").append(gen).append(" — ").append(ancestorGenLabel(gen)).append("\n\n");
            for (Map.Entry<Long, GedcomPerson> entry : genEntry.getValue().entrySet()) {
                long ahn = entry.getKey();
                GedcomPerson p = entry.getValue();
                sb.append("### #").append(ahn).append(" — ").append(p.displayFullName())
                        .append(" (`").append(p.getId()).append("`)\n");
                appendPersonDetails(sb, doc, p, includeNotes);

                List<GedcomPerson> parents = doc.getParents(p.getId());
                if (!parents.isEmpty()) {
                    sb.append("- **Parents**: ");
                    for (int i = 0; i < parents.size(); i++) {
                        if (i > 0) sb.append(", ");
                        sb.append(parents.get(i).displayFullName()).append(" (`").append(parents.get(i).getId()).append("`)");
                    }
                    sb.append("\n");
                }
                sb.append("\n");
            }
        }

        return sb.toString();
    }

    /**
     * Writes a generated Markdown report into {@code targetDirectory/reports/} (or {@code targetDirectory})
     * and returns the saved file path.
     *
     * @param doc            GEDCOM document
     * @param rootPersonId   subject person ID
     * @param type           {@link ReportType#DESCENDANT} or {@link ReportType#ANCESTOR}
     * @param maxGenerations maximum generations
     * @param includeNotes   include notes &amp; sources
     * @param projectDir     active project directory
     * @return path to the written {@code .md} report file
     * @throws IOException if writing fails
     */
    public static Path saveReportToProject(
            GedcomDocument doc,
            String rootPersonId,
            ReportType type,
            int maxGenerations,
            boolean includeNotes,
            Path projectDir) throws IOException {
        GedcomPerson root = doc.getPerson(rootPersonId);
        if (root == null) {
            throw new IllegalArgumentException("Person not found: " + rootPersonId);
        }
        String markdown = (type == ReportType.DESCENDANT)
                ? buildDescendantReport(doc, rootPersonId, maxGenerations, includeNotes)
                : buildAncestorReport(doc, rootPersonId, maxGenerations, includeNotes);

        String safeName = root.displayFullName().replaceAll("[^a-zA-Z0-9._\\-]", "_").replaceAll("_+", "_");
        String prefix = (type == ReportType.DESCENDANT) ? "Descendant_Report_" : "Ancestor_Report_";
        Path reportsDir = projectDir.resolve("reports");
        Files.createDirectories(reportsDir);
        Path outFile = reportsDir.resolve(prefix + safeName + ".md");
        Files.writeString(outFile, markdown, StandardCharsets.UTF_8);
        return outFile;
    }

    private static void appendPersonDetails(StringBuilder sb, GedcomDocument doc, GedcomPerson p, boolean includeNotes) {
        sb.append("- **Sex**: ").append(p.getSex()).append("\n");
        if (!p.getBirthDate().isBlank() || !p.getBirthPlace().isBlank()) {
            sb.append("- **Birth**: ").append(joinDatePlace(p.getBirthDate(), p.getBirthPlace())).append("\n");
        }
        if (!p.getDeathDate().isBlank() || !p.getDeathPlace().isBlank()) {
            sb.append("- **Death**: ").append(joinDatePlace(p.getDeathDate(), p.getDeathPlace())).append("\n");
        }
        if (!p.getBurialDate().isBlank() || !p.getBurialPlace().isBlank()) {
            sb.append("- **Burial**: ").append(joinDatePlace(p.getBurialDate(), p.getBurialPlace())).append("\n");
        }
        if (!p.getFacts().isEmpty()) {
            sb.append("- **Events & Facts**:\n");
            for (GedcomFact f : p.getFacts()) {
                sb.append("  - **").append(f.displayLabel()).append("**");
                if (!f.getValue().isBlank()) sb.append(": ").append(f.getValue());
                String dp = joinDatePlace(f.getDate(), f.getPlace());
                if (!dp.isBlank()) sb.append(" (").append(dp).append(")");
                sb.append("\n");
            }
        }
        if (includeNotes && !p.getNotes().isEmpty()) {
            sb.append("- **Notes**:\n");
            for (String n : p.getNotes()) {
                sb.append("  - ").append(n.replace("\n", " ")).append("\n");
            }
        }
        if (includeNotes && !p.getSources().isEmpty()) {
            sb.append("- **Sources**:\n");
            for (String s : p.getSources()) {
                sb.append("  - ").append(s).append("\n");
            }
        }
    }

    private static void appendDescendantOutline(
            StringBuilder sb, GedcomDocument doc, GedcomPerson p, int gen, int limit, Set<String> pathVisited, String indent) {
        sb.append(indent).append(gen).append(". ").append(p.displayFullName())
                .append(" (").append(p.getLifeSpanLabel()).append(")");
        List<GedcomPerson> spouses = doc.getSpouses(p.getId());
        if (!spouses.isEmpty()) {
            sb.append(" + ").append(spouses.get(0).displayFullName());
        }
        sb.append("\n");
        if (gen >= limit || !pathVisited.add(p.getId())) return;
        for (GedcomPerson c : doc.getChildren(p.getId())) {
            appendDescendantOutline(sb, doc, c, gen + 1, limit, pathVisited, indent + "   ");
        }
        pathVisited.remove(p.getId());
    }

    private static void appendAncestorOutline(
            StringBuilder sb, GedcomDocument doc, GedcomPerson p, int gen, int limit, Set<String> pathVisited, String indent) {
        sb.append(indent).append(gen).append(". ").append(p.displayFullName())
                .append(" (").append(p.getLifeSpanLabel()).append(")\n");
        if (gen >= limit || !pathVisited.add(p.getId())) return;
        GedcomPerson father = findFather(doc, p);
        GedcomPerson mother = findMother(doc, p, father);
        if (father != null) {
            appendAncestorOutline(sb, doc, father, gen + 1, limit, pathVisited, indent + "   [F] ");
        }
        if (mother != null) {
            appendAncestorOutline(sb, doc, mother, gen + 1, limit, pathVisited, indent + "   [M] ");
        }
        pathVisited.remove(p.getId());
    }

    private static GedcomPerson findFather(GedcomDocument doc, GedcomPerson p) {
        for (String famId : p.getFamcIds()) {
            GedcomFamily f = doc.getFamily(famId);
            if (f != null && !f.getHusbandId().isBlank()) {
                GedcomPerson h = doc.getPerson(f.getHusbandId());
                if (h != null) return h;
            }
        }
        for (GedcomPerson parent : doc.getParents(p.getId())) {
            if ("M".equalsIgnoreCase(parent.getSex())) return parent;
        }
        List<GedcomPerson> all = doc.getParents(p.getId());
        return !all.isEmpty() ? all.get(0) : null;
    }

    private static GedcomPerson findMother(GedcomDocument doc, GedcomPerson p, GedcomPerson father) {
        for (String famId : p.getFamcIds()) {
            GedcomFamily f = doc.getFamily(famId);
            if (f != null && !f.getWifeId().isBlank()) {
                GedcomPerson w = doc.getPerson(f.getWifeId());
                if (w != null && (father == null || !w.getId().equals(father.getId()))) return w;
            }
        }
        for (GedcomPerson parent : doc.getParents(p.getId())) {
            if (father == null || !parent.getId().equals(father.getId())) return parent;
        }
        return null;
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

    private static String joinDatePlace(String date, String place) {
        boolean hasD = date != null && !date.isBlank();
        boolean hasP = place != null && !place.isBlank();
        if (hasD && hasP) return date.trim() + " — " + place.trim();
        if (hasD) return date.trim();
        if (hasP) return place.trim();
        return "";
    }

    private static String descendantGenLabel(int gen) {
        return switch (gen) {
            case 1 -> "Subject";
            case 2 -> "Children";
            case 3 -> "Grandchildren";
            case 4 -> "Great-Grandchildren";
            default -> (gen - 3) + "x Great-Grandchildren";
        };
    }

    private static String ancestorGenLabel(int gen) {
        return switch (gen) {
            case 1 -> "Subject";
            case 2 -> "Parents";
            case 3 -> "Grandparents";
            case 4 -> "Great-Grandparents";
            default -> (gen - 3) + "x Great-Grandparents";
        };
    }
}
