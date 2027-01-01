package com.nadia.plugin.genealogy.service;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginChatTurn;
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
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Performs a comprehensive genealogical quality audit on a {@link GedcomDocument}—checking
 * date/timeline conflicts, missing records, disconnected individuals &amp; clusters, place-name
 * issues, and potential duplicates—then asks the {@code Genealogist} staff persona for expert
 * improvement suggestions and saves a Markdown report under the active project.
 */
public final class GedcomAuditService {

    private static final Pattern YEAR_PATTERN = Pattern.compile("\\b(\\d{4})\\b");
    private static final Set<String> POST_DEATH_OK_TAGS = Set.of("BURI", "PROB", "WILL", "CREM");

    public record AuditFindings(
            List<String> dateAnomalies,
            List<String> disconnectedIndividuals,
            List<String> disconnectedClusters,
            List<String> missingRecords,
            List<String> placeIssues,
            List<String> potentialDuplicates,
            int totalIndividuals,
            int totalFamilies,
            int unsourcedIndividuals
    ) {
        public int totalIssues() {
            return dateAnomalies.size()
                    + disconnectedIndividuals.size()
                    + disconnectedClusters.size()
                    + missingRecords.size()
                    + placeIssues.size()
                    + potentialDuplicates.size();
        }
    }

    private GedcomAuditService() {}

