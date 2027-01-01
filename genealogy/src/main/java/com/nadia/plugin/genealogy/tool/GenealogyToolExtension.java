package com.nadia.plugin.genealogy.tool;

import com.nadia.app.annotation.NadiaTool;
import com.nadia.app.annotation.NadiaToolParam;
import com.nadia.app.annotation.ToolRiskLevel;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaToolExtension;
import com.nadia.plugin.genealogy.GenealogyPlugin;
import com.nadia.plugin.genealogy.model.GedcomDocument;
import com.nadia.plugin.genealogy.model.GedcomFact;
import com.nadia.plugin.genealogy.model.GedcomPerson;
import com.nadia.plugin.genealogy.service.GedcomAuditService;
import com.nadia.plugin.genealogy.service.GedcomRagIngestionService;
import com.nadia.plugin.genealogy.service.GedcomReportService;
import com.nadia.plugin.genealogy.service.GedcomService;
import org.pf4j.Extension;

import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * AI tools enabling Nadia and the Genealogist staff persona to read, inspect, edit,
 * and write GEDCOM ({@code .ged}) files and keep the interactive Genealogy view in sync.
 */
@Extension
public final class GenealogyToolExtension implements NadiaToolExtension {

    private final GedcomService gedcomService;
    private final NadiaPluginContext pluginContext;

    public GenealogyToolExtension() {
        this.pluginContext = GenealogyPlugin.getCurrentPluginContext();
        this.gedcomService = GenealogyPlugin.getOrCreateGedcomService(this.pluginContext);
    }

    public GenealogyToolExtension(GedcomService gedcomService, NadiaPluginContext pluginContext) {
        this.gedcomService = gedcomService;
        this.pluginContext = pluginContext;
    }

    private GedcomService resolveService() {
        return gedcomService != null ? gedcomService : GenealogyPlugin.getOrCreateGedcomService(resolveContext());
    }

    private NadiaPluginContext resolveContext() {
        return pluginContext != null ? pluginContext : GenealogyPlugin.getCurrentPluginContext();
    }

    @NadiaTool(
            name = "readGedcomFile",
            description = "Reads and parses a GEDCOM (.ged) file into the active Genealogy view and returns a structured summary including people sorted Last Name, First Name with birth/death years and birthplaces.",
            riskLevel = ToolRiskLevel.READ_ONLY
    )
    public String readGedcomFile(
            @NadiaToolParam(description = "Absolute or project-relative path to the .ged file") String filePath,
            @NadiaToolParam(description = "Maximum number of individuals to list in the summary (default 50)", required = false) Integer limit) {
        try {
            Path path = resolvePath(filePath);
            GedcomDocument doc = resolveService().loadFile(path);
            GenealogyPlugin.ensureProjectForGedcomFile(path);
            int max = (limit != null && limit > 0) ? limit : 50;
            List<GedcomPerson> people = doc.getPeopleSortedLastFirst();

            StringBuilder sb = new StringBuilder();
            sb.append("Loaded GEDCOM: ").append(path.toAbsolutePath()).append("\n");
            sb.append("Individuals: ").append(doc.getIndividuals().size())
                    .append(" | Families: ").append(doc.getFamilies().size()).append("\n\n");
            int shown = Math.min(max, people.size());
            for (int i = 0; i < shown; i++) {
                GedcomPerson p = people.get(i);
                sb.append("- **").append(p.displayLastFirst()).append("** (`").append(p.getId()).append("`) | ")
                        .append(p.getLifeSpanLabel());
                if (!p.getBirthPlace().isBlank()) {
                    sb.append(" | Birthplace: ").append(p.getBirthPlace());
                }
                sb.append("\n");
            }
            if (people.size() > shown) {
                sb.append("\n...and ").append(people.size() - shown).append(" more individuals. Use searchGedcomPeople to filter.");
            }
            return sb.toString();
        } catch (Exception e) {
            return "Error reading GEDCOM file: " + e.getMessage();
        }
    }

