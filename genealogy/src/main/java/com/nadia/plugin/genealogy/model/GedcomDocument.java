package com.nadia.plugin.genealogy.model;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * In-memory representation of a parsed or newly authored GEDCOM ({@code .ged}) document.
 */
public class GedcomDocument {

    private static final Pattern NUMERIC_ID = Pattern.compile("@[A-Za-z]+(\\d+)@");

    private Path sourcePath;
    private final Map<String, GedcomPerson> individuals = new LinkedHashMap<>();
    private final Map<String, GedcomFamily> families = new LinkedHashMap<>();

    public Path getSourcePath() { return sourcePath; }
    public void setSourcePath(Path sourcePath) { this.sourcePath = sourcePath; }

    public Map<String, GedcomPerson> getIndividuals() { return individuals; }
    public Map<String, GedcomFamily> getFamilies() { return families; }

    public GedcomPerson getPerson(String id) {
        return id != null ? individuals.get(id) : null;
    }

    public GedcomFamily getFamily(String id) {
        return id != null ? families.get(id) : null;
    }

    /**
     * Returns all individuals sorted alphabetically by {@code Last Name, First Name}.
     *
     * @return sorted list of {@link GedcomPerson}
     */
    public List<GedcomPerson> getPeopleSortedLastFirst() {
        List<GedcomPerson> list = new ArrayList<>(individuals.values());
        list.sort(Comparator.comparing(GedcomPerson::displayLastFirst, String.CASE_INSENSITIVE_ORDER));
        return list;
    }

    /**
     * Resolves all known parents of the specified individual across all {@code FAMC} families.
     *
     * @param personId individual ID (e.g., {@code "@I1@"})
     * @return ordered list of parent {@link GedcomPerson} records
     */
    public List<GedcomPerson> getParents(String personId) {
        GedcomPerson p = getPerson(personId);
        if (p == null) return List.of();
        Set<GedcomPerson> parents = new LinkedHashSet<>();
        for (String famId : p.getFamcIds()) {
            GedcomFamily f = getFamily(famId);
            if (f == null) continue;
            GedcomPerson h = getPerson(f.getHusbandId());
            GedcomPerson w = getPerson(f.getWifeId());
            if (h != null) parents.add(h);
            if (w != null) parents.add(w);
        }
        return new ArrayList<>(parents);
    }

    /**
     * Resolves all known spouses of the specified individual across all {@code FAMS} families.
     *
     * @param personId individual ID
     * @return ordered list of spouse {@link GedcomPerson} records
     */
    public List<GedcomPerson> getSpouses(String personId) {
        GedcomPerson p = getPerson(personId);
        if (p == null) return List.of();
        Set<GedcomPerson> spouses = new LinkedHashSet<>();
        for (String famId : p.getFamsIds()) {
            GedcomFamily f = getFamily(famId);
            if (f == null) continue;
            if (personId.equals(f.getHusbandId()) && !f.getWifeId().isBlank()) {
                GedcomPerson w = getPerson(f.getWifeId());
                if (w != null) spouses.add(w);
            } else if (personId.equals(f.getWifeId()) && !f.getHusbandId().isBlank()) {
                GedcomPerson h = getPerson(f.getHusbandId());
                if (h != null) spouses.add(h);
            }
        }
        return new ArrayList<>(spouses);
    }

    /**
     * Resolves all known children of the specified individual across all {@code FAMS} families.
     *
     * @param personId individual ID
     * @return ordered list of child {@link GedcomPerson} records
     */
    public List<GedcomPerson> getChildren(String personId) {
        GedcomPerson p = getPerson(personId);
        if (p == null) return List.of();
        Set<GedcomPerson> children = new LinkedHashSet<>();
        for (String famId : p.getFamsIds()) {
            GedcomFamily f = getFamily(famId);
            if (f == null) continue;
            for (String cid : f.getChildIds()) {
                GedcomPerson c = getPerson(cid);
                if (c != null) children.add(c);
            }
        }
        return new ArrayList<>(children);
    }

    /**
     * Generates the next unused individual xref ID ({@code @I1@}, {@code @I2@}, ...).
     *
     * @return unique individual ID
     */
    public String nextIndividualId() {
        int max = 0;
        for (String id : individuals.keySet()) {
            Matcher m = NUMERIC_ID.matcher(id);
            if (m.matches()) {
                max = Math.max(max, Integer.parseInt(m.group(1)));
            }
        }
        return "@I" + (max + 1) + "@";
    }

    /**
     * Generates the next unused family xref ID ({@code @F1@}, {@code @F2@}, ...).
     *
     * @return unique family ID
     */
    public String nextFamilyId() {
        int max = 0;
        for (String id : families.keySet()) {
            Matcher m = NUMERIC_ID.matcher(id);
            if (m.matches()) {
                max = Math.max(max, Integer.parseInt(m.group(1)));
            }
        }
        return "@F" + (max + 1) + "@";
    }

