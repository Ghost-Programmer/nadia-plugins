package com.nadia.plugin.music.service;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Pure-Java converter translating MusicXML ({@code .musicxml}, {@code .xml}, or compressed {@code .mxl})
 * files exported by Audiveris OMR into valid, playable ABC Notation (version 2.1).
 *
 * <p>Supports single- and multi-part scores ({@code V:1}, {@code V:2}, ...), key signatures
 * ({@code <fifths>}/{@code <mode>}), time signatures ({@code <beats>}/{@code <beat-type>}),
 * clefs, General MIDI instrument programs ({@code <midi-program>}), chords ({@code <chord/>}),
 * rests, accidentals, ties, and exact rational note durations relative to {@code L:1/8}.</p>
 */
public final class MusicXmlToAbcConverter {

    /**
     * Private utility constructor.
     */
    private MusicXmlToAbcConverter() {
        // Utility class
    }

    /**
     * Converts a MusicXML file ({@code .mxl}, {@code .musicxml}, or {@code .xml}) on disk to ABC Notation.
     *
     * @param musicXmlFile        path to the MusicXML file
     * @param fallbackTitle       title fallback when {@code <work-title>} / {@code <movement-title>} is absent
     * @param midiProgramOverride optional 0-based GM instrument override ({@code 0..127}), or {@code null}
     * @return valid ABC Notation (v2.1) string
     * @throws IOException if the file cannot be read or parsed
     */
    public static String convertFile(Path musicXmlFile, String fallbackTitle, Integer midiProgramOverride)
            throws IOException {
        if (musicXmlFile == null || !Files.isRegularFile(musicXmlFile)) {
            throw new IOException("MusicXML file not found: " + musicXmlFile);
        }
        String name = musicXmlFile.getFileName().toString().toLowerCase(Locale.ROOT);
        byte[] xmlBytes = name.endsWith(".mxl")
                ? extractScoreXmlFromMxl(musicXmlFile)
                : Files.readAllBytes(musicXmlFile);
        return convertXmlBytes(xmlBytes, fallbackTitle, midiProgramOverride);
    }

    /**
     * Converts raw MusicXML UTF-8 XML text into ABC Notation.
     *
     * @param xmlText             raw MusicXML document text
     * @param fallbackTitle       fallback title if none is present in XML
     * @param midiProgramOverride optional 0-based GM instrument override ({@code 0..127}), or {@code null}
     * @return valid ABC Notation (v2.1) string
     * @throws IOException if XML parsing fails
     */
    public static String convertXmlString(String xmlText, String fallbackTitle, Integer midiProgramOverride)
            throws IOException {
        if (xmlText == null || xmlText.isBlank()) {
            throw new IOException("MusicXML content is empty.");
        }
        return convertXmlBytes(xmlText.getBytes(StandardCharsets.UTF_8), fallbackTitle, midiProgramOverride);
    }