    /**
     * Runs the full deterministic audit on {@code doc}.
     *
     * @param doc              loaded GEDCOM document
     * @param progressCallback optional callback receiving {@code (progress 0.0..1.0, statusMessage)}
     * @return structured {@link AuditFindings}
     */
    public static AuditFindings audit(GedcomDocument doc, BiConsumer<Double, String> progressCallback) {
        List<String> dateAnomalies = new ArrayList<>();
        List<String> disconnectedIndividuals = new ArrayList<>();
        List<String> disconnectedClusters = new ArrayList<>();
        List<String> missingRecords = new ArrayList<>();
        List<String> placeIssues = new ArrayList<>();
        List<String> potentialDuplicates = new ArrayList<>();

        int currentYear = LocalDate.now().getYear();
        int totalIndi = doc.getIndividuals().size();
        int totalFam = doc.getFamilies().size();
        int unsourced = 0;

        // 1. Individual checks: dates, missing fields, places, duplicates
        report(progressCallback, 0.10, String.format("Auditing individuals — People: %,d", totalIndi));
        Map<String, List<GedcomPerson>> duplicateBuckets = new HashMap<>();
        Set<String> usVariantsSeen = new LinkedHashSet<>();

        for (GedcomPerson p : doc.getPeopleSortedLastFirst()) {
            Integer birthY = parseYear(p.getBirthDate());
            Integer deathY = parseYear(p.getDeathDate());
            Integer burialY = parseYear(p.getBurialDate());

            // Date alignments
            if (birthY != null && deathY != null) {
                if (deathY < birthY) {
                    dateAnomalies.add(String.format("**Death before birth**: %s (`%s`) — Born %s, Died %s",
                            p.displayFullName(), p.getId(), p.getBirthDate(), p.getDeathDate()));
                } else if (deathY - birthY > 115) {
                    dateAnomalies.add(String.format("**Improbable lifespan (%d yrs)**: %s (`%s`) — Born %s, Died %s",
                            deathY - birthY, p.displayFullName(), p.getId(), p.getBirthDate(), p.getDeathDate()));
                }
            }
            if (burialY != null && deathY != null && burialY < deathY) {
                dateAnomalies.add(String.format("**Burial before death**: %s (`%s`) — Died %s, Buried %s",
                        p.displayFullName(), p.getId(), p.getDeathDate(), p.getBurialDate()));
            }
            if (burialY != null && birthY != null && burialY < birthY) {
                dateAnomalies.add(String.format("**Burial before birth**: %s (`%s`) — Born %s, Buried %s",
                        p.displayFullName(), p.getId(), p.getBirthDate(), p.getBurialDate()));
            }

            // Event/fact dates vs birth/death
            for (GedcomFact f : p.getFacts()) {
                Integer fy = parseYear(f.getDate());
                if (fy != null) {
                    if (birthY != null && fy < birthY) {
                        dateAnomalies.add(String.format("**%s before birth**: %s (`%s`) — Event %s (%s) precedes birth %s",
                                f.displayLabel(), p.displayFullName(), p.getId(), f.getDate(), f.getTag(), p.getBirthDate()));
                    }
                    if (deathY != null && fy > deathY && !POST_DEATH_OK_TAGS.contains(f.getTag())) {
                        dateAnomalies.add(String.format("**%s after death**: %s (`%s`) — Event %s (%s) occurs after death %s",
                                f.displayLabel(), p.displayFullName(), p.getId(), f.getDate(), f.getTag(), p.getDeathDate()));
                    }
                }
                checkPlace(p, f.displayLabel() + " place", f.getPlace(), placeIssues, usVariantsSeen);
            }

            // Missing vital records & GPS gaps
            List<String> gaps = new ArrayList<>();
            if (p.getGivenName().isBlank()) gaps.add("given name");
            if (p.getSurname().isBlank()) gaps.add("surname");
            if (p.getBirthDate().isBlank()) gaps.add("birth date");
            if (p.getBirthPlace().isBlank()) gaps.add("birthplace");
            if (birthY != null && (currentYear - birthY) > 110 && p.getDeathDate().isBlank()) {
                gaps.add("death date (born " + birthY + ", likely deceased)");
            }
            if (p.getSources().isEmpty()) {
                unsourced++;
            }
            if (!gaps.isEmpty()) {
                missingRecords.add(String.format("%s (`%s`, %s) — Missing: %s",
                        p.displayFullName(), p.getId(), p.getLifeSpanLabel(), String.join(", ", gaps)));
            }

            // Place name checks
            checkPlace(p, "Birthplace", p.getBirthPlace(), placeIssues, usVariantsSeen);
            checkPlace(p, "Death place", p.getDeathPlace(), placeIssues, usVariantsSeen);
            checkPlace(p, "Burial place", p.getBurialPlace(), placeIssues, usVariantsSeen);

            // Potential duplicate bucketing (same normalized full name)
            if (!p.getGivenName().isBlank() && !p.getSurname().isBlank()) {
                String key = (p.getSurname().trim() + "|" + p.getGivenName().trim()).toLowerCase(Locale.ROOT);
                duplicateBuckets.computeIfAbsent(key, k -> new ArrayList<>()).add(p);
            }
        }

        if (usVariantsSeen.size() > 1) {
            placeIssues.add(0, "**Inconsistent country naming across tree**: Found multiple US variants ("
                    + String.join(", ", usVariantsSeen) + ") — standardize to a single convention (e.g., `USA`).");
        }

        // Duplicate detection
        for (List<GedcomPerson> bucket : duplicateBuckets.values()) {
            if (bucket.size() > 1) {
                for (int i = 0; i < bucket.size(); i++) {
                    for (int j = i + 1; j < bucket.size(); j++) {
                        GedcomPerson a = bucket.get(i);
                        GedcomPerson b = bucket.get(j);
                        Integer ay = parseYear(a.getBirthYear());
                        Integer by = parseYear(b.getBirthYear());
                        if (ay == null || by == null || Math.abs(ay - by) <= 2) {
                            potentialDuplicates.add(String.format("**Possible duplicate**: %s (`%s`, %s) and %s (`%s`, %s)",
                                    a.displayFullName(), a.getId(), a.getLifeSpanLabel(),
                                    b.displayFullName(), b.getId(), b.getLifeSpanLabel()));
                        }
                    }
                }
            }
        }

        // 2. Family checks: parent-child age & marriage date alignments
        report(progressCallback, 0.30, String.format("Checking family timelines — Families: %,d", totalFam));
        for (GedcomFamily fam : doc.getFamilies().values()) {
            GedcomPerson husb = doc.getPerson(fam.getHusbandId());
            GedcomPerson wife = doc.getPerson(fam.getWifeId());
            Integer marrY = parseYear(fam.getMarriageDate());

            checkPlaceFamily(fam, "Marriage place", fam.getMarriagePlace(), placeIssues, usVariantsSeen);

            if (husb != null && wife != null && fam.getMarriageDate().isBlank() && fam.getMarriagePlace().isBlank()) {
                missingRecords.add(String.format("Family `%s` (%s & %s) — Missing marriage date and place",
                        fam.getId(), husb.displayFullName(), wife.displayFullName()));
            }

            if (marrY != null) {
                checkSpouseMarriage(fam, husb, marrY, dateAnomalies);
                checkSpouseMarriage(fam, wife, marrY, dateAnomalies);
            }

            for (String childId : fam.getChildIds()) {
                GedcomPerson child = doc.getPerson(childId);
                if (child == null) continue;
                Integer childBirthY = parseYear(child.getBirthDate());
                if (childBirthY == null) continue;

                if (husb != null) checkParentChildAge(husb, child, childBirthY, true, dateAnomalies);
                if (wife != null) checkParentChildAge(wife, child, childBirthY, false, dateAnomalies);
            }
        }

        // 3. Disconnected individuals & graph components
        report(progressCallback, 0.45, "Analyzing family graph connectivity...");
        Map<String, Set<String>> adj = new LinkedHashMap<>();
        for (String id : doc.getIndividuals().keySet()) {
            adj.put(id, new LinkedHashSet<>());
        }
        for (GedcomFamily fam : doc.getFamilies().values()) {
            List<String> members = new ArrayList<>();
            if (!fam.getHusbandId().isBlank() && adj.containsKey(fam.getHusbandId())) members.add(fam.getHusbandId());
            if (!fam.getWifeId().isBlank() && adj.containsKey(fam.getWifeId())) members.add(fam.getWifeId());
            for (String cid : fam.getChildIds()) {
                if (adj.containsKey(cid)) members.add(cid);
            }
            for (int i = 0; i < members.size(); i++) {
                for (int j = i + 1; j < members.size(); j++) {
                    adj.get(members.get(i)).add(members.get(j));
                    adj.get(members.get(j)).add(members.get(i));
                }
            }
        }

        Set<String> visited = new HashSet<>();
        List<List<String>> components = new ArrayList<>();
        for (String id : adj.keySet()) {
            if (!visited.add(id)) continue;
            List<String> comp = new ArrayList<>();
            Deque<String> q = new ArrayDeque<>();
            q.add(id);
            while (!q.isEmpty()) {
                String cur = q.poll();
                comp.add(cur);
                for (String nxt : adj.getOrDefault(cur, Set.of())) {
                    if (visited.add(nxt)) q.add(nxt);
                }
            }
            components.add(comp);
        }
        components.sort((a, b) -> Integer.compare(b.size(), a.size()));

        for (int i = 1; i < components.size(); i++) {
            List<String> comp = components.get(i);
            if (comp.size() == 1) {
                GedcomPerson lone = doc.getPerson(comp.get(0));
                if (lone != null) {
                    disconnectedIndividuals.add(String.format("%s (`%s`, %s) — No parents, spouses, or children linked",
                            lone.displayFullName(), lone.getId(), lone.getLifeSpanLabel()));
                }
            } else {
                StringBuilder sample = new StringBuilder();
                int show = Math.min(4, comp.size());
                for (int s = 0; s < show; s++) {
                    if (s > 0) sample.append(", ");
                    GedcomPerson p = doc.getPerson(comp.get(s));
                    if (p != null) sample.append(p.displayFullName()).append(" (`").append(p.getId()).append("`)");
                }
                if (comp.size() > show) sample.append(" ...");
                disconnectedClusters.add(String.format("**Disconnected branch (%d people)**: %s", comp.size(), sample));
            }
        }

        return new AuditFindings(
                dateAnomalies, disconnectedIndividuals, disconnectedClusters,
                missingRecords, placeIssues, potentialDuplicates,
                totalIndi, totalFam, unsourced
        );
    }