    @NadiaTool(
            name = "writeGedcomFile",
            description = "Writes the active genealogy tree (or raw GEDCOM content if supplied) to a UTF-8 GEDCOM 5.5.1 (.ged) file on disk.",
            riskLevel = ToolRiskLevel.LOCAL_MUTATION
    )
    public String writeGedcomFile(
            @NadiaToolParam(description = "Target file path for the .ged file (defaults to current file if omitted)", required = false) String filePath,
            @NadiaToolParam(description = "Optional raw GEDCOM text to parse and write instead of the currently loaded tree", required = false) String gedcomContent) {
        try {
            GedcomService svc = resolveService();
            GedcomDocument doc;
            if (gedcomContent != null && !gedcomContent.isBlank()) {
                doc = svc.parse(gedcomContent, null);
                svc.setActiveDocument(doc);
            } else {
                doc = svc.getActiveDocument();
            }
            Path target = (filePath != null && !filePath.isBlank())
                    ? resolvePath(filePath)
                    : doc.getSourcePath();
            if (target == null) {
                return "Please specify a target filePath (e.g., 'family-tree.ged').";
            }
            svc.saveFile(doc, target);
            return "Wrote GEDCOM file: " + target.toAbsolutePath()
                    + " (" + doc.getIndividuals().size() + " individuals, " + doc.getFamilies().size() + " families).";
        } catch (Exception e) {
            return "Error writing GEDCOM file: " + e.getMessage();
        }
    }

    @NadiaTool(
            name = "searchGedcomPeople",
            description = "Searches individuals in the active GEDCOM tree by name, birth/death year, birthplace, or ID.",
            riskLevel = ToolRiskLevel.READ_ONLY
    )
    public String searchGedcomPeople(
            @NadiaToolParam(description = "Case-insensitive search text (name, surname, year, or birthplace)") String query) {
        GedcomDocument doc = resolveService().getActiveDocument();
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder();
        int count = 0;
        for (GedcomPerson p : doc.getPeopleSortedLastFirst()) {
            if (q.isEmpty()
                    || p.displayLastFirst().toLowerCase(Locale.ROOT).contains(q)
                    || p.displayFullName().toLowerCase(Locale.ROOT).contains(q)
                    || p.getBirthYear().contains(q)
                    || p.getDeathYear().contains(q)
                    || p.getBirthPlace().toLowerCase(Locale.ROOT).contains(q)
                    || p.getId().toLowerCase(Locale.ROOT).contains(q)) {
                sb.append("- **").append(p.displayLastFirst()).append("** (`").append(p.getId()).append("`) | ")
                        .append(p.getLifeSpanLabel());
                if (!p.getBirthPlace().isBlank()) sb.append(" | ").append(p.getBirthPlace());
                sb.append("\n");
                count++;
            }
        }
        return count == 0 ? "No matching individuals found for '" + query + "'." : "Found " + count + " match(es):\n" + sb;
    }

    @NadiaTool(
            name = "getGedcomPersonDetails",
            description = "Returns all stored details for a person in the active GEDCOM tree: identity, vital events, parents, spouses, children, events/facts, notes, and sources.",
            riskLevel = ToolRiskLevel.READ_ONLY
    )
    public String getGedcomPersonDetails(
            @NadiaToolParam(description = "Individual ID (e.g., '@I1@')") String personId) {
        GedcomDocument doc = resolveService().getActiveDocument();
        GedcomPerson p = doc.getPerson(personId);
        if (p == null) {
            return "Person not found: " + personId;
        }
        StringBuilder sb = new StringBuilder();
        sb.append("### ").append(p.displayFullName()).append(" (`").append(p.getId()).append("`)\n");
        sb.append("- **Directory Name**: ").append(p.displayLastFirst()).append("\n");
        sb.append("- **Sex**: ").append(p.getSex()).append("\n");
        if (!p.getBirthDate().isBlank() || !p.getBirthPlace().isBlank()) {
            sb.append("- **Birth**: ").append(p.getBirthDate()).append(" — ").append(p.getBirthPlace()).append("\n");
        }
        if (!p.getDeathDate().isBlank() || !p.getDeathPlace().isBlank()) {
            sb.append("- **Death**: ").append(p.getDeathDate()).append(" — ").append(p.getDeathPlace()).append("\n");
        }
        if (!p.getBurialDate().isBlank() || !p.getBurialPlace().isBlank()) {
            sb.append("- **Burial**: ").append(p.getBurialDate()).append(" — ").append(p.getBurialPlace()).append("\n");
        }
        sb.append("- **Parents**: ").append(formatPersonList(doc.getParents(p.getId()))).append("\n");
        sb.append("- **Spouses**: ").append(formatPersonList(doc.getSpouses(p.getId()))).append("\n");
        sb.append("- **Children**: ").append(formatPersonList(doc.getChildren(p.getId()))).append("\n");

        if (!p.getFacts().isEmpty()) {
            sb.append("\n**Events & Facts:**\n");
            for (GedcomFact f : p.getFacts()) {
                sb.append("- ").append(f.displayLabel());
                if (!f.getValue().isBlank()) sb.append(": ").append(f.getValue());
                if (!f.getDate().isBlank()) sb.append(" (").append(f.getDate()).append(")");
                if (!f.getPlace().isBlank()) sb.append(" — ").append(f.getPlace());
                sb.append("\n");
            }
        }
        if (!p.getNotes().isEmpty()) {
            sb.append("\n**Notes:**\n");
            for (String n : p.getNotes()) sb.append("- ").append(n).append("\n");
        }
        if (!p.getSources().isEmpty()) {
            sb.append("\n**Sources:**\n");
            for (String s : p.getSources()) sb.append("- ").append(s).append("\n");
        }
        return sb.toString();
    }

