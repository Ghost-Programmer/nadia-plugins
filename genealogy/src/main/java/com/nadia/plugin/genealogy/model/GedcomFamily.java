package com.nadia.plugin.genealogy.model;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Mutable domain model for a GEDCOM Family ({@code FAM}) record linking spouses and children.
 */
public class GedcomFamily {

    private String id;
    private String husbandId = "";
    private String wifeId = "";
    private final Set<String> childIds = new LinkedHashSet<>();
    private String marriageDate = "";
    private String marriagePlace = "";
    private String divorceDate = "";
    private final List<String> notes = new ArrayList<>();
    private final List<String> sources = new ArrayList<>();

    public GedcomFamily(String id) {
        this.id = id != null ? id.trim() : "";
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = nonNull(id); }

    public String getHusbandId() { return husbandId; }
    public void setHusbandId(String husbandId) { this.husbandId = nonNull(husbandId); }

    public String getWifeId() { return wifeId; }
    public void setWifeId(String wifeId) { this.wifeId = nonNull(wifeId); }

    public Set<String> getChildIds() { return childIds; }

    public String getMarriageDate() { return marriageDate; }
    public void setMarriageDate(String marriageDate) { this.marriageDate = nonNull(marriageDate); }

    public String getMarriagePlace() { return marriagePlace; }
    public void setMarriagePlace(String marriagePlace) { this.marriagePlace = nonNull(marriagePlace); }

    public String getDivorceDate() { return divorceDate; }
    public void setDivorceDate(String divorceDate) { this.divorceDate = nonNull(divorceDate); }

    public List<String> getNotes() { return notes; }
    public List<String> getSources() { return sources; }

    private static String nonNull(String s) {
        return s != null ? s.trim() : "";
    }
}