    /**
     * Runs the full audit, consults the {@code Genealogist} staff persona for expert review and
     * improvement recommendations, writes the Markdown report under {@code projectDir/reports/},
     * and returns the saved report path.
     *
     * @param doc              active GEDCOM document
     * @param context          Nadia plugin context (for calling {@code Genealogist})
     * @param projectDir       active project directory
     * @param progressCallback optional progress callback
     * @return saved Markdown report path
     * @throws IOException if writing the report fails
     */
    public static Path runFullAnalysisAndSave(
            GedcomDocument doc,
            NadiaPluginContext context,
            Path projectDir,
            BiConsumer<Double, String> progressCallback) throws IOException {
        AuditFindings findings = audit(doc, progressCallback);

        String sourceName = doc.getSourcePath() != null
                ? doc.getSourcePath().getFileName().toString()
                : "Unsaved_Genealogy_Tree.ged";
        String baseName = sourceName.replaceAll("(?i)\\.(ged|gedcom)$", "").replaceAll("[^a-zA-Z0-9._\\-]", "_");
        if (baseName.isBlank()) baseName = "Genealogy";

        // Ask the Genealogist staff persona for expert narrative review & improvement recommendations
        report(progressCallback, 0.60,
                String.format("Consulting Genealogist — Findings: %,d issues across %,d people",
                        findings.totalIssues(), findings.totalIndividuals()));
        String genealogistNarrative = consultGenealogist(sourceName, findings, context);

        report(progressCallback, 0.90, "Building Markdown analysis report...");
        String markdown = buildMarkdownReport(sourceName, findings, genealogistNarrative);

        Path reportsDir = projectDir.resolve("reports");
        Files.createDirectories(reportsDir);
        Path outFile = reportsDir.resolve("Genealogist_Analysis_" + baseName + ".md");
        Files.writeString(outFile, markdown, StandardCharsets.UTF_8);

        report(progressCallback, 1.0, "Analysis report saved: " + outFile.getFileName());
        return outFile;
    }

