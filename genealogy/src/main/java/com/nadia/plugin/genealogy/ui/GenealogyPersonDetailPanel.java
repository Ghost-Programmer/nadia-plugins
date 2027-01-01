package com.nadia.plugin.genealogy.ui;

import com.nadia.plugin.genealogy.model.GedcomDocument;
import com.nadia.plugin.genealogy.model.GedcomFact;
import com.nadia.plugin.genealogy.model.GedcomFamily;
import com.nadia.plugin.genealogy.model.GedcomPerson;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Right-hand inspector and editor panel displaying ALL details for the currently selected
 * {@link GedcomPerson} (identity, vital events, relationships, events/facts, notes, and sources)
 * and allowing edits and additions of new relatives, facts, notes, and sources.
 */
public class GenealogyPersonDetailPanel extends ScrollPane {

    private record FactOption(String tag, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    private static final List<FactOption> FACT_OPTIONS = List.of(
            new FactOption("OCCU", "Occupation (OCCU)"),
            new FactOption("RESI", "Residence (RESI)"),
            new FactOption("EDUC", "Education (EDUC)"),
            new FactOption("CENS", "Census Record (CENS)"),
            new FactOption("BAPM", "Baptism (BAPM)"),
            new FactOption("CHR", "Christening (CHR)"),
            new FactOption("MILT", "Military Service (MILT)"),
            new FactOption("EMIG", "Emigration (EMIG)"),
            new FactOption("IMMI", "Immigration (IMMI)"),
            new FactOption("NATU", "Naturalization (NATU)"),
            new FactOption("RELI", "Religion (RELI)"),
            new FactOption("PROB", "Probate (PROB)"),
            new FactOption("WILL", "Will (WILL)"),
            new FactOption("TITL", "Title / Honorific (TITL)"),
            new FactOption("DSCR", "Physical Description (DSCR)"),
            new FactOption("PROP", "Property / Land (PROP)"),
            new FactOption("EVEN", "Custom Event (EVEN)")
    );

    private static final String ACTION_BUTTON_STYLE =
            "-fx-background-color: -accent-color;"
                    + "-fx-text-fill: white;"
                    + "-fx-font-weight: bold;"
                    + "-fx-font-size: 12px;"
                    + "-fx-padding: 6 12;"
                    + "-fx-background-radius: 6;"
                    + "-fx-cursor: hand;";

    private static final String COMPACT_ACTION_BUTTON_STYLE =
            "-fx-background-color: -accent-color;"
                    + "-fx-text-fill: white;"
                    + "-fx-font-weight: bold;"
                    + "-fx-font-size: 11.5px;"
                    + "-fx-padding: 4 10;"
                    + "-fx-background-radius: 5;"
                    + "-fx-cursor: hand;";

    private static final String EDIT_MINI_BUTTON_STYLE =
            "-fx-background-color: -header-bg;"
                    + "-fx-text-fill: -accent-color;"
                    + "-fx-border-color: -accent-color;"
                    + "-fx-border-radius: 4;"
                    + "-fx-background-radius: 4;"
                    + "-fx-font-weight: bold;"
                    + "-fx-font-size: 11px;"
                    + "-fx-padding: 2 8;"
                    + "-fx-cursor: hand;";

    private static final String DELETE_MINI_BUTTON_STYLE =
            "-fx-background-color: -header-bg;"
                    + "-fx-text-fill: #f87171;"
                    + "-fx-border-color: -input-border;"
                    + "-fx-border-radius: 4;"
                    + "-fx-background-radius: 4;"
                    + "-fx-font-weight: bold;"
                    + "-fx-font-size: 11px;"
                    + "-fx-padding: 2 7;"
                    + "-fx-cursor: hand;";

    private final VBox content = new VBox(12);
    private GedcomDocument document;
    private GedcomPerson person;

    private Runnable onDocumentMutated;
    private Consumer<String> onNavigateToPerson;

    public GenealogyPersonDetailPanel() {
        content.setPadding(new Insets(12));
        content.setStyle("-fx-background-color: -panel-bg;");
        setContent(content);
        setFitToWidth(true);
        setStyle("-fx-background: -panel-bg; -fx-background-color: -panel-bg; -fx-border-color: -window-border; -fx-border-width: 0 0 0 1;");
        showEmptyState();
    }

    public void setOnDocumentMutated(Runnable onDocumentMutated) {
        this.onDocumentMutated = onDocumentMutated;
    }

    public void setOnNavigateToPerson(Consumer<String> onNavigateToPerson) {
        this.onNavigateToPerson = onNavigateToPerson;
    }

    /**
     * Populates the panel with all fields, relationships, facts, notes, and sources for {@code person}.
     *
     * @param doc    active GEDCOM document
     * @param person selected person (or {@code null} for empty state)
     */
    public void setPerson(GedcomDocument doc, GedcomPerson person) {
        this.document = doc;
        this.person = person;
        if (doc == null || person == null) {
            showEmptyState();
            return;
        }
        rebuildForm();
    }

    private void showEmptyState() {
        content.getChildren().clear();
        Label header = new Label("Person Details");
        header.setStyle("-fx-font-size: 15px; -fx-font-weight: bold; -fx-text-fill: -title-color;");
        Label hint = new Label("Select a person in the directory or family tree to view and edit all details, relationships, facts, notes, and sources.");
        hint.setWrapText(true);
        hint.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 12px;");
        content.getChildren().addAll(header, hint);
    }

    private void rebuildForm() {
        content.getChildren().clear();

        // Header
        Label title = new Label(person.displayFullName());
        title.setWrapText(true);
        title.setStyle("-fx-font-size: 16px; -fx-font-weight: bold; -fx-text-fill: -title-color;");

        Label sub = new Label(person.getId() + "  •  " + person.getLifeSpanLabel());
        sub.setStyle("-fx-font-size: 11.5px; -fx-text-fill: -text-muted;");

        // Identity section
        TextField givenField = styledField(person.getGivenName(), "Given / First name");
        TextField surnameField = styledField(person.getSurname(), "Surname / Last name");
        TextField suffixField = styledField(person.getSuffix(), "Suffix (Jr., III)");
        TextField titleField = styledField(person.getTitle(), "Title (Dr., Rev.)");
        ComboBox<String> sexBox = new ComboBox<>();
        sexBox.getItems().addAll("M", "F", "X", "U");
        sexBox.setValue(person.getSex());
        sexBox.setMaxWidth(Double.MAX_VALUE);

        GridPane idGrid = formGrid();
        addRow(idGrid, 0, "Given:", givenField);
        addRow(idGrid, 1, "Surname:", surnameField);
        addRow(idGrid, 2, "Suffix:", suffixField);
        addRow(idGrid, 3, "Title:", titleField);
        addRow(idGrid, 4, "Sex:", sexBox);

        // Vital Events section
        TextField birthDateField = styledField(person.getBirthDate(), "e.g., 14 MAY 1892");
        TextField birthPlaceField = styledField(person.getBirthPlace(), "City, County, State, Country");
        TextField deathDateField = styledField(person.getDeathDate(), "e.g., 3 NOV 1974");
        TextField deathPlaceField = styledField(person.getDeathPlace(), "City, County, State, Country");
        TextField burialDateField = styledField(person.getBurialDate(), "Burial date");
        TextField burialPlaceField = styledField(person.getBurialPlace(), "Cemetery, City, State");

        GridPane vitalGrid = formGrid();
        addRow(vitalGrid, 0, "Birth Date:", birthDateField);
        addRow(vitalGrid, 1, "Birth Place:", birthPlaceField);
        addRow(vitalGrid, 2, "Death Date:", deathDateField);
        addRow(vitalGrid, 3, "Death Place:", deathPlaceField);
        addRow(vitalGrid, 4, "Burial Date:", burialDateField);
        addRow(vitalGrid, 5, "Burial Place:", burialPlaceField);

        Button saveBtn = new Button("💾 Save Person Details");
        saveBtn.setMaxWidth(Double.MAX_VALUE);
        saveBtn.setStyle("-fx-background-color: -accent-color; -fx-text-fill: white; -fx-font-weight: bold; -fx-background-radius: 6; -fx-padding: 7 12;");
        saveBtn.setOnAction(ev -> {
            person.setGivenName(givenField.getText());
            person.setSurname(surnameField.getText());
            person.setSuffix(suffixField.getText());
            person.setTitle(titleField.getText());
            person.setSex(sexBox.getValue());
            person.setBirthDate(birthDateField.getText());
            person.setBirthPlace(birthPlaceField.getText());
            person.setDeathDate(deathDateField.getText());
            person.setDeathPlace(deathPlaceField.getText());
            person.setBurialDate(burialDateField.getText());
            person.setBurialPlace(burialPlaceField.getText());
            notifyMutated();
        });

        content.getChildren().addAll(
                title, sub,
                sectionLabel("Identity"), idGrid,
                sectionLabel("Vital Events"), vitalGrid,
                saveBtn,
                new Separator(),
                buildRelationshipsSection(),
                new Separator(),
                buildFactsSection(),
                new Separator(),
                buildNotesSection(),
                new Separator(),
                buildSourcesSection()
        );
    }

    private VBox buildRelationshipsSection() {
        VBox box = new VBox(8);
        box.getChildren().add(sectionLabel("Family & Relationships"));

        // Parents
        box.getChildren().add(buildRelativeGroup("Parents", document.getParents(person.getId()), "➕ Add Parent",
                () -> showAddRelativeDialog("Parent")));

        // Spouses
        VBox spouseGroup = new VBox(4);
        HBox spouseHeader = groupHeader("Spouses", "➕ Add Spouse", () -> showAddRelativeDialog("Spouse"));
        spouseGroup.getChildren().add(spouseHeader);
        List<GedcomPerson> spouses = document.getSpouses(person.getId());
        if (spouses.isEmpty()) {
            spouseGroup.getChildren().add(mutedLabel("None recorded"));
        } else {
            for (GedcomPerson sp : spouses) {
                String marrInfo = findMarriageSummary(person.getId(), sp.getId());
                String label = sp.displayFullName() + " (" + sp.getLifeSpanLabel() + ")" + (marrInfo.isBlank() ? "" : " — m. " + marrInfo);
                spouseGroup.getChildren().add(relativeLinkButton(label, sp.getId()));
            }
        }
        box.getChildren().add(spouseGroup);

        // Children
        box.getChildren().add(buildRelativeGroup("Children", document.getChildren(person.getId()), "➕ Add Child",
                () -> showAddRelativeDialog("Child")));

        return box;
    }

    private VBox buildRelativeGroup(String heading, List<GedcomPerson> relatives, String addBtnText, Runnable onAdd) {
        VBox group = new VBox(4);
        group.getChildren().add(groupHeader(heading, addBtnText, onAdd));
        if (relatives.isEmpty()) {
            group.getChildren().add(mutedLabel("None recorded"));
        } else {
            for (GedcomPerson rel : relatives) {
                group.getChildren().add(relativeLinkButton(
                        rel.displayFullName() + " (" + rel.getLifeSpanLabel() + ")", rel.getId()));
            }
        }
        return group;
    }

    private HBox groupHeader(String heading, String addBtnText, Runnable onAdd) {
        HBox row = new HBox(8);
        row.setAlignment(Pos.CENTER_LEFT);
        Label lbl = new Label(heading);
        lbl.setStyle("-fx-font-weight: bold; -fx-font-size: 12px; -fx-text-fill: -text-color;");
        HBox.setHgrow(lbl, Priority.ALWAYS);
        lbl.setMaxWidth(Double.MAX_VALUE);

        Button addBtn = new Button(addBtnText);
        addBtn.setStyle(COMPACT_ACTION_BUTTON_STYLE);
        addBtn.setOnAction(e -> onAdd.run());
        row.getChildren().addAll(lbl, addBtn);
        return row;
    }

    private Button relativeLinkButton(String text, String targetId) {
        Button btn = new Button("👤 " + text);
        btn.setMaxWidth(Double.MAX_VALUE);
        btn.setAlignment(Pos.CENTER_LEFT);
        btn.setStyle("-fx-background-color: -input-bg; -fx-text-fill: -text-color; -fx-border-color: -input-border; -fx-border-radius: 5; -fx-background-radius: 5; -fx-padding: 5 8; -fx-font-size: 11.5px;");
        btn.setOnAction(e -> {
            if (onNavigateToPerson != null) {
                onNavigateToPerson.accept(targetId);
            }
        });
        return btn;
    }

    private VBox buildFactsSection() {
        VBox box = new VBox(8);
        box.getChildren().add(sectionLabel("Events & Facts (" + person.getFacts().size() + ")"));

        if (person.getFacts().isEmpty()) {
            box.getChildren().add(mutedLabel("No additional events or facts recorded."));
        } else {
            for (int i = 0; i < person.getFacts().size(); i++) {
                GedcomFact fact = person.getFacts().get(i);
                int idx = i;
                VBox card = new VBox(3);
                card.setPadding(new Insets(7, 9, 7, 9));
                card.setStyle("-fx-background-color: -input-bg; -fx-border-color: -input-border; -fx-border-radius: 6; -fx-background-radius: 6;");

                HBox head = new HBox(6);
                head.setAlignment(Pos.CENTER_LEFT);
                Label lbl = new Label(fact.displayLabel());
                lbl.setStyle("-fx-font-weight: bold; -fx-font-size: 12px; -fx-text-fill: -text-color;");
                lbl.setMaxWidth(Double.MAX_VALUE);
                HBox.setHgrow(lbl, Priority.ALWAYS);

                Button edit = new Button("✎ Edit");
                edit.setStyle(EDIT_MINI_BUTTON_STYLE);
                edit.setOnAction(e -> showEditFactDialog(fact));

                Button del = new Button("✕");
                del.setStyle(DELETE_MINI_BUTTON_STYLE);
                del.setOnAction(e -> {
                    person.getFacts().remove(idx);
                    notifyMutated();
                });
                head.getChildren().addAll(lbl, edit, del);
                card.getChildren().add(head);

                if (!fact.getValue().isBlank()) card.getChildren().add(detailLine("Detail: " + fact.getValue()));
                if (!fact.getDate().isBlank()) card.getChildren().add(detailLine("Date: " + fact.getDate()));
                if (!fact.getPlace().isBlank()) card.getChildren().add(detailLine("Place: " + fact.getPlace()));
                if (!fact.getNote().isBlank()) card.getChildren().add(detailLine("Note: " + fact.getNote()));
                if (!fact.getSource().isBlank()) card.getChildren().add(detailLine("Source: " + fact.getSource()));

                box.getChildren().add(card);
            }
        }

        // Inline Add Fact form
        VBox addForm = new VBox(6);
        addForm.setPadding(new Insets(8));
        addForm.setStyle("-fx-background-color: -header-bg; -fx-border-color: -window-border; -fx-border-radius: 6; -fx-background-radius: 6;");

        Label addTitle = new Label("Add New Event / Fact");
        addTitle.setStyle("-fx-font-weight: bold; -fx-font-size: 12px; -fx-text-fill: -text-color;");

        ComboBox<FactOption> tagBox = new ComboBox<>();
        tagBox.getItems().addAll(FACT_OPTIONS);
        tagBox.setValue(FACT_OPTIONS.get(0));
        tagBox.setMaxWidth(Double.MAX_VALUE);

        TextField typeField = styledField("", "Custom event name (optional, for Custom Event)");
        TextField valField = styledField("", "Description / value (e.g., Carpenter)");
        TextField dateField = styledField("", "Date (e.g., 1920)");
        TextField placeField = styledField("", "Place");
        TextField noteField = styledField("", "Note (optional)");
        TextField srcField = styledField("", "Source citation (optional)");

        Button addFactBtn = new Button("➕ Add Event / Fact");
        addFactBtn.setMaxWidth(Double.MAX_VALUE);
        addFactBtn.setStyle(ACTION_BUTTON_STYLE);
        addFactBtn.setOnAction(e -> {
            if (valField.getText().isBlank() && dateField.getText().isBlank() && placeField.getText().isBlank() && typeField.getText().isBlank()) {
                return;
            }
            FactOption selectedOption = tagBox.getValue() != null ? tagBox.getValue() : FACT_OPTIONS.get(FACT_OPTIONS.size() - 1);
            person.getFacts().add(new GedcomFact(
                    selectedOption.tag(), typeField.getText(), valField.getText(),
                    dateField.getText(), placeField.getText(), noteField.getText(), srcField.getText()
            ));
            notifyMutated();
        });

        addForm.getChildren().addAll(addTitle, tagBox, typeField, valField, dateField, placeField, noteField, srcField, addFactBtn);
        box.getChildren().add(addForm);
        return box;
    }

    private void showEditFactDialog(GedcomFact fact) {
        Dialog<Boolean> dialog = new Dialog<>();
        dialog.setTitle("Edit Event / Fact — " + fact.displayLabel());
        if (getScene() != null) {
            if (getScene().getWindow() != null) dialog.initOwner(getScene().getWindow());
            dialog.getDialogPane().getStylesheets().addAll(getScene().getStylesheets());
        }

        ButtonType saveType = new ButtonType("Save Event", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(saveType, ButtonType.CANCEL);

        ComboBox<FactOption> tagBox = new ComboBox<>();
        tagBox.getItems().addAll(FACT_OPTIONS);
        FactOption matched = FACT_OPTIONS.stream()
                .filter(o -> o.tag().equalsIgnoreCase(fact.getTag()))
                .findFirst()
                .orElse(new FactOption(fact.getTag(), fact.displayLabel() + " (" + fact.getTag() + ")"));
        if (!tagBox.getItems().contains(matched)) {
            tagBox.getItems().add(matched);
        }
        tagBox.setValue(matched);
        tagBox.setMaxWidth(Double.MAX_VALUE);

        TextField typeField = styledField(fact.getType(), "Custom event name (optional)");
        TextField valField = styledField(fact.getValue(), "Description / value");
        TextField dateField = styledField(fact.getDate(), "Date (e.g., 1920)");
        TextField placeField = styledField(fact.getPlace(), "Place");
        TextField noteField = styledField(fact.getNote(), "Note (optional)");
        TextField srcField = styledField(fact.getSource(), "Source citation (optional)");

        GridPane grid = formGrid();
        addRow(grid, 0, "Event Type:", tagBox);
        addRow(grid, 1, "Custom Type:", typeField);
        addRow(grid, 2, "Detail:", valField);
        addRow(grid, 3, "Date:", dateField);
        addRow(grid, 4, "Place:", placeField);
        addRow(grid, 5, "Note:", noteField);
        addRow(grid, 6, "Source:", srcField);
        grid.setPadding(new Insets(10));
        grid.setPrefWidth(420);
        dialog.getDialogPane().setContent(grid);

        dialog.setResultConverter(btn -> {
            if (btn != saveType) return false;
            FactOption chosen = tagBox.getValue();
            if (chosen != null) fact.setTag(chosen.tag());
            fact.setType(typeField.getText());
            fact.setValue(valField.getText());
            fact.setDate(dateField.getText());
            fact.setPlace(placeField.getText());
            fact.setNote(noteField.getText());
            fact.setSource(srcField.getText());
            return true;
        });

        if (dialog.showAndWait().orElse(false)) {
            notifyMutated();
        }
    }

    private VBox buildNotesSection() {
        VBox box = new VBox(8);
        box.getChildren().add(sectionLabel("Notes (" + person.getNotes().size() + ")"));

        if (person.getNotes().isEmpty()) {
            box.getChildren().add(mutedLabel("No notes recorded."));
        } else {
            for (int i = 0; i < person.getNotes().size(); i++) {
                int idx = i;
                HBox row = new HBox(6);
                row.setAlignment(Pos.TOP_LEFT);
                row.setPadding(new Insets(6, 8, 6, 8));
                row.setStyle("-fx-background-color: -input-bg; -fx-border-color: -input-border; -fx-border-radius: 5; -fx-background-radius: 5;");

                Label lbl = new Label(person.getNotes().get(i));
                lbl.setWrapText(true);
                lbl.setStyle("-fx-font-size: 11.5px; -fx-text-fill: -text-color;");
                lbl.setMaxWidth(Double.MAX_VALUE);
                HBox.setHgrow(lbl, Priority.ALWAYS);

                Button del = new Button("✕");
                del.setStyle(DELETE_MINI_BUTTON_STYLE);
                del.setOnAction(e -> {
                    person.getNotes().remove(idx);
                    notifyMutated();
                });
                row.getChildren().addAll(lbl, del);
                box.getChildren().add(row);
            }
        }

        TextArea newNoteArea = new TextArea();
        newNoteArea.setPromptText("Add a biographical note or research observation...");
        newNoteArea.setPrefRowCount(3);
        newNoteArea.setWrapText(true);
        Button addNoteBtn = new Button("➕ Add Note");
        addNoteBtn.setMaxWidth(Double.MAX_VALUE);
        addNoteBtn.setStyle(ACTION_BUTTON_STYLE);
        addNoteBtn.setOnAction(e -> {
            if (!newNoteArea.getText().isBlank()) {
                person.getNotes().add(newNoteArea.getText().trim());
                notifyMutated();
            }
        });
        box.getChildren().addAll(newNoteArea, addNoteBtn);
        return box;
    }

    private VBox buildSourcesSection() {
        VBox box = new VBox(8);
        box.getChildren().add(sectionLabel("Sources (" + person.getSources().size() + ")"));

        if (person.getSources().isEmpty()) {
            box.getChildren().add(mutedLabel("No sources cited."));
        } else {
            for (int i = 0; i < person.getSources().size(); i++) {
                int idx = i;
                HBox row = new HBox(6);
                row.setAlignment(Pos.CENTER_LEFT);
                row.setPadding(new Insets(5, 8, 5, 8));
                row.setStyle("-fx-background-color: -input-bg; -fx-border-color: -input-border; -fx-border-radius: 5; -fx-background-radius: 5;");

                Label lbl = new Label("📚 " + person.getSources().get(i));
                lbl.setWrapText(true);
                lbl.setStyle("-fx-font-size: 11.5px; -fx-text-fill: -text-color;");
                lbl.setMaxWidth(Double.MAX_VALUE);
                HBox.setHgrow(lbl, Priority.ALWAYS);

                Button del = new Button("✕");
                del.setStyle(DELETE_MINI_BUTTON_STYLE);
                del.setOnAction(e -> {
                    person.getSources().remove(idx);
                    notifyMutated();
                });
                row.getChildren().addAll(lbl, del);
                box.getChildren().add(row);
            }
        }

        TextField newSourceField = styledField("", "Add source citation (e.g., 1900 US Federal Census)");
        Button addSrcBtn = new Button("➕ Add Source");
        addSrcBtn.setMaxWidth(Double.MAX_VALUE);
        addSrcBtn.setStyle(ACTION_BUTTON_STYLE);
        addSrcBtn.setOnAction(e -> {
            if (!newSourceField.getText().isBlank()) {
                person.getSources().add(newSourceField.getText().trim());
                notifyMutated();
            }
        });
        box.getChildren().addAll(newSourceField, addSrcBtn);
        return box;
    }

    private void showAddRelativeDialog(String role) {
        Dialog<Boolean> dialog = new Dialog<>();
        dialog.setTitle("Add " + role + " for " + person.displayFullName());
        if (getScene() != null) {
            if (getScene().getWindow() != null) dialog.initOwner(getScene().getWindow());
            dialog.getDialogPane().getStylesheets().addAll(getScene().getStylesheets());
        }

        ButtonType okType = new ButtonType("Add " + role, ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(okType, ButtonType.CANCEL);

        ToggleGroup modeGroup = new ToggleGroup();
        RadioButton createNewRadio = new RadioButton("Create a new person");
        createNewRadio.setToggleGroup(modeGroup);
        createNewRadio.setSelected(true);
        RadioButton linkExistingRadio = new RadioButton("Link an existing person in this tree");
        linkExistingRadio.setToggleGroup(modeGroup);

        ComboBox<GedcomPerson> existingCombo = new ComboBox<>();
        for (GedcomPerson p : document.getPeopleSortedLastFirst()) {
            if (!p.getId().equals(person.getId())) {
                existingCombo.getItems().add(p);
            }
        }
        existingCombo.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(GedcomPerson p) { return p == null ? "" : p.displayLastFirst() + " (" + p.getLifeSpanLabel() + ")"; }
            @Override public GedcomPerson fromString(String s) { return null; }
        });
        existingCombo.setMaxWidth(Double.MAX_VALUE);
        existingCombo.setDisable(true);

        TextField givenField = styledField("", "Given name");
        TextField surnameField = styledField("Spouse".equals(role) ? "" : person.getSurname(), "Surname");
        ComboBox<String> sexBox = new ComboBox<>();
        sexBox.getItems().addAll("M", "F", "X", "U");
        sexBox.setValue("U");
        TextField birthDateField = styledField("", "Birth date (optional)");
        TextField birthPlaceField = styledField("", "Birthplace (optional)");
        TextField marriageDateField = styledField("", "Marriage date (optional)");
        TextField marriagePlaceField = styledField("", "Marriage place (optional)");

        VBox newPersonBox = new VBox(6,
                new Label("Given Name:"), givenField,
                new Label("Surname:"), surnameField,
                new Label("Sex:"), sexBox,
                new Label("Birth Date:"), birthDateField,
                new Label("Birth Place:"), birthPlaceField
        );

        modeGroup.selectedToggleProperty().addListener((obs, oldV, newV) -> {
            boolean isNew = newV == createNewRadio;
            newPersonBox.setDisable(!isNew);
            existingCombo.setDisable(isNew);
        });

        VBox body = new VBox(10, createNewRadio, newPersonBox, linkExistingRadio, existingCombo);
        if ("Spouse".equals(role)) {
            body.getChildren().addAll(new Separator(),
                    new Label("Marriage Date:"), marriageDateField,
                    new Label("Marriage Place:"), marriagePlaceField);
        }
        body.setPadding(new Insets(10));
        body.setPrefWidth(380);
        dialog.getDialogPane().setContent(body);

        dialog.setResultConverter(btn -> {
            if (btn != okType) return false;
            GedcomPerson target;
            if (createNewRadio.isSelected()) {
                if (givenField.getText().isBlank() && surnameField.getText().isBlank()) return false;
                target = new GedcomPerson(document.nextIndividualId());
                target.setGivenName(givenField.getText());
                target.setSurname(surnameField.getText());
                target.setSex(sexBox.getValue());
                target.setBirthDate(birthDateField.getText());
                target.setBirthPlace(birthPlaceField.getText());
                document.putPerson(target);
            } else {
                target = existingCombo.getValue();
                if (target == null) return false;
            }
            switch (role) {
                case "Parent" -> document.linkParentChild(target.getId(), person.getId());
                case "Child" -> document.linkParentChild(person.getId(), target.getId());
                case "Spouse" -> document.linkSpouses(person.getId(), target.getId(),
                        marriageDateField.getText(), marriagePlaceField.getText());
                default -> {}
            }
            return true;
        });

        Optional<Boolean> res = dialog.showAndWait();
        if (res.orElse(false)) {
            notifyMutated();
        }
    }

    private String findMarriageSummary(String id1, String id2) {
        for (GedcomFamily f : document.getFamilies().values()) {
            boolean match = (id1.equals(f.getHusbandId()) && id2.equals(f.getWifeId()))
                    || (id2.equals(f.getHusbandId()) && id1.equals(f.getWifeId()));
            if (match) {
                if (!f.getMarriageDate().isBlank() && !f.getMarriagePlace().isBlank()) {
                    return f.getMarriageDate() + ", " + f.getMarriagePlace();
                }
                if (!f.getMarriageDate().isBlank()) return f.getMarriageDate();
                if (!f.getMarriagePlace().isBlank()) return f.getMarriagePlace();
            }
        }
        return "";
    }

    private void notifyMutated() {
        rebuildForm();
        if (onDocumentMutated != null) {
            onDocumentMutated.run();
        }
    }

    private static Label sectionLabel(String text) {
        Label l = new Label(text);
        l.setStyle("-fx-font-size: 13px; -fx-font-weight: bold; -fx-text-fill: -title-color;");
        return l;
    }

    private static Label mutedLabel(String text) {
        Label l = new Label(text);
        l.setStyle("-fx-font-size: 11.5px; -fx-text-fill: -text-muted;");
        return l;
    }

    private static Label detailLine(String text) {
        Label l = new Label(text);
        l.setWrapText(true);
        l.setStyle("-fx-font-size: 11.5px; -fx-text-fill: -text-muted;");
        return l;
    }

    private static TextField styledField(String value, String prompt) {
        TextField tf = new TextField(value != null ? value : "");
        tf.setPromptText(prompt);
        tf.setMaxWidth(Double.MAX_VALUE);
        return tf;
    }

    private static GridPane formGrid() {
        GridPane gp = new GridPane();
        gp.setHgap(8);
        gp.setVgap(6);
        return gp;
    }

    private static void addRow(GridPane gp, int row, String labelText, javafx.scene.Node field) {
        Label lbl = new Label(labelText);
        lbl.setStyle("-fx-font-size: 11.5px; -fx-text-fill: -text-muted;");
        lbl.setMinWidth(74);
        gp.add(lbl, 0, row);
        gp.add(field, 1, row);
        GridPane.setHgrow(field, Priority.ALWAYS);
    }
}
