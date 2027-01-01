package com.nadia.plugin.genealogy.service;

import com.nadia.plugin.genealogy.model.GedcomDocument;
import com.nadia.plugin.genealogy.model.GedcomFact;
import com.nadia.plugin.genealogy.model.GedcomFamily;
import com.nadia.plugin.genealogy.model.GedcomPerson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Full-featured GEDCOM (5.5.1 / 7.0) reader, writer, and active-document state manager
 * shared between the Genealogy UI view and AI tools.
 */
public class GedcomService {

    private static final Logger logger = LoggerFactory.getLogger(GedcomService.class);
    private static final Pattern LINE_PATTERN = Pattern.compile("^\\s*(\\d+)\\s+(?:(@[^@]+@)\\s+)?([A-Za-z0-9_]+)(?:\\s+(.*))?$");
    private static final Pattern SURNAME_SLASH = Pattern.compile("/([^/]*)/");
    private static final Set<String> FACT_TAGS = Set.of(
            "OCCU", "RESI", "EDUC", "CENS", "BAPM", "CHR", "EMIG", "IMMI",
            "NATU", "MILT", "RELI", "PROB", "WILL", "EVEN", "TITL", "DSCR", "PROP"
    );

    private volatile GedcomDocument activeDocument = new GedcomDocument();
    private final List<Runnable> changeListeners = new CopyOnWriteArrayList<>();

    public GedcomDocument getActiveDocument() {
        return activeDocument;
    }

    public void setActiveDocument(GedcomDocument doc) {
        setActiveDocument(doc, true);
    }

    public void setActiveDocument(GedcomDocument doc, boolean notify) {
        this.activeDocument = doc != null ? doc : new GedcomDocument();
        if (notify) {
            notifyListeners();
        }
    }

    public void addChangeListener(Runnable listener) {
        if (listener != null) {
            changeListeners.add(listener);
        }
    }

    public void removeChangeListener(Runnable listener) {
        changeListeners.remove(listener);
    }

    public void notifyListeners() {
        for (Runnable r : changeListeners) {
            try {
                r.run();
            } catch (Exception ignored) {
                // Keep UI listeners isolated
            }
        }
    }

    /**
     * Loads and parses a GEDCOM ({@code .ged}) file from disk and sets it as the active document.
     *
     * @param filePath path to {@code .ged} file
     * @return parsed {@link GedcomDocument}
     * @throws IOException if reading fails
     */
    public GedcomDocument loadFile(Path filePath) throws IOException {
        return loadFile(filePath, null, true);
    }

    /**
     * Loads and parses a GEDCOM ({@code .ged}) file from disk with live progress updates,
     * setting it as the active document once parsed.
     *
     * @param filePath         path to {@code .ged} file
     * @param progressCallback optional callback receiving {@code (progress 0.0..1.0, statusMessage)}
     * @return parsed {@link GedcomDocument}
     * @throws IOException if reading fails
     */
    public GedcomDocument loadFile(Path filePath, BiConsumer<Double, String> progressCallback) throws IOException {
        return loadFile(filePath, progressCallback, true);
    }

    /**
     * Loads and parses a GEDCOM ({@code .ged}) file from disk with live progress updates.
     *
     * @param filePath         path to {@code .ged} file
     * @param progressCallback optional callback receiving {@code (progress 0.0..1.0, statusMessage)}
     * @param notifyListeners  whether to immediately notify UI listeners (pass {@code false} when the caller refreshes on FX thread)
     * @return parsed {@link GedcomDocument}
     * @throws IOException if reading fails
     */
    public GedcomDocument loadFile(Path filePath, BiConsumer<Double, String> progressCallback, boolean notifyListeners) throws IOException {
        reportProgress(progressCallback, 0.05, "Reading " + filePath.getFileName() + "...");
        String raw = Files.readString(filePath, StandardCharsets.UTF_8);
        if (raw.startsWith("\uFEFF")) {
            raw = raw.substring(1);
        }
        GedcomDocument doc = parse(raw, filePath, progressCallback);
        reportProgress(progressCallback, 0.98,
                String.format("Preparing view — People: %,d | Families: %,d",
                        doc.getIndividuals().size(), doc.getFamilies().size()));
        setActiveDocument(doc, notifyListeners);
        reportProgress(progressCallback, 1.0,
                String.format("Loaded — People: %,d | Families: %,d",
                        doc.getIndividuals().size(), doc.getFamilies().size()));
        logger.info("[GedcomService] Loaded {} ({} individuals, {} families)",
                filePath, doc.getIndividuals().size(), doc.getFamilies().size());
        return doc;
    }