    private static String consultGenealogist(String sourceName, AuditFindings f, NadiaPluginContext ctx) {
        if (ctx == null) {
            return buildFallbackSuggestions(f);
        }
        try {
            StringBuilder prompt = new StringBuilder();
            prompt.append("You are reviewing a deterministic GEDCOM quality audit for `").append(sourceName).append("`.\n");
            prompt.append("Summary metrics: ")
                    .append(f.totalIndividuals()).append(" individuals, ")
                    .append(f.totalFamilies()).append(" families, ")
                    .append(f.dateAnomalies().size()).append(" date/timeline anomalies, ")
                    .append(f.disconnectedIndividuals().size()).append(" isolated individuals, ")
                    .append(f.disconnectedClusters().size()).append(" disconnected clusters, ")
                    .append(f.missingRecords().size()).append(" records with missing vital fields, ")
                    .append(f.unsourcedIndividuals()).append(" unsourced individuals, ")
                    .append(f.placeIssues().size()).append(" place-name issues, ")
                    .append(f.potentialDuplicates().size()).append(" potential duplicates.\n\n");

            appendSample(prompt, "Date/Timeline Anomalies", f.dateAnomalies(), 15);
            appendSample(prompt, "Disconnected Individuals", f.disconnectedIndividuals(), 15);
            appendSample(prompt, "Disconnected Clusters", f.disconnectedClusters(), 10);
            appendSample(prompt, "Place Name Issues", f.placeIssues(), 15);
            appendSample(prompt, "Missing Records (sample)", f.missingRecords(), 15);
            appendSample(prompt, "Potential Duplicates", f.potentialDuplicates(), 10);

            prompt.append("\nProvide a concise, scholarly Genealogist review in Markdown with:\n");
            prompt.append("1. **Overall Data Health & Genealogical Proof Standard (GPS) Assessment**\n");
            prompt.append("2. **Priority Fixes** (highest-impact date conflicts, duplicates, and disconnected branches to resolve first)\n");
            prompt.append("3. **Actionable Improvement Suggestions** (record lookup strategies such as US Census, NARA, vital registers, place-name standardization, and source citation workflow).\n");
            prompt.append("Do NOT call tools or modify files; write only the Markdown analysis section.");

            String sid = "genealogy-audit-" + UUID.randomUUID().toString().substring(0, 8);
            List<PluginChatTurn> turns = ctx.submitChatQuery(sid, prompt.toString(), List.of(), "Genealogist", null);
            if (turns != null) {
                StringBuilder reply = new StringBuilder();
                for (PluginChatTurn t : turns) {
                    if (t != null && t.text() != null && !t.text().isBlank()) {
                        if (!reply.isEmpty()) reply.append("\n\n");
                        reply.append(t.text().trim());
                    }
                }
                if (!reply.isEmpty()) {
                    return reply.toString();
                }
            }
        } catch (Exception ignored) {
            // Fall back cleanly if LLM backend is offline
        }
        return buildFallbackSuggestions(f);
    }