    @NadiaTool(
            name = "addGedcomPerson",
            description = "Adds a new individual to the active GEDCOM tree and refreshes the Genealogy view.",
            riskLevel = ToolRiskLevel.LOCAL_MUTATION
    )
    public String addGedcomPerson(
            @NadiaToolParam(description = "Given / first name") String givenName,
            @NadiaToolParam(description = "Surname / last name") String surname,
            @NadiaToolParam(description = "Sex: M, F, X, or U", required = false) String sex,
            @NadiaToolParam(description = "Birth date (e.g., '14 MAY 1892')", required = false) String birthDate,
            @NadiaToolParam(description = "Birthplace", required = false) String birthPlace,
            @NadiaToolParam(description = "Death date (optional)", required = false) String deathDate,
            @NadiaToolParam(description = "Death place (optional)", required = false) String deathPlace) {
        GedcomService svc = resolveService();
        GedcomDocument doc = svc.getActiveDocument();
        GedcomPerson p = new GedcomPerson(doc.nextIndividualId());
        p.setGivenName(givenName);
        p.setSurname(surname);
        if (sex != null && !sex.isBlank()) p.setSex(sex);
        if (birthDate != null) p.setBirthDate(birthDate);
        if (birthPlace != null) p.setBirthPlace(birthPlace);
        if (deathDate != null) p.setDeathDate(deathDate);
        if (deathPlace != null) p.setDeathPlace(deathPlace);
        doc.putPerson(p);
        String saveNote = autoSaveQuietly(svc);
        return "Added individual " + p.displayFullName() + " with ID " + p.getId() + "." + saveNote;
    }

    @NadiaTool(
            name = "linkGedcomRelationship",
            description = "Links two existing individuals in the active GEDCOM tree as parent-child or spouses.",
            riskLevel = ToolRiskLevel.LOCAL_MUTATION
    )
    public String linkGedcomRelationship(
            @NadiaToolParam(description = "Relationship type: 'PARENT_CHILD' or 'SPOUSE'") String relationshipType,
            @NadiaToolParam(description = "First person ID (parent ID for PARENT_CHILD, or first spouse ID)") String person1Id,
            @NadiaToolParam(description = "Second person ID (child ID for PARENT_CHILD, or second spouse ID)") String person2Id,
            @NadiaToolParam(description = "Optional marriage date when linking spouses", required = false) String marriageDate,
            @NadiaToolParam(description = "Optional marriage place when linking spouses", required = false) String marriagePlace) {
        GedcomService svc = resolveService();
        GedcomDocument doc = svc.getActiveDocument();
        if ("SPOUSE".equalsIgnoreCase(relationshipType)) {
            var fam = doc.linkSpouses(person1Id, person2Id, marriageDate, marriagePlace);
            if (fam == null) return "Could not link spouses — verify both IDs exist.";
            String saveNote = autoSaveQuietly(svc);
            return "Linked spouses " + person1Id + " & " + person2Id + " in family " + fam.getId() + "." + saveNote;
        } else if ("PARENT_CHILD".equalsIgnoreCase(relationshipType)) {
            var fam = doc.linkParentChild(person1Id, person2Id);
            if (fam == null) return "Could not link parent-child — verify both IDs exist.";
            String saveNote = autoSaveQuietly(svc);
            return "Linked parent " + person1Id + " to child " + person2Id + " in family " + fam.getId() + "." + saveNote;
        }
        return "Unsupported relationshipType: " + relationshipType + ". Use 'PARENT_CHILD' or 'SPOUSE'.";
    }

