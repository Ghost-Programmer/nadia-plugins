package com.nadia.plugin.genealogy.model;

/**
 * Represents an event or biographical fact attached to a GEDCOM individual or family
 * (for example, {@code OCCU}, {@code RESI}, {@code EDUC}, {@code CENS}, {@code BAPM},
 * {@code MILT}, {@code EMIG}, {@code IMMI}, {@code NATU}, or custom {@code EVEN}).
 */
public class GedcomFact {

    private String tag;
    private String type;
    private String value;
    private String date;
    private String place;
    private String note;
    private String source;

    public GedcomFact() {
        this("EVEN", "", "", "", "", "", "");
    }

    public GedcomFact(String tag, String type, String value, String date, String place, String note, String source) {
        this.tag = nonNull(tag).toUpperCase();
        this.type = nonNull(type);
        this.value = nonNull(value);
        this.date = nonNull(date);
        this.place = nonNull(place);
        this.note = nonNull(note);
        this.source = nonNull(source);
    }

    public String getTag() { return tag; }
    public void setTag(String tag) { this.tag = nonNull(tag).toUpperCase(); }

    public String getType() { return type; }
    public void setType(String type) { this.type = nonNull(type); }

    public String getValue() { return value; }
    public void setValue(String value) { this.value = nonNull(value); }

    public String getDate() { return date; }
    public void setDate(String date) { this.date = nonNull(date); }

    public String getPlace() { return place; }
    public void setPlace(String place) { this.place = nonNull(place); }

    public String getNote() { return note; }
    public void setNote(String note) { this.note = nonNull(note); }

    public String getSource() { return source; }
    public void setSource(String source) { this.source = nonNull(source); }

    /**
     * Returns a concise human-readable label for this fact/event.
     *
     * @return display label
     */
    public String displayLabel() {
        String base = switch (tag) {
            case "OCCU" -> "Occupation";
            case "RESI" -> "Residence";
            case "EDUC" -> "Education";
            case "CENS" -> "Census";
            case "BAPM" -> "Baptism";
            case "CHR" -> "Christening";
            case "EMIG" -> "Emigration";
            case "IMMI" -> "Immigration";
            case "NATU" -> "Naturalization";
            case "MILT" -> "Military Service";
            case "RELI" -> "Religion";
            case "PROB" -> "Probate";
            case "WILL" -> "Will";
            case "EVEN" -> type.isBlank() ? "Event" : type;
            default -> type.isBlank() ? tag : tag + " (" + type + ")";
        };
        if (!type.isBlank() && !tag.equals("EVEN")) {
            return base + " (" + type + ")";
        }
        return base;
    }

    private static String nonNull(String s) {
        return s != null ? s.trim() : "";
    }
}