    private static String buildFallbackSuggestions(AuditFindings f) {
        StringBuilder sb = new StringBuilder();
        sb.append("### Recommended Improvements\n\n");
        if (!f.dateAnomalies().isEmpty()) {
            sb.append("1. **Resolve Date & Timeline Conflicts First**: Correct the ")
                    .append(f.dateAnomalies().size())
                    .append(" impossible date alignments (e.g., death before birth, children born outside biological parent bounds) by cross-checking vital certificates and census schedules.\n");
        }
        if (!f.potentialDuplicates().isEmpty()) {
            sb.append("2. **Merge Potential Duplicates**: Review the ")
                    .append(f.potentialDuplicates().size())
                    .append(" possible duplicate pairs to prevent split lineages and double-counted descendants.\n");
        }
        if (!f.disconnectedIndividuals().isEmpty() || !f.disconnectedClusters().isEmpty()) {
            sb.append("3. **Reconnect Isolated People & Branches**: Link the ")
                    .append(f.disconnectedIndividuals().size())
                    .append(" isolated individuals and ")
                    .append(f.disconnectedClusters().size())
                    .append(" disconnected clusters using household census records, marriage registers, and probate records.\n");
        }
        if (!f.placeIssues().isEmpty()) {
            sb.append("4. **Standardize Place Names**: Normalize the ")
                    .append(f.placeIssues().size())
                    .append(" place-name issues into consistent `City, County, State, Country` hierarchy (using historical jurisdictions at the time of each event).\n");
        }
        if (f.unsourcedIndividuals() > 0) {
            sb.append("5. **Strengthen Source Citations (GPS)**: ")
                    .append(f.unsourcedIndividuals()).append(" of ").append(f.totalIndividuals())
                    .append(" individuals currently lack source citations. Attach primary sources (census, birth/marriage/death certificates, military records) to raise evidentiary confidence.\n");
        }
        return sb.toString();
    }