    @NadiaTool(
            name = "addGedcomFactOrNote",
            description = "Adds an event/fact (e.g., OCCU, RESI, CENS, MILT, EDUC, EVEN), note, or source citation to an existing person in the active GEDCOM tree.",
            riskLevel = ToolRiskLevel.LOCAL_MUTATION
    )
    public String addGedcomFactOrNote(
            @NadiaToolParam(description = "Individual ID (e.g., '@I1@')") String personId,
            @NadiaToolParam(description = "Kind of record to add: 'FACT', 'NOTE', or 'SOURCE'") String kind,
            @NadiaToolParam(description = "Fact GEDCOM tag (e.g., OCCU, RESI, CENS, EVEN) when kind='FACT'", required = false) String tag,
            @NadiaToolParam(description = "Main text/value (fact description, note text, or source citation)") String value,
            @NadiaToolParam(description = "Optional date for FACT", required = false) String date,
            @NadiaToolParam(description = "Optional place for FACT", required = false) String place) {
        GedcomService svc = resolveService();
        GedcomPerson p = svc.getActiveDocument().getPerson(personId);
        if (p == null) return "Person not found: " + personId;

        switch (kind != null ? kind.trim().toUpperCase(Locale.ROOT) : "") {
            case "NOTE" -> p.getNotes().add(value);
            case "SOURCE" -> p.getSources().add(value);
            case "FACT" -> p.getFacts().add(new GedcomFact(
                    tag != null && !tag.isBlank() ? tag : "EVEN", "", value, date, place, "", ""));
            default -> {
                return "Unsupported kind: " + kind + ". Use 'FACT', 'NOTE', or 'SOURCE'.";
            }
        }
        String saveNote = autoSaveQuietly(svc);
        return "Added " + kind + " to " + p.displayFullName() + " (" + p.getId() + ")." + saveNote;
    }

    @NadiaTool(
            name = "openGenealogyView",
            description = "Opens a GEDCOM (.ged) file in Nadia's interactive Genealogy view.",
            riskLevel = ToolRiskLevel.READ_ONLY
    )
    public String openGenealogyView(
            @NadiaToolParam(description = "Optional path to a .ged file to load before opening", required = false) String filePath) {
        try {
            NadiaPluginContext ctx = resolveContext();
            if (filePath != null && !filePath.isBlank()) {
                Path p = resolvePath(filePath);
                resolveService().loadFile(p);
                GenealogyPlugin.ensureProjectForGedcomFile(p);
                if (ctx != null) {
                    ctx.openFile(p.toFile());
                }
                return "Opened GEDCOM file in Genealogy view: " + p.toAbsolutePath();
            }
            return "Genealogy view is ready (active tree has "
                    + resolveService().getActiveDocument().getIndividuals().size() + " individuals).";
        } catch (Exception e) {
            return "Error opening Genealogy view: " + e.getMessage();
        }
    }

    @NadiaTool(
            name = "generateGenealogyReport",
            description = "Builds a Markdown Descendant Report or Ancestor (Ahnentafel) Report starting from the specified person (or the currently selected person in the Genealogy view), saves it into the active project's reports folder, and opens it.",
            riskLevel = ToolRiskLevel.LOCAL_MUTATION
    )
    public String generateGenealogyReport(
            @NadiaToolParam(description = "Report type: 'DESCENDANT' or 'ANCESTOR'") String reportType,
            @NadiaToolParam(description = "Optional starting person ID (e.g., '@I1@'); defaults to the currently selected person", required = false) String personId,
            @NadiaToolParam(description = "Maximum generations to include (default 8; 0 for all)", required = false) Integer maxGenerations,
            @NadiaToolParam(description = "Whether to include notes and sources (default true)", required = false) Boolean includeNotes) {
        try {
            GedcomDocument doc = resolveService().getActiveDocument();
            String targetId = (personId != null && !personId.isBlank()) ? personId.trim() : GenealogyPlugin.getSelectedPersonId();
            if (targetId == null || doc.getPerson(targetId) == null) {
                return "No valid subject person specified or selected. Please select a person or supply personId (e.g., '@I1@').";
            }
            GedcomReportService.ReportType type = "ANCESTOR".equalsIgnoreCase(reportType != null ? reportType.trim() : "")
                    ? GedcomReportService.ReportType.ANCESTOR
                    : GedcomReportService.ReportType.DESCENDANT;
            int gens = maxGenerations != null ? maxGenerations : 8;
            boolean notes = includeNotes == null || includeNotes;

            Path projectDir = null;
            if (doc.getSourcePath() != null) {
                projectDir = GenealogyPlugin.ensureProjectForGedcomFile(doc.getSourcePath()).orElse(null);
            }
            NadiaPluginContext ctx = resolveContext();
            if (projectDir == null && ctx != null) {
                projectDir = ctx.getActiveProjectDir().orElse(null);
            }
            if (projectDir == null) {
                projectDir = (doc.getSourcePath() != null && doc.getSourcePath().getParent() != null)
                        ? doc.getSourcePath().getParent()
                        : Path.of(System.getProperty("user.home"), ".nadia", "session");
            }

            Path saved = GedcomReportService.saveReportToProject(doc, targetId, type, gens, notes, projectDir);
            if (ctx != null) {
                ctx.openFile(saved.toFile());
            }
            return "Generated " + type.name().toLowerCase(Locale.ROOT) + " report for "
                    + doc.getPerson(targetId).displayFullName() + " (" + targetId + ") and saved to: "
                    + saved.toAbsolutePath();
        } catch (Exception e) {
            return "Error generating genealogy report: " + e.getMessage();
        }
    }