    /**
     * Adds or replaces an individual in this document.
     *
     * @param person individual record
     * @return added {@link GedcomPerson}
     */
    public GedcomPerson putPerson(GedcomPerson person) {
        if (person.getId().isBlank()) {
            person.setId(nextIndividualId());
        }
        individuals.put(person.getId(), person);
        return person;
    }

    /**
     * Links two individuals as spouses in a family record (reusing an existing family if they
     * are already linked) and optionally records marriage date/place.
     *
     * @param person1Id     first spouse ID
     * @param person2Id     second spouse ID
     * @param marriageDate  optional marriage date
     * @param marriagePlace optional marriage place
     * @return linked {@link GedcomFamily}
     */
    public GedcomFamily linkSpouses(String person1Id, String person2Id, String marriageDate, String marriagePlace) {
        GedcomPerson p1 = getPerson(person1Id);
        GedcomPerson p2 = getPerson(person2Id);
        if (p1 == null || p2 == null || person1Id.equals(person2Id)) {
            return null;
        }
        for (String famId : p1.getFamsIds()) {
            GedcomFamily f = getFamily(famId);
            if (f != null && ((person1Id.equals(f.getHusbandId()) && person2Id.equals(f.getWifeId()))
                    || (person2Id.equals(f.getHusbandId()) && person1Id.equals(f.getWifeId())))) {
                if (marriageDate != null && !marriageDate.isBlank()) f.setMarriageDate(marriageDate);
                if (marriagePlace != null && !marriagePlace.isBlank()) f.setMarriagePlace(marriagePlace);
                return f;
            }
        }
        GedcomFamily fam = new GedcomFamily(nextFamilyId());
        if ("F".equalsIgnoreCase(p1.getSex()) && !"F".equalsIgnoreCase(p2.getSex())) {
            fam.setHusbandId(person2Id);
            fam.setWifeId(person1Id);
        } else {
            fam.setHusbandId(person1Id);
            fam.setWifeId(person2Id);
        }
        if (marriageDate != null && !marriageDate.isBlank()) fam.setMarriageDate(marriageDate);
        if (marriagePlace != null && !marriagePlace.isBlank()) fam.setMarriagePlace(marriagePlace);
        families.put(fam.getId(), fam);
        p1.getFamsIds().add(fam.getId());
        p2.getFamsIds().add(fam.getId());
        return fam;
    }

    /**
     * Links a parent to a child, reusing the child's existing {@code FAMC} family if it has an open
     * parent slot or the parent's existing {@code FAMS} family when appropriate.
     *
     * @param parentId parent individual ID
     * @param childId  child individual ID
     * @return updated or newly created {@link GedcomFamily}
     */
    public GedcomFamily linkParentChild(String parentId, String childId) {
        GedcomPerson parent = getPerson(parentId);
        GedcomPerson child = getPerson(childId);
        if (parent == null || child == null || parentId.equals(childId)) {
            return null;
        }
        // 1. Check if child already belongs to a family with an open slot for this parent
        for (String famId : child.getFamcIds()) {
            GedcomFamily f = getFamily(famId);
            if (f == null) continue;
            if (parentId.equals(f.getHusbandId()) || parentId.equals(f.getWifeId())) {
                return f; // Already linked
            }
            if ("F".equalsIgnoreCase(parent.getSex()) && f.getWifeId().isBlank()) {
                f.setWifeId(parentId);
                parent.getFamsIds().add(f.getId());
                return f;
            }
            if (!"F".equalsIgnoreCase(parent.getSex()) && f.getHusbandId().isBlank()) {
                f.setHusbandId(parentId);
                parent.getFamsIds().add(f.getId());
                return f;
            }
            if (f.getHusbandId().isBlank()) {
                f.setHusbandId(parentId);
                parent.getFamsIds().add(f.getId());
                return f;
            }
            if (f.getWifeId().isBlank()) {
                f.setWifeId(parentId);
                parent.getFamsIds().add(f.getId());
                return f;
            }
        }
        // 2. Otherwise reuse parent's first FAMS family if available
        if (!parent.getFamsIds().isEmpty()) {
            GedcomFamily f = getFamily(parent.getFamsIds().iterator().next());
            if (f != null) {
                f.getChildIds().add(childId);
                child.getFamcIds().add(f.getId());
                return f;
            }
        }
        // 3. Create a new family record
        GedcomFamily fam = new GedcomFamily(nextFamilyId());
        if ("F".equalsIgnoreCase(parent.getSex())) {
            fam.setWifeId(parentId);
        } else {
            fam.setHusbandId(parentId);
        }
        fam.getChildIds().add(childId);
        families.put(fam.getId(), fam);
        parent.getFamsIds().add(fam.getId());
        child.getFamcIds().add(fam.getId());
        return fam;
    }
}