    static String buildMarkdownReport(String sourceName, AuditFindings f, String genealogistReview) {
        StringBuilder sb = new StringBuilder();
        sb.append("# Genealogist GEDCOM Analysis Report\n\n");
        sb.append("- **GEDCOM File**: `").append(sourceName).append("`\n");
        sb.append("- **Generated**: ").append(LocalDate.now()).append("\n");
        sb.append("- **Analyzed By**: Genealogist\n\n");

        sb.append("## Executive Summary\n\n");
        sb.append("| Metric | Count |\n| :--- | ---: |\n");
        sb.append("| Total Individuals | ").append(f.totalIndividuals()).append(" |\n");
        sb.append("| Total Families | ").append(f.totalFamilies()).append(" |\n");
        sb.append("| Date & Timeline Anomalies | ").append(f.dateAnomalies().size()).append(" |\n");
        sb.append("| Disconnected Individuals | ").append(f.disconnectedIndividuals().size()).append(" |\n");
        sb.append("| Disconnected Family Clusters | ").append(f.disconnectedClusters().size()).append(" |\n");
        sb.append("| Records with Missing Vital Details | ").append(f.missingRecords().size()).append(" |\n");
        sb.append("| Unsourced Individuals (GPS Gap) | ").append(f.unsourcedIndividuals()).append(" |\n");
        sb.append("| Place Name Issues | ").append(f.placeIssues().size()).append(" |\n");
        sb.append("| Potential Duplicates | ").append(f.potentialDuplicates().size()).append(" |\n\n");

        sb.append("## Genealogist Review & Improvement Suggestions\n\n");
        sb.append(genealogistReview).append("\n\n");

        appendSection(sb, "1. Date & Timeline Anomalies", f.dateAnomalies(), "No date or timeline conflicts detected.", 200);
        appendSection(sb, "2. Disconnected Individuals", f.disconnectedIndividuals(), "No completely isolated individuals detected.", 200);
        appendSection(sb, "3. Disconnected Family Branches", f.disconnectedClusters(), "All connected individuals belong to a single unified family graph.", 100);
        appendSection(sb, "4. Place Name Issues", f.placeIssues(), "No malformed or incomplete place names detected.", 200);
        appendSection(sb, "5. Potential Duplicate Individuals", f.potentialDuplicates(), "No obvious duplicate individuals detected.", 100);
        appendSection(sb, "6. Missing Vital Records & Details", f.missingRecords(), "All individuals have core vital fields populated.", 250);

        return sb.toString();
    }

    private static void appendSection(StringBuilder sb, String heading, List<String> items, String emptyMsg, int cap) {
        sb.append("## ").append(heading).append(" (").append(items.size()).append(")\n\n");
        if (items.isEmpty()) {
            sb.append("_").append(emptyMsg).append("_\n\n");
            return;
        }
        int shown = Math.min(cap, items.size());
        for (int i = 0; i < shown; i++) {
            sb.append("- ").append(items.get(i)).append("\n");
        }
        if (items.size() > shown) {
            sb.append("\n_...and ").append(items.size() - shown).append(" additional entries omitted for brevity._\n");
        }
        sb.append("\n");
    }

    private static void appendSample(StringBuilder sb, String label, List<String> items, int cap) {
        if (items.isEmpty()) return;
        sb.append("### ").append(label).append(" (").append(items.size()).append(" total)\n");
        int n = Math.min(cap, items.size());
        for (int i = 0; i < n; i++) {
            sb.append("- ").append(items.get(i)).append("\n");
        }
        sb.append("\n");
    }

    private static void checkSpouseMarriage(GedcomFamily fam, GedcomPerson spouse, int marrY, List<String> out) {
        if (spouse == null) return;
        Integer birthY = parseYear(spouse.getBirthDate());
        Integer deathY = parseYear(spouse.getDeathDate());
        if (birthY != null) {
            if (marrY < birthY) {
                out.add(String.format("**Marriage before birth**: %s (`%s`) — Born %s, Married %s in `%s`",
                        spouse.displayFullName(), spouse.getId(), spouse.getBirthDate(), fam.getMarriageDate(), fam.getId()));
            } else if (marrY - birthY < 12) {
                out.add(String.format("**Marriage at improbable age (%d)**: %s (`%s`) — Born %s, Married %s in `%s`",
                        marrY - birthY, spouse.displayFullName(), spouse.getId(), spouse.getBirthDate(), fam.getMarriageDate(), fam.getId()));
            }
        }
        if (deathY != null && marrY > deathY) {
            out.add(String.format("**Marriage after death**: %s (`%s`) — Died %s, Married %s in `%s`",
                    spouse.displayFullName(), spouse.getId(), spouse.getDeathDate(), fam.getMarriageDate(), fam.getId()));
        }
    }

