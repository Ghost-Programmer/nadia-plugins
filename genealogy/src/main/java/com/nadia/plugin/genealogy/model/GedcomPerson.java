package com.nadia.plugin.genealogy.model;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Mutable domain model for a GEDCOM Individual ({@code INDI}) record.
 */
public class GedcomPerson {

    private static final Pattern YEAR_PATTERN = Pattern.compile("\\b(\\d{4})\\b");

    private String id;
    private String givenName = "";
    private String surname = "";
    private String suffix = "";
    private String title = "";
    private String sex = "U";
    private String birthDate = "";
    private String birthPlace = "";
    private String deathDate = "";
    private String deathPlace = "";
    private String burialDate = "";
    private String burialPlace = "";

    private final List<GedcomFact> facts = new ArrayList<>();
    private final List<String> notes = new ArrayList<>();
    private final List<String> sources = new ArrayList<>();
    private final Set<String> famcIds = new LinkedHashSet<>();
    private final Set<String> famsIds = new LinkedHashSet<>();

    public GedcomPerson(String id) {
        this.id = id != null ? id.trim() : "";
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = nonNull(id); }

    public String getGivenName() { return givenName; }
    public void setGivenName(String givenName) { this.givenName = nonNull(givenName); }

    public String getSurname() { return surname; }
    public void setSurname(String surname) { this.surname = nonNull(surname); }

    public String getSuffix() { return suffix; }
    public void setSuffix(String suffix) { this.suffix = nonNull(suffix); }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = nonNull(title); }

    public String getSex() { return sex; }
    public void setSex(String sex) {
        String s = nonNull(sex).toUpperCase();
        this.sex = (s.equals("M") || s.equals("F") || s.equals("X") || s.equals("U")) ? s : "U";
    }

    public String getBirthDate() { return birthDate; }
    public void setBirthDate(String birthDate) { this.birthDate = nonNull(birthDate); }

    public String getBirthPlace() { return birthPlace; }
    public void setBirthPlace(String birthPlace) { this.birthPlace = nonNull(birthPlace); }

    public String getDeathDate() { return deathDate; }
    public void setDeathDate(String deathDate) { this.deathDate = nonNull(deathDate); }

    public String getDeathPlace() { return deathPlace; }
    public void setDeathPlace(String deathPlace) { this.deathPlace = nonNull(deathPlace); }

    public String getBurialDate() { return burialDate; }
    public void setBurialDate(String burialDate) { this.burialDate = nonNull(burialDate); }

    public String getBurialPlace() { return burialPlace; }
    public void setBurialPlace(String burialPlace) { this.burialPlace = nonNull(burialPlace); }

    public List<GedcomFact> getFacts() { return facts; }
    public List<String> getNotes() { return notes; }
    public List<String> getSources() { return sources; }
    public Set<String> getFamcIds() { return famcIds; }
    public Set<String> getFamsIds() { return famsIds; }

    /**
     * Formats the person's name as {@code Last Name, First Name} for directory listings.
     *
     * @return formatted {@code Last, First} display name
     */
    public String displayLastFirst() {
        String last = surname.isBlank() ? "(Unknown)" : surname;
        String first = givenName.isBlank() ? "" : givenName;
        if (first.isBlank()) {
            return last;
        }
        return last + ", " + first + (suffix.isBlank() ? "" : " " + suffix);
    }

    /**
     * Formats the person's name in natural order ({@code First Last}).
     *
     * @return full display name
     */
    public String displayFullName() {
        StringBuilder sb = new StringBuilder();
        if (!title.isBlank()) sb.append(title).append(' ');
        if (!givenName.isBlank()) sb.append(givenName);
        if (!surname.isBlank()) {
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(surname);
        }
        if (!suffix.isBlank()) {
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(suffix);
        }
        return sb.isEmpty() ? id : sb.toString();
    }

    /**
     * Returns the formatted GEDCOM {@code NAME} line value ({@code Given /Surname/ Suffix}).
     *
     * @return GEDCOM NAME value
     */
    public String toGedcomNameValue() {
        StringBuilder sb = new StringBuilder();
        if (!givenName.isBlank()) sb.append(givenName).append(' ');
        sb.append('/').append(surname).append('/');
        if (!suffix.isBlank()) sb.append(' ').append(suffix);
        return sb.toString().trim();
    }

    public String getBirthYear() { return extractYear(birthDate); }
    public String getDeathYear() { return extractYear(deathDate); }

    /**
     * Returns a compact lifespan string such as {@code 1892 – 1974}, {@code b. 1945}, or {@code —}.
     *
     * @return compact lifespan label
     */
    public String getLifeSpanLabel() {
        String b = getBirthYear();
        String d = getDeathYear();
        if (!b.isEmpty() && !d.isEmpty()) return b + " – " + d;
        if (!b.isEmpty()) return "b. " + b;
        if (!d.isEmpty()) return "d. " + d;
        return "—";
    }

    private static String extractYear(String dateStr) {
        if (dateStr == null || dateStr.isBlank()) return "";
        Matcher m = YEAR_PATTERN.matcher(dateStr);
        return m.find() ? m.group(1) : "";
    }

    private static String nonNull(String s) {
        return s != null ? s.trim() : "";
    }
}