    /**
     * Serializes and writes a {@link GedcomDocument} to disk as UTF-8 GEDCOM 5.5.1.
     *
     * @param doc        document to write
     * @param targetPath output {@code .ged} path
     * @throws IOException if writing fails
     */
    public void saveFile(GedcomDocument doc, Path targetPath) throws IOException {
        if (targetPath.getParent() != null) {
            Files.createDirectories(targetPath.getParent());
        }
        String content = serialize(doc);
        Files.writeString(targetPath, content, StandardCharsets.UTF_8);
        doc.setSourcePath(targetPath);
        notifyListeners();
        logger.info("[GedcomService] Saved {} ({} individuals, {} families)",
                targetPath, doc.getIndividuals().size(), doc.getFamilies().size());
    }

    /**
     * Automatically persists the active {@link GedcomDocument} back to its backing
     * {@code .ged} file on disk if one is set, then notifies listeners.
     *
     * @return {@code true} if the document was saved to disk, {@code false} if no backing file is set yet
     * @throws IOException if writing to disk fails
     */
    public boolean saveActiveIfBacked() throws IOException {
        GedcomDocument doc = this.activeDocument;
        if (doc != null && doc.getSourcePath() != null) {
            saveFile(doc, doc.getSourcePath());
            return true;
        }
        notifyListeners();
        return false;
    }

    /**
     * Parses raw GEDCOM text into a {@link GedcomDocument}.
     *
     * @param gedcomText raw GEDCOM content
     * @param sourcePath optional originating file path
     * @return parsed {@link GedcomDocument}
     */
    public GedcomDocument parse(String gedcomText, Path sourcePath) {
        return parse(gedcomText, sourcePath, null);
    }

    /**
     * Parses raw GEDCOM text into a {@link GedcomDocument} while reporting progress.
     *
     * @param gedcomText       raw GEDCOM content
     * @param sourcePath       optional originating file path
     * @param progressCallback optional callback receiving {@code (progress 0.0..1.0, statusMessage)}
     * @return parsed {@link GedcomDocument}
     */
    public GedcomDocument parse(String gedcomText, Path sourcePath, BiConsumer<Double, String> progressCallback) {
        GedcomDocument doc = new GedcomDocument();
        doc.setSourcePath(sourcePath);
        if (gedcomText == null || gedcomText.isBlank()) {
            reportProgress(progressCallback, 1.0, "Empty GEDCOM document");
            return doc;
        }

        Map<String, String> noteRecords = new LinkedHashMap<>();
        Map<String, String> sourceRecords = new LinkedHashMap<>();
        List<GedcomNode> roots = parseTree(gedcomText, progressCallback);

        // Pass 1: collect top-level NOTE and SOUR lookup tables
        int totalRoots = Math.max(1, roots.size());
        int pass1Step = Math.max(1, totalRoots / 20);
        for (int i = 0; i < roots.size(); i++) {
            GedcomNode root = roots.get(i);
            if ("NOTE".equals(root.tag) && !root.xref.isEmpty()) {
                noteRecords.put(root.xref, collectTextWithContinuations(root));
            } else if ("SOUR".equals(root.tag) && !root.xref.isEmpty()) {
                String title = findFirstChildValue(root, "TITL");
                String auth = findFirstChildValue(root, "AUTH");
                String summary = !title.isEmpty() ? title : root.value;
                if (!auth.isEmpty()) summary = summary + " — " + auth;
                sourceRecords.put(root.xref, summary.isBlank() ? root.xref : summary);
            }
            if (i % pass1Step == 0 || i == roots.size() - 1) {
                double pct = 0.56 + (0.04 * (i + 1) / totalRoots);
                reportProgress(progressCallback, pct,
                        String.format("Indexing notes & sources — Notes: %,d | Sources: %,d",
                                noteRecords.size(), sourceRecords.size()));
            }
        }

        // Pass 2: parse INDI and FAM records with live running counts
        int reportStep = Math.max(1, totalRoots / 40);
        for (int i = 0; i < roots.size(); i++) {
            GedcomNode root = roots.get(i);
            if ("INDI".equals(root.tag) && !root.xref.isEmpty()) {
                GedcomPerson p = parseIndividual(root, noteRecords, sourceRecords);
                doc.getIndividuals().put(p.getId(), p);
            } else if ("FAM".equals(root.tag) && !root.xref.isEmpty()) {
                GedcomFamily f = parseFamily(root, noteRecords, sourceRecords);
                doc.getFamilies().put(f.getId(), f);
            }
            if (i % reportStep == 0 || i == roots.size() - 1) {
                double pct = 0.60 + (0.30 * (i + 1) / totalRoots);
                reportProgress(progressCallback, pct,
                        String.format("Parsing records (%,d / %,d) — People: %,d | Families: %,d | Notes: %,d | Sources: %,d",
                                i + 1, totalRoots,
                                doc.getIndividuals().size(), doc.getFamilies().size(),
                                noteRecords.size(), sourceRecords.size()));
            }
        }

        // Pass 3: reconcile bidirectional FAM <-> INDI references in case one side omitted FAMC/FAMS
        int totalFams = Math.max(1, doc.getFamilies().size());
        int famStep = Math.max(1, totalFams / 20);
        int famIdx = 0;
        for (GedcomFamily f : doc.getFamilies().values()) {
            GedcomPerson h = doc.getPerson(f.getHusbandId());
            if (h != null) h.getFamsIds().add(f.getId());
            GedcomPerson w = doc.getPerson(f.getWifeId());
            if (w != null) w.getFamsIds().add(f.getId());
            for (String cid : f.getChildIds()) {
                GedcomPerson c = doc.getPerson(cid);
                if (c != null) c.getFamcIds().add(f.getId());
            }
            famIdx++;
            if (famIdx % famStep == 0 || famIdx == doc.getFamilies().size()) {
                double pct = 0.90 + (0.08 * famIdx / totalFams);
                reportProgress(progressCallback, pct,
                        String.format("Linking families (%,d / %,d) — People: %,d | Families: %,d",
                                famIdx, doc.getFamilies().size(),
                                doc.getIndividuals().size(), doc.getFamilies().size()));
            }
        }
        return doc;
    }