    private static void checkParentChildAge(GedcomPerson parent, GedcomPerson child, int childBirthY, boolean isFather, List<String> out) {
        Integer parentBirthY = parseYear(parent.getBirthDate());
        Integer parentDeathY = parseYear(parent.getDeathDate());
        String role = isFather ? "Father" : "Mother";
        if (parentBirthY != null) {
            int age = childBirthY - parentBirthY;
            if (age <= 0) {
                out.add(String.format("**Child born before %s**: %s (`%s`, b. %s) vs %s %s (`%s`, b. %s)",
                        role.toLowerCase(Locale.ROOT), child.displayFullName(), child.getId(), child.getBirthDate(),
                        role, parent.displayFullName(), parent.getId(), parent.getBirthDate()));
            } else if (age < 13) {
                out.add(String.format("**Improbable %s age (%d)**: %s (`%s`) at birth of %s (`%s`)",
                        role.toLowerCase(Locale.ROOT), age, parent.displayFullName(), parent.getId(),
                        child.displayFullName(), child.getId()));
            } else if ((!isFather && age > 55) || (isFather && age > 80)) {
                out.add(String.format("**Unusually old %s (%d yrs)**: %s (`%s`) at birth of %s (`%s`)",
                        role.toLowerCase(Locale.ROOT), age, parent.displayFullName(), parent.getId(),
                        child.displayFullName(), child.getId()));
            }
        }
        if (parentDeathY != null) {
            int allowedAfterDeath = isFather ? 1 : 0;
            if (childBirthY > parentDeathY + allowedAfterDeath) {
                out.add(String.format("**Child born after %s's death**: %s (`%s`, b. %s) vs %s %s (`%s`, d. %s)",
                        role.toLowerCase(Locale.ROOT), child.displayFullName(), child.getId(), child.getBirthDate(),
                        role, parent.displayFullName(), parent.getId(), parent.getDeathDate()));
            }
        }
    }

    private static void checkPlace(GedcomPerson p, String fieldLabel, String place, List<String> out, Set<String> usVariants) {
        String issue = inspectPlaceString(place, usVariants);
        if (issue != null) {
            out.add(String.format("%s (`%s`) — %s `%s`: %s",
                    p.displayFullName(), p.getId(), fieldLabel, place, issue));
        }
    }

    private static void checkPlaceFamily(GedcomFamily f, String fieldLabel, String place, List<String> out, Set<String> usVariants) {
        String issue = inspectPlaceString(place, usVariants);
        if (issue != null) {
            out.add(String.format("Family `%s` — %s `%s`: %s", f.getId(), fieldLabel, place, issue));
        }
    }

    private static String inspectPlaceString(String place, Set<String> usVariants) {
        if (place == null || place.isBlank()) return null;
        String trimmed = place.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);

        // Track US naming consistency
        if (lower.endsWith(", usa") || lower.equals("usa")) usVariants.add("USA");
        else if (lower.endsWith(", us") || lower.equals("us")) usVariants.add("US");
        else if (lower.endsWith(", u.s.a.") || lower.endsWith(", u.s.")) usVariants.add("U.S.A./U.S.");
        else if (lower.endsWith(", united states") || lower.endsWith(", united states of america")) usVariants.add("United States");

        if (lower.equals("unknown") || lower.equals("?") || lower.equals("none") || lower.equals("n/a")) {
            return "Placeholder value instead of a real place name";
        }
        if (trimmed.startsWith(",") || trimmed.endsWith(",") || trimmed.contains(",,")) {
            return "Malformed comma punctuation (missing jurisdiction level)";
        }
        if (trimmed.matches(".*\\d{4,}.*")) {
            return "Contains numeric digits/year inside place field";
        }
        if (!trimmed.contains(",")) {
            return "Incomplete hierarchy (missing county/state/country — use `City, County, State, Country`)";
        }
        return null;
    }

    private static Integer parseYear(String dateStr) {
        if (dateStr == null || dateStr.isBlank()) return null;
        Matcher m = YEAR_PATTERN.matcher(dateStr);
        return m.find() ? Integer.parseInt(m.group(1)) : null;
    }

    private static void report(BiConsumer<Double, String> cb, double pct, String msg) {
        if (cb != null) {
            cb.accept(Math.max(0.0, Math.min(1.0, pct)), msg);
        }
    }
}