    @NadiaTool(
            name = "ingestGedcomToRag",
            description = "Ingests the entire active GEDCOM tree (overview, all individuals with parent/grandparent/sibling/spouse/child/grandchild connectivity, and all family units) into Nadia's RAG vector database.",
            riskLevel = ToolRiskLevel.LOCAL_MUTATION
    )
    public String ingestGedcomToRag() {
        try {
            GedcomDocument doc = resolveService().getActiveDocument();
            if (doc == null || doc.getIndividuals().isEmpty()) {
                return "No active GEDCOM data loaded. Call readGedcomFile first.";
            }
            NadiaPluginContext ctx = resolveContext();
            if (ctx == null) {
                return "Nadia plugin context is unavailable for RAG ingestion.";
            }
            GedcomRagIngestionService.IngestionResult res = GedcomRagIngestionService.ingestDocument(doc, ctx, null);
            return String.format("Ingested %d / %d connected genealogy documents into RAG (%d individuals, %d families + tree overview).",
                    res.ingestedDocuments(), res.totalDocuments(), res.individualsCount(), res.familiesCount());
        } catch (Exception e) {
            return "Error ingesting GEDCOM into RAG: " + e.getMessage();
        }
    }

    @NadiaTool(
            name = "analyzeGedcomTree",
            description = "Runs a full Genealogist audit on the active GEDCOM tree checking date/timeline anomalies, missing records, disconnected individuals & clusters, place-name issues, and potential duplicates, then saves and opens a Markdown report under the active project.",
            riskLevel = ToolRiskLevel.LOCAL_MUTATION
    )
    public String analyzeGedcomTree() {
        try {
            GedcomDocument doc = resolveService().getActiveDocument();
            if (doc == null || doc.getIndividuals().isEmpty()) {
                return "No active GEDCOM data loaded. Call readGedcomFile first.";
            }
            NadiaPluginContext ctx = resolveContext();
            Path projectDir = null;
            if (doc.getSourcePath() != null) {
                projectDir = GenealogyPlugin.ensureProjectForGedcomFile(doc.getSourcePath()).orElse(null);
            }
            if (projectDir == null && ctx != null) {
                projectDir = ctx.getActiveProjectDir().orElse(null);
            }
            if (projectDir == null) {
                projectDir = (doc.getSourcePath() != null && doc.getSourcePath().getParent() != null)
                        ? doc.getSourcePath().getParent()
                        : Path.of(System.getProperty("user.home"), ".nadia", "session");
            }
            Path report = GedcomAuditService.runFullAnalysisAndSave(doc, ctx, projectDir, null);
            if (ctx != null) {
                ctx.openFile(report.toFile());
            }
            return "Genealogist analysis report saved and opened: " + report.toAbsolutePath();
        } catch (Exception e) {
            return "Error analyzing GEDCOM tree: " + e.getMessage();
        }
    }

    private static String autoSaveQuietly(GedcomService svc) {
        try {
            if (svc.saveActiveIfBacked()) {
                return " Saved back to " + svc.getActiveDocument().getSourcePath().getFileName() + ".";
            }
            return "";
        } catch (Exception e) {
            return " (Warning: auto-save failed: " + e.getMessage() + ")";
        }
    }

    private Path resolvePath(String filePath) {
        Path p = Path.of(filePath.trim());
        if (p.isAbsolute()) {
            return p;
        }
        NadiaPluginContext ctx = resolveContext();
        if (ctx != null && ctx.getActiveProjectDir().isPresent()) {
            return ctx.getActiveProjectDir().get().resolve(filePath.trim()).normalize();
        }
        return p.toAbsolutePath();
    }

    private static String formatPersonList(List<GedcomPerson> people) {
        if (people.isEmpty()) return "None";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < people.size(); i++) {
            if (i > 0) sb.append(", ");
            GedcomPerson p = people.get(i);
            sb.append(p.displayFullName()).append(" (").append(p.getId()).append(")");
        }
        return sb.toString();
    }
}