    /**
     * Extracts the primary score XML entry from a compressed {@code .mxl} archive.
     */
    private static byte[] extractScoreXmlFromMxl(Path mxlFile) throws IOException {
        byte[] fallbackXml = null;
        String rootFilePath = null;
        Map<String, byte[]> entries = new LinkedHashMap<>();

        try (ZipInputStream zis = new ZipInputStream(Files.newInputStream(mxlFile))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    continue;
                }
                String entryName = entry.getName();
                byte[] data = zis.readAllBytes();
                entries.put(entryName, data);
                if ("META-INF/container.xml".equalsIgnoreCase(entryName)) {
                    rootFilePath = parseContainerRootFile(data);
                } else if (!entryName.toUpperCase(Locale.ROOT).startsWith("META-INF/")
                        && (entryName.toLowerCase(Locale.ROOT).endsWith(".xml")
                        || entryName.toLowerCase(Locale.ROOT).endsWith(".musicxml"))) {
                    if (fallbackXml == null) {
                        fallbackXml = data;
                    }
                }
            }
        }

        if (rootFilePath != null && entries.containsKey(rootFilePath)) {
            return entries.get(rootFilePath);
        }
        if (fallbackXml != null) {
            return fallbackXml;
        }
        throw new IOException("No MusicXML score document found inside .mxl archive: " + mxlFile.getFileName());
    }

    /**
     * Reads {@code full-path} from {@code META-INF/container.xml} inside an {@code .mxl} archive.
     */
    private static String parseContainerRootFile(byte[] containerXml) {
        try {
            Document doc = parseDom(containerXml);
            NodeList roots = doc.getElementsByTagName("rootfile");
            if (roots.getLength() > 0 && roots.item(0) instanceof Element el) {
                String path = el.getAttribute("full-path");
                if (path != null && !path.isBlank()) {
                    return path.trim();
                }
            }
        } catch (Exception ignored) {
            // Fall back to first XML entry
        }
        return null;
    }

    /**
     * Parses MusicXML DOM bytes and emits ABC 2.1 notation.
     */
    private static String convertXmlBytes(byte[] xmlBytes, String fallbackTitle, Integer midiProgramOverride)
            throws IOException {
        Document doc;
        try {
            doc = parseDom(xmlBytes);
        } catch (Exception e) {
            throw new IOException("Failed to parse MusicXML document: " + e.getMessage(), e);
        }

        String title = firstNonBlank(
                textOfFirstTag(doc, "movement-title"),
                textOfFirstTag(doc, "work-title"),
                fallbackTitle,
                "Imported Score"
        );
        String composer = extractComposer(doc);

        // Parse <part-list> metadata (part name & optional <midi-program>)
        Map<String, String> partNames = new LinkedHashMap<>();
        Map<String, Integer> partPrograms = new LinkedHashMap<>();
        NodeList scoreParts = doc.getElementsByTagName("score-part");
        for (int i = 0; i < scoreParts.getLength(); i++) {
            if (scoreParts.item(i) instanceof Element sp) {
                String id = sp.getAttribute("id");
                String name = textOfFirstTag(sp, "part-name");
                if (id != null && !id.isBlank()) {
                    partNames.put(id, name != null && !name.isBlank() ? name.trim() : ("Part " + (i + 1)));
                    String midiProg = textOfFirstTag(sp, "midi-program");
                    if (midiProg != null && !midiProg.isBlank()) {
                        try {
                            // MusicXML midi-program is 1-based (1..128); ABC %%MIDI program is 0-based (0..127)
                            int gm0 = Math.max(0, Math.min(127, Integer.parseInt(midiProg.trim()) - 1));
                            partPrograms.put(id, gm0);
                        } catch (NumberFormatException ignored) {
                            // Ignore malformed program number
                        }
                    }
                }
            }
        }

        NodeList parts = doc.getElementsByTagName("part");
        if (parts.getLength() == 0) {
            throw new IOException("MusicXML contains no <part> elements.");
        }

        // Inspect first part's initial measure attributes for global M:, Q:, K:
        String initialMeter = "4/4";
        String initialKey = "C";
        int initialTempo = 120;
        Element firstPart = (Element) parts.item(0);
        NodeList firstMeasures = firstPart.getElementsByTagName("measure");
        if (firstMeasures.getLength() > 0 && firstMeasures.item(0) instanceof Element m0) {
            Element attr = firstChildElement(m0, "attributes");
            if (attr != null) {
                Element timeEl = firstChildElement(attr, "time");
                if (timeEl != null) {
                    String beats = textOfFirstTag(timeEl, "beats");
                    String beatType = textOfFirstTag(timeEl, "beat-type");
                    if (beats != null && beatType != null && !beats.isBlank() && !beatType.isBlank()) {
                        initialMeter = beats.trim() + "/" + beatType.trim();
                    }
                }
                Element keyEl = firstChildElement(attr, "key");
                if (keyEl != null) {
                    initialKey = fifthsToAbcKey(textOfFirstTag(keyEl, "fifths"), textOfFirstTag(keyEl, "mode"));
                }
            }
            Integer tempoFromMeasure = extractTempoBpm(m0);
            if (tempoFromMeasure != null) {
                initialTempo = tempoFromMeasure;
            }
        }

        StringBuilder abc = new StringBuilder();
        abc.append("X:1\n");
        abc.append("T:").append(sanitizeHeaderValue(title)).append('\n');
        if (composer != null && !composer.isBlank()) {
            abc.append("C:").append(sanitizeHeaderValue(composer)).append('\n');
        }
        abc.append("M:").append(initialMeter).append('\n');
        abc.append("L:1/8\n");
        abc.append("Q:1/4=").append(initialTempo).append('\n');
        abc.append("K:").append(initialKey).append('\n');

        boolean multiPart = parts.getLength() > 1;
        for (int pIdx = 0; pIdx < parts.getLength(); pIdx++) {
            if (!(parts.item(pIdx) instanceof Element partEl)) {
                continue;
            }
            String partId = partEl.getAttribute("id");
            String partName = partNames.getOrDefault(partId, "Voice " + (pIdx + 1));
            int program = midiProgramOverride != null
                    ? Math.max(0, Math.min(127, midiProgramOverride))
                    : partPrograms.getOrDefault(partId, 0);

            String clef = detectInitialClef(partEl);
            if (multiPart) {
                abc.append("V:").append(pIdx + 1)
                        .append(" name=\"").append(sanitizeHeaderValue(partName).replace("\"", "'")).append("\"")
                        .append(" clef=").append(clef).append('\n');
            }
            abc.append("%%MIDI program ").append(program).append('\n');

            String partBody = renderPartMeasures(partEl);
            abc.append(partBody).append('\n');
        }

        return abc.toString().trim();
    }

    /**
     * Renders all {@code <measure>} children of a MusicXML {@code <part>} into ABC measure lines.
     */
    private static String renderPartMeasures(Element partEl) {
        StringBuilder out = new StringBuilder();
        int divisions = 1;
        int measuresOnLine = 0;

        NodeList children = partEl.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            if (!(children.item(i) instanceof Element measure) || !"measure".equals(measure.getTagName())) {
                continue;
            }

            Element attrs = firstChildElement(measure, "attributes");
            if (attrs != null) {
                String divStr = textOfFirstTag(attrs, "divisions");
                if (divStr != null && !divStr.isBlank()) {
                    try {
                        divisions = Math.max(1, Integer.parseInt(divStr.trim()));
                    } catch (NumberFormatException ignored) {
                        // Keep previous divisions
                    }
                }
            }

            List<String> tokens = renderMeasureNotes(measure, divisions);
            if (tokens.isEmpty()) {
                tokens.add("z4");
            }
            out.append(String.join(" ", tokens)).append(" | ");
            measuresOnLine++;
            if (measuresOnLine >= 4) {
                out.append('\n');
                measuresOnLine = 0;
            }
        }
        String body = out.toString().trim();
        if (body.endsWith("|")) {
            body = body.substring(0, body.length() - 1).trim() + " |]";
        }
        return body;
    }

    /**
     * Converts the {@code <note>} elements inside a single MusicXML {@code <measure>} into ABC tokens,
     * grouping simultaneous {@code <chord/>} notes into {@code [CEG]} brackets.
     */
    private static List<String> renderMeasureNotes(Element measure, int divisions) {
        List<String> tokens = new ArrayList<>();
        List<String> pendingChordPitches = new ArrayList<>();
        String pendingChordDuration = "";
        boolean pendingChordTie = false;

        NodeList children = measure.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            if (!(children.item(i) instanceof Element el) || !"note".equals(el.getTagName())) {
                continue;
            }
            // Skip grace notes and secondary voices within the same measure to keep bar beat sums clean
            if (firstChildElement(el, "grace") != null) {
                continue;
            }
            String voiceStr = textOfFirstTag(el, "voice");
            if (voiceStr != null && !voiceStr.isBlank() && !"1".equals(voiceStr.trim())) {
                continue;
            }

            boolean isChordMember = firstChildElement(el, "chord") != null;
            boolean isRest = firstChildElement(el, "rest") != null;
            int durUnits = parseIntOrDefault(textOfFirstTag(el, "duration"), divisions);
            String abcDur = durationToAbcEighths(durUnits, divisions);
            boolean hasTieStart = hasTieStart(el);

            if (isRest) {
                flushChord(tokens, pendingChordPitches, pendingChordDuration, pendingChordTie);
                pendingChordPitches.clear();
                pendingChordDuration = "";
                pendingChordTie = false;
                tokens.add("z" + abcDur);
                continue;
            }

            Element pitchEl = firstChildElement(el, "pitch");
            if (pitchEl == null) {
                continue;
            }
            String abcPitch = pitchToAbc(
                    textOfFirstTag(pitchEl, "step"),
                    parseIntOrDefault(textOfFirstTag(pitchEl, "octave"), 4),
                    parseIntOrDefault(textOfFirstTag(pitchEl, "alter"), 0),
                    textOfFirstTag(el, "accidental")
            );

            if (isChordMember && !pendingChordPitches.isEmpty()) {
                pendingChordPitches.add(abcPitch);
                pendingChordTie = pendingChordTie || hasTieStart;
            } else {
                flushChord(tokens, pendingChordPitches, pendingChordDuration, pendingChordTie);
                pendingChordPitches.clear();
                pendingChordPitches.add(abcPitch);
                pendingChordDuration = abcDur;
                pendingChordTie = hasTieStart;
            }
        }
        flushChord(tokens, pendingChordPitches, pendingChordDuration, pendingChordTie);
        return tokens;
    }

    /** Flushes a buffered single note or simultaneous chord into the measure token list. */
    private static void flushChord(List<String> tokens, List<String> pitches, String duration, boolean tied) {
        if (pitches.isEmpty()) {
            return;
        }
        String token = (pitches.size() == 1)
                ? pitches.get(0) + duration
                : "[" + String.join("", pitches) + "]" + duration;
        if (tied) {
            token = token + "-";
        }
        tokens.add(token);
    }

    /**
     * Converts a MusicXML {@code <pitch>} into an ABC pitch token with accidentals and octave markers.
     */
    static String pitchToAbc(String step, int octave, int alter, String explicitAccidental) {
        if (step == null || step.isBlank()) {
            return "C";
        }
        char upper = Character.toUpperCase(step.trim().charAt(0));
        String acc = "";
        if (explicitAccidental != null && !explicitAccidental.isBlank()) {
            acc = switch (explicitAccidental.trim().toLowerCase(Locale.ROOT)) {
                case "sharp" -> "^";
                case "double-sharp" -> "^^";
                case "flat" -> "_";
                case "flat-flat", "double-flat" -> "__";
                case "natural" -> "=";
                default -> "";
            };
        } else if (alter != 0) {
            acc = switch (alter) {
                case 1 -> "^";
                case 2 -> "^^";
                case -1 -> "_";
                case -2 -> "__";
                default -> "";
            };
        }

        String letter;
        StringBuilder octMods = new StringBuilder();
        if (octave >= 5) {
            letter = String.valueOf(Character.toLowerCase(upper));
            for (int o = 5; o < octave; o++) {
                octMods.append('\'');
            }
        } else {
            letter = String.valueOf(upper);
            for (int o = octave; o < 4; o++) {
                octMods.append(',');
            }
        }
        return acc + letter + octMods;
    }

    /**
     * Converts a MusicXML duration (in {@code divisions} per quarter note) into an ABC duration
     * suffix relative to {@code L:1/8} (2 eighth notes per quarter note).
     */
    static String durationToAbcEighths(int durationUnits, int divisions) {
        if (durationUnits <= 0 || divisions <= 0) {
            return "";
        }
        // Number of eighth-note units = (durationUnits * 2) / divisions
        int num = durationUnits * 2;
        int den = divisions;
        int g = gcd(num, den);
        num /= g;
        den /= g;
        if (num == 1 && den == 1) {
            return "";
        }
        if (den == 1) {
            return String.valueOf(num);
        }
        if (num == 1 && den == 2) {
            return "/";
        }
        return num + "/" + den;
    }

    /**
     * Maps MusicXML {@code <fifths>} ({@code -7..+7}) and {@code <mode>} to an ABC {@code K:} key string.
     */
    static String fifthsToAbcKey(String fifthsStr, String modeStr) {
        int fifths = parseIntOrDefault(fifthsStr, 0);
        boolean minor = modeStr != null && modeStr.trim().toLowerCase(Locale.ROOT).startsWith("min");
        String[] majorKeys = {"Cb", "Gb", "Db", "Ab", "Eb", "Bb", "F", "C", "G", "D", "A", "E", "B", "F#", "C#"};
        String[] minorKeys = {"Abm", "Ebm", "Bbm", "Fm", "Cm", "Gm", "Dm", "Am", "Em", "Bm", "F#m", "C#m", "G#m", "D#m", "A#m"};
        int idx = Math.max(0, Math.min(14, fifths + 7));
        return minor ? minorKeys[idx] : majorKeys[idx];
    }

    /** Detects initial clef ({@code treble}, {@code bass}, {@code alto}) for a part. */
    private static String detectInitialClef(Element partEl) {
        NodeList clefs = partEl.getElementsByTagName("clef");
        if (clefs.getLength() > 0 && clefs.item(0) instanceof Element clefEl) {
            String sign = textOfFirstTag(clefEl, "sign");
            if ("F".equalsIgnoreCase(sign)) {
                return "bass";
            }
            if ("C".equalsIgnoreCase(sign)) {
                return "alto";
            }
        }
        return "treble";
    }

    /** Extracts composer name from {@code <identification><creator type="composer">}. */
    private static String extractComposer(Document doc) {
        NodeList creators = doc.getElementsByTagName("creator");
        for (int i = 0; i < creators.getLength(); i++) {
            if (creators.item(i) instanceof Element el) {
                if ("composer".equalsIgnoreCase(el.getAttribute("type"))) {
                    String txt = el.getTextContent();
                    if (txt != null && !txt.isBlank()) {
                        return txt.trim();
                    }
                }
            }
        }
        return "";
    }

    /** Extracts tempo BPM from {@code <sound tempo="...">} or {@code <per-minute>} inside a measure. */
    private static Integer extractTempoBpm(Element measure) {
        NodeList sounds = measure.getElementsByTagName("sound");
        for (int i = 0; i < sounds.getLength(); i++) {
            if (sounds.item(i) instanceof Element s) {
                String tempo = s.getAttribute("tempo");
                if (tempo != null && !tempo.isBlank()) {
                    try {
                        return Math.max(30, Math.min(300, (int) Math.round(Double.parseDouble(tempo.trim()))));
                    } catch (NumberFormatException ignored) {
                        // Ignore invalid tempo
                    }
                }
            }
        }
        String perMin = textOfFirstTag(measure, "per-minute");
        if (perMin != null && !perMin.isBlank()) {
            try {
                return Math.max(30, Math.min(300, (int) Math.round(Double.parseDouble(perMin.trim()))));
            } catch (NumberFormatException ignored) {
                // Ignore invalid tempo
            }
        }
        return null;
    }

    /** Checks whether a {@code <note>} has {@code <tie type="start"/>}. */
    private static boolean hasTieStart(Element noteEl) {
        NodeList ties = noteEl.getElementsByTagName("tie");
        for (int i = 0; i < ties.getLength(); i++) {
            if (ties.item(i) instanceof Element t && "start".equalsIgnoreCase(t.getAttribute("type"))) {
                return true;
            }
        }
        return false;
    }

    /** Parses XML bytes safely with external DTD/entity loading disabled (XXE-safe). */
    private static Document parseDom(byte[] xmlBytes) throws Exception {
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        dbf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", false);
        dbf.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        dbf.setFeature("http://xml.org/sax/features/external-general-entities", false);
        dbf.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        dbf.setXIncludeAware(false);
        dbf.setExpandEntityReferences(false);
        DocumentBuilder builder = dbf.newDocumentBuilder();
        try (InputStream in = new ByteArrayInputStream(xmlBytes)) {
            return builder.parse(in);
        }
    }

    /** Returns the first direct child element with the specified tag name. */
    private static Element firstChildElement(Element parent, String tag) {
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node n = children.item(i);
            if (n instanceof Element el && tag.equals(el.getTagName())) {
                return el;
            }
        }
        return null;
    }

    /** Returns trimmed text of the first descendant element matching {@code tag}. */
    private static String textOfFirstTag(Document doc, String tag) {
        NodeList nodes = doc.getElementsByTagName(tag);
        if (nodes.getLength() > 0 && nodes.item(0) != null) {
            String t = nodes.item(0).getTextContent();
            return t != null ? t.trim() : null;
        }
        return null;
    }

    /** Returns trimmed text of the first descendant element matching {@code tag}. */
    private static String textOfFirstTag(Element el, String tag) {
        NodeList nodes = el.getElementsByTagName(tag);
        if (nodes.getLength() > 0 && nodes.item(0) != null) {
            String t = nodes.item(0).getTextContent();
            return t != null ? t.trim() : null;
        }
        return null;
    }

    /** Returns the first non-null, non-blank string from {@code candidates}. */
    private static String firstNonBlank(String... candidates) {
        for (String c : candidates) {
            if (c != null && !c.isBlank()) {
                return c.trim();
            }
        }
        return "";
    }

    /** Strips newlines from ABC header field values. */
    private static String sanitizeHeaderValue(String v) {
        return v == null ? "" : v.replaceAll("[\\r\\n]+", " ").trim();
    }

    /** Parses an integer with fallback. */
    private static int parseIntOrDefault(String s, int fallback) {
        if (s == null || s.isBlank()) {
            return fallback;
        }
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** Computes greatest common divisor of two positive integers. */
    private static int gcd(int a, int b) {
        int x = Math.abs(a);
        int y = Math.abs(b);
        while (y != 0) {
            int t = x % y;
            x = y;
            y = t;
        }
        return Math.max(1, x);
    }
}