    /**
     * Serializes a {@link GedcomDocument} into standards-compliant GEDCOM 5.5.1 text.
     *
     * @param doc document to serialize
     * @return GEDCOM string
     */
    public String serialize(GedcomDocument doc) {
        StringBuilder sb = new StringBuilder();
        String today = LocalDate.now().format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)).toUpperCase(Locale.ENGLISH);

        sb.append("0 HEAD\n");
        sb.append("1 SOUR NADIA_GENEALOGY\n");
        sb.append("2 NAME N.A.D.I.A. Genealogy Plugin\n");
        sb.append("2 VERS 1.0\n");
        sb.append("1 DATE ").append(today).append("\n");
        sb.append("1 GEDC\n");
        sb.append("2 VERS 5.5.1\n");
        sb.append("2 FORM LINEAGE-LINKED\n");
        sb.append("1 CHAR UTF-8\n");

        for (GedcomPerson p : doc.getIndividuals().values()) {
            sb.append("0 ").append(p.getId()).append(" INDI\n");
            sb.append("1 NAME ").append(p.toGedcomNameValue()).append("\n");
            if (!p.getGivenName().isBlank()) sb.append("2 GIVN ").append(p.getGivenName()).append("\n");
            if (!p.getSurname().isBlank()) sb.append("2 SURN ").append(p.getSurname()).append("\n");
            if (!p.getSuffix().isBlank()) sb.append("2 NSFX ").append(p.getSuffix()).append("\n");
            if (!p.getTitle().isBlank()) sb.append("1 TITL ").append(p.getTitle()).append("\n");
            sb.append("1 SEX ").append(p.getSex().isBlank() ? "U" : p.getSex()).append("\n");

            if (!p.getBirthDate().isBlank() || !p.getBirthPlace().isBlank()) {
                sb.append("1 BIRT\n");
                if (!p.getBirthDate().isBlank()) sb.append("2 DATE ").append(p.getBirthDate()).append("\n");
                if (!p.getBirthPlace().isBlank()) sb.append("2 PLAC ").append(p.getBirthPlace()).append("\n");
            }
            if (!p.getDeathDate().isBlank() || !p.getDeathPlace().isBlank()) {
                sb.append("1 DEAT\n");
                if (!p.getDeathDate().isBlank()) sb.append("2 DATE ").append(p.getDeathDate()).append("\n");
                if (!p.getDeathPlace().isBlank()) sb.append("2 PLAC ").append(p.getDeathPlace()).append("\n");
            }
            if (!p.getBurialDate().isBlank() || !p.getBurialPlace().isBlank()) {
                sb.append("1 BURI\n");
                if (!p.getBurialDate().isBlank()) sb.append("2 DATE ").append(p.getBurialDate()).append("\n");
                if (!p.getBurialPlace().isBlank()) sb.append("2 PLAC ").append(p.getBurialPlace()).append("\n");
            }

            for (GedcomFact fact : p.getFacts()) {
                String tag = fact.getTag().isBlank() ? "EVEN" : fact.getTag();
                sb.append("1 ").append(tag);
                if (!fact.getValue().isBlank()) sb.append(' ').append(sanitizeSingleLine(fact.getValue()));
                sb.append("\n");
                if (!fact.getType().isBlank()) sb.append("2 TYPE ").append(sanitizeSingleLine(fact.getType())).append("\n");
                if (!fact.getDate().isBlank()) sb.append("2 DATE ").append(sanitizeSingleLine(fact.getDate())).append("\n");
                if (!fact.getPlace().isBlank()) sb.append("2 PLAC ").append(sanitizeSingleLine(fact.getPlace())).append("\n");
                if (!fact.getNote().isBlank()) appendMultilineTag(sb, 2, "NOTE", fact.getNote());
                if (!fact.getSource().isBlank()) sb.append("2 SOUR ").append(sanitizeSingleLine(fact.getSource())).append("\n");
            }

            for (String note : p.getNotes()) {
                if (note != null && !note.isBlank()) {
                    appendMultilineTag(sb, 1, "NOTE", note);
                }
            }
            for (String src : p.getSources()) {
                if (src != null && !src.isBlank()) {
                    sb.append("1 SOUR ").append(sanitizeSingleLine(src)).append("\n");
                }
            }
            for (String famc : p.getFamcIds()) {
                sb.append("1 FAMC ").append(famc).append("\n");
            }
            for (String fams : p.getFamsIds()) {
                sb.append("1 FAMS ").append(fams).append("\n");
            }
        }

        for (GedcomFamily f : doc.getFamilies().values()) {
            sb.append("0 ").append(f.getId()).append(" FAM\n");
            if (!f.getHusbandId().isBlank()) sb.append("1 HUSB ").append(f.getHusbandId()).append("\n");
            if (!f.getWifeId().isBlank()) sb.append("1 WIFE ").append(f.getWifeId()).append("\n");
            for (String cid : f.getChildIds()) {
                sb.append("1 CHIL ").append(cid).append("\n");
            }
            if (!f.getMarriageDate().isBlank() || !f.getMarriagePlace().isBlank()) {
                sb.append("1 MARR\n");
                if (!f.getMarriageDate().isBlank()) sb.append("2 DATE ").append(f.getMarriageDate()).append("\n");
                if (!f.getMarriagePlace().isBlank()) sb.append("2 PLAC ").append(f.getMarriagePlace()).append("\n");
            }
            if (!f.getDivorceDate().isBlank()) {
                sb.append("1 DIV\n");
                sb.append("2 DATE ").append(f.getDivorceDate()).append("\n");
            }
            for (String note : f.getNotes()) {
                if (note != null && !note.isBlank()) appendMultilineTag(sb, 1, "NOTE", note);
            }
            for (String src : f.getSources()) {
                if (src != null && !src.isBlank()) sb.append("1 SOUR ").append(sanitizeSingleLine(src)).append("\n");
            }
        }

        sb.append("0 TRLR\n");
        return sb.toString();
    }

    private static GedcomPerson parseIndividual(GedcomNode root, Map<String, String> noteRecords, Map<String, String> sourceRecords) {
        GedcomPerson p = new GedcomPerson(root.xref);
        boolean primaryNameParsed = false;

        for (GedcomNode child : root.children) {
            switch (child.tag) {
                case "NAME" -> {
                    if (!primaryNameParsed) {
                        parseName(child, p);
                        primaryNameParsed = true;
                    }
                }
                case "SEX" -> p.setSex(child.value);
                case "TITL" -> {
                    if (p.getTitle().isBlank()) p.setTitle(child.value);
                    else p.getFacts().add(parseFactNode(child, noteRecords, sourceRecords));
                }
                case "BIRT" -> {
                    p.setBirthDate(findFirstChildValue(child, "DATE"));
                    p.setBirthPlace(findFirstChildValue(child, "PLAC"));
                }
                case "DEAT" -> {
                    p.setDeathDate(findFirstChildValue(child, "DATE"));
                    p.setDeathPlace(findFirstChildValue(child, "PLAC"));
                }
                case "BURI" -> {
                    p.setBurialDate(findFirstChildValue(child, "DATE"));
                    p.setBurialPlace(findFirstChildValue(child, "PLAC"));
                }
                case "FAMC" -> {
                    if (!child.value.isBlank()) p.getFamcIds().add(child.value.trim());
                }
                case "FAMS" -> {
                    if (!child.value.isBlank()) p.getFamsIds().add(child.value.trim());
                }
                case "NOTE" -> {
                    String note = resolveNote(child, noteRecords);
                    if (!note.isBlank()) p.getNotes().add(note);
                }
                case "SOUR" -> {
                    String src = resolveSource(child, sourceRecords);
                    if (!src.isBlank()) p.getSources().add(src);
                }
                default -> {
                    if (FACT_TAGS.contains(child.tag)) {
                        p.getFacts().add(parseFactNode(child, noteRecords, sourceRecords));
                    }
                }
            }
        }
        return p;
    }

    private static GedcomFamily parseFamily(GedcomNode root, Map<String, String> noteRecords, Map<String, String> sourceRecords) {
        GedcomFamily f = new GedcomFamily(root.xref);
        for (GedcomNode child : root.children) {
            switch (child.tag) {
                case "HUSB" -> f.setHusbandId(child.value);
                case "WIFE" -> f.setWifeId(child.value);
                case "CHIL" -> {
                    if (!child.value.isBlank()) f.getChildIds().add(child.value.trim());
                }
                case "MARR" -> {
                    f.setMarriageDate(findFirstChildValue(child, "DATE"));
                    f.setMarriagePlace(findFirstChildValue(child, "PLAC"));
                }
                case "DIV" -> f.setDivorceDate(findFirstChildValue(child, "DATE"));
                case "NOTE" -> {
                    String note = resolveNote(child, noteRecords);
                    if (!note.isBlank()) f.getNotes().add(note);
                }
                case "SOUR" -> {
                    String src = resolveSource(child, sourceRecords);
                    if (!src.isBlank()) f.getSources().add(src);
                }
                default -> {}
            }
        }
        return f;
    }

    private static GedcomFact parseFactNode(GedcomNode node, Map<String, String> noteRecords, Map<String, String> sourceRecords) {
        String type = findFirstChildValue(node, "TYPE");
        String date = findFirstChildValue(node, "DATE");
        String place = findFirstChildValue(node, "PLAC");
        String note = "";
        String source = "";
        for (GedcomNode c : node.children) {
            if ("NOTE".equals(c.tag) && note.isEmpty()) note = resolveNote(c, noteRecords);
            if ("SOUR".equals(c.tag) && source.isEmpty()) source = resolveSource(c, sourceRecords);
        }
        return new GedcomFact(node.tag, type, node.value, date, place, note, source);
    }

    private static void parseName(GedcomNode nameNode, GedcomPerson p) {
        String givn = findFirstChildValue(nameNode, "GIVN");
        String surn = findFirstChildValue(nameNode, "SURN");
        String nsfx = findFirstChildValue(nameNode, "NSFX");

        String raw = nameNode.value;
        if (surn.isBlank() && raw != null) {
            Matcher m = SURNAME_SLASH.matcher(raw);
            if (m.find()) {
                surn = m.group(1).trim();
                String before = raw.substring(0, m.start()).trim();
                String after = raw.substring(m.end()).trim();
                if (givn.isBlank()) givn = before;
                if (nsfx.isBlank()) nsfx = after;
            } else if (givn.isBlank()) {
                String trimmed = raw.trim();
                int lastSpace = trimmed.lastIndexOf(' ');
                if (lastSpace > 0) {
                    givn = trimmed.substring(0, lastSpace).trim();
                    surn = trimmed.substring(lastSpace + 1).trim();
                } else {
                    givn = trimmed;
                }
            }
        }
        p.setGivenName(givn);
        p.setSurname(surn);
        if (!nsfx.isBlank()) p.setSuffix(nsfx);
    }

    private static String resolveNote(GedcomNode node, Map<String, String> noteRecords) {
        if (node.value.startsWith("@") && node.value.endsWith("@") && noteRecords.containsKey(node.value)) {
            return noteRecords.get(node.value);
        }
        return collectTextWithContinuations(node);
    }

    private static String resolveSource(GedcomNode node, Map<String, String> sourceRecords) {
        String base = (node.value.startsWith("@") && node.value.endsWith("@") && sourceRecords.containsKey(node.value))
                ? sourceRecords.get(node.value)
                : node.value;
        String page = findFirstChildValue(node, "PAGE");
        return page.isBlank() ? base : (base + " (" + page + ")");
    }

    private static String collectTextWithContinuations(GedcomNode node) {
        StringBuilder sb = new StringBuilder(node.value);
        for (GedcomNode c : node.children) {
            if ("CONT".equals(c.tag)) {
                sb.append('\n').append(c.value);
            } else if ("CONC".equals(c.tag)) {
                sb.append(c.value);
            }
        }
        return sb.toString().trim();
    }

    private static String findFirstChildValue(GedcomNode parent, String tag) {
        for (GedcomNode c : parent.children) {
            if (tag.equals(c.tag)) {
                return collectTextWithContinuations(c);
            }
        }
        return "";
    }

    private static void appendMultilineTag(StringBuilder sb, int level, String tag, String text) {
        String[] lines = text.replace("\r\n", "\n").split("\n", -1);
        sb.append(level).append(' ').append(tag).append(' ').append(lines[0]).append('\n');
        for (int i = 1; i < lines.length; i++) {
            sb.append(level + 1).append(" CONT ").append(lines[i]).append('\n');
        }
    }

    private static String sanitizeSingleLine(String s) {
        return s.replace("\r\n", " ").replace('\n', ' ').trim();
    }

    private static List<GedcomNode> parseTree(String text, BiConsumer<Double, String> progressCallback) {
        List<GedcomNode> roots = new ArrayList<>();
        List<GedcomNode> stack = new ArrayList<>();

        String[] lines = text.replace("\r\n", "\n").split("\n");
        int totalLines = Math.max(1, lines.length);
        int reportStep = Math.max(200, totalLines / 40);
        int recordCount = 0;

        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (i % reportStep == 0 || i == lines.length - 1) {
                double pct = 0.12 + (0.44 * (i + 1) / totalLines);
                reportProgress(progressCallback, pct,
                        String.format("Scanning lines (%,d / %,d) — Top-level records: %,d",
                                i + 1, totalLines, recordCount));
            }
            if (line.isBlank()) continue;
            Matcher m = LINE_PATTERN.matcher(line);
            if (!m.matches()) continue;
            int level = Integer.parseInt(m.group(1));
            String xref = m.group(2) != null ? m.group(2).trim() : "";
            String tag = m.group(3).trim().toUpperCase(Locale.ROOT);
            String val = m.group(4) != null ? m.group(4).trim() : "";

            GedcomNode node = new GedcomNode(level, xref, tag, val);
            while (!stack.isEmpty() && stack.getLast().level >= level) {
                stack.removeLast();
            }
            if (stack.isEmpty()) {
                roots.add(node);
                recordCount++;
            } else {
                stack.getLast().children.add(node);
            }
            stack.add(node);
        }
        return roots;
    }

    private static void reportProgress(BiConsumer<Double, String> callback, double progress, String message) {
        if (callback != null) {
            callback.accept(Math.max(0.0, Math.min(1.0, progress)), message);
        }
    }

    private static final class GedcomNode {
        final int level;
        final String xref;
        final String tag;
        final String value;
        final List<GedcomNode> children = new ArrayList<>();

        GedcomNode(int level, String xref, String tag, String value) {
            this.level = level;
            this.xref = xref;
            this.tag = tag;
            this.value = value;
        }
    }
}
