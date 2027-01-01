package com.nadia.plugin.genealogy.ui;

import com.nadia.plugin.genealogy.model.GedcomDocument;
import com.nadia.plugin.genealogy.model.GedcomFamily;
import com.nadia.plugin.genealogy.model.GedcomPerson;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Group;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import javafx.scene.shape.Polyline;
import javafx.scene.transform.Scale;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Interactive, zoomable and pannable Genealogy Tree canvas.
 * <p>
 * Renders every individual in a {@link GedcomDocument} as a styled card arranged by
 * generation, with orthogonal parent-to-child and spouse connector lines, click selection,
 * and programmatic center-on-person navigation.
 */
public class GenealogyTreeCanvas extends ScrollPane {

    private static final double CARD_WIDTH = 220;
    private static final double CARD_HEIGHT = 96;
    private static final double SPOUSE_GAP = 34;
    private static final double SIBLING_GAP = 58;
    private static final double GENERATION_GAP = 136;
    private static final double CANVAS_PADDING = 80;
    private static final int FULL_TREE_RENDER_LIMIT = 250;
    private static final int FOCUSED_BRANCH_MAX_NODES = 180;
    private static final int MAX_GENERATION_DEPTH = 40;
    private static final String[] FAMILY_LINE_PALETTE = {
            "#38bdf8", "#34d399", "#a78bfa", "#fbbf24", "#f472b6", "#2dd4bf", "#60a5fa", "#fb923c"
    };

    private final Pane canvasPane = new Pane();
    private final Group zoomGroup = new Group(canvasPane);
    private final Scale scaleTransform = new Scale(1.0, 1.0, 0, 0);

    private final Map<String, VBox> cardNodes = new HashMap<>();
    private final Map<String, double[]> cardPositions = new HashMap<>();

    private GedcomDocument currentDoc;
    private String selectedPersonId;
    private double zoomLevel = 1.0;
    private Consumer<String> onPersonSelected;

    public GenealogyTreeCanvas() {
        canvasPane.getTransforms().add(scaleTransform);
        setContent(zoomGroup);
        setPannable(true);
        setFitToWidth(false);
        setFitToHeight(false);
        setStyle("-fx-background: -window-bg; -fx-background-color: -window-bg; -fx-border-color: transparent;");
        canvasPane.setStyle("-fx-background-color: -window-bg;");

        // Ctrl + scroll wheel zoom
        setOnScroll(ev -> {
            if (ev.isControlDown()) {
                if (ev.getDeltaY() > 0) {
                    zoomIn();
                } else if (ev.getDeltaY() < 0) {
                    zoomOut();
                }
                ev.consume();
            }
        });
    }

    public void setOnPersonSelected(Consumer<String> onPersonSelected) {
        this.onPersonSelected = onPersonSelected;
    }

    public double getZoomLevel() {
        return zoomLevel;
    }

    public void zoomIn() {
        setZoomLevel(Math.min(2.0, zoomLevel + 0.15));
    }

    public void zoomOut() {
        setZoomLevel(Math.max(0.35, zoomLevel - 0.15));
    }

    public void resetZoom() {
        setZoomLevel(1.0);
    }

    public void setZoomLevel(double level) {
        this.zoomLevel = Math.max(0.35, Math.min(2.0, level));
        scaleTransform.setX(this.zoomLevel);
        scaleTransform.setY(this.zoomLevel);
    }

    /**
     * Renders the complete family tree for the given document and highlights {@code selectedId}.
     *
     * @param doc        GEDCOM document to visualize
     * @param selectedId optional currently selected person ID
     */
    public void renderTree(GedcomDocument doc, String selectedId) {
        this.currentDoc = doc;
        this.selectedPersonId = selectedId;
        canvasPane.getChildren().clear();
        cardNodes.clear();
        cardPositions.clear();

        if (doc == null || doc.getIndividuals().isEmpty()) {
            Label empty = new Label("No individuals loaded.\nOpen a GEDCOM (.ged) file or click '+ Add Person' to start building a family tree.");
            empty.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 14px; -fx-text-alignment: center;");
            empty.setLayoutX(60);
            empty.setLayoutY(60);
            canvasPane.setPrefSize(800, 500);
            canvasPane.getChildren().add(empty);
            return;
        }

        // Determine which subset of individuals to render (all for <= 250 people, focused branch for large trees)
        Set<String> visibleIds = selectVisibleIndividuals(doc, selectedId);
        boolean isSubset = visibleIds.size() < doc.getIndividuals().size();

        // 1. Compute generation level for visible individuals (bounded to prevent cycle hangs)
        Map<String, Integer> generations = computeGenerations(doc, visibleIds);

        // 2. Group individuals by generation row and cluster spouses together
        Map<Integer, List<List<String>>> rowsByGen = new LinkedHashMap<>();
        int maxGen = generations.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        for (int g = 0; g <= maxGen; g++) {
            rowsByGen.put(g, new ArrayList<>());
        }

        // Build spouse adjacency within the same generation
        Set<String> assigned = new HashSet<>();
        List<GedcomPerson> visiblePeople = new ArrayList<>(visibleIds.size());
        for (String id : visibleIds) {
            GedcomPerson p = doc.getPerson(id);
            if (p != null) visiblePeople.add(p);
        }
        visiblePeople.sort(Comparator.comparing(GedcomPerson::displayLastFirst, String.CASE_INSENSITIVE_ORDER));

        for (int g = 0; g <= maxGen; g++) {
            final int gen = g;
            List<GedcomPerson> genPeople = new ArrayList<>();
            for (GedcomPerson p : visiblePeople) {
                if (generations.getOrDefault(p.getId(), 0) == gen) {
                    genPeople.add(p);
                }
            }
            // Sort by surname/birthYear within generation
            genPeople.sort(Comparator
                    .comparing((GedcomPerson p) -> p.getSurname().toLowerCase())
                    .thenComparing(GedcomPerson::getBirthYear)
                    .thenComparing(GedcomPerson::displayLastFirst, String.CASE_INSENSITIVE_ORDER));

            for (GedcomPerson p : genPeople) {
                if (assigned.contains(p.getId())) continue;
                List<String> unit = new ArrayList<>();
                unit.add(p.getId());
                assigned.add(p.getId());
                for (GedcomPerson sp : doc.getSpouses(p.getId())) {
                    if (visibleIds.contains(sp.getId()) && !assigned.contains(sp.getId())
                            && generations.getOrDefault(sp.getId(), 0) == gen) {
                        unit.add(sp.getId());
                        assigned.add(sp.getId());
                    }
                }
                rowsByGen.get(gen).add(unit);
            }
        }

        // 3. Assign (x, y) coordinates row by row, precomputing parent center X once per unit
        double maxWidth = 900;
        double maxHeight = 600;
        double topOffset = isSubset ? CANVAS_PADDING + 34 : CANVAS_PADDING;

        for (int g = 0; g <= maxGen; g++) {
            List<List<String>> units = rowsByGen.get(g);
            Map<List<String>, Double> parentXCache = new HashMap<>();
            if (g > 0) {
                for (List<String> u : units) {
                    parentXCache.put(u, averageParentX(doc, u));
                }
                units.sort(Comparator.comparingDouble(u -> parentXCache.getOrDefault(u, Double.MAX_VALUE)));
            }

            double y = topOffset + g * (CARD_HEIGHT + GENERATION_GAP);
            double x = CANVAS_PADDING;

            for (List<String> unit : units) {
                if (g > 0) {
                    double parentX = parentXCache.getOrDefault(unit, Double.MAX_VALUE);
                    if (parentX < Double.MAX_VALUE / 2) {
                        double unitW = unit.size() * CARD_WIDTH + Math.max(0, unit.size() - 1) * SPOUSE_GAP;
                        double desiredX = parentX - unitW / 2.0;
                        if (desiredX > x) {
                            x = desiredX;
                        }
                    }
                }
                for (int i = 0; i < unit.size(); i++) {
                    String pid = unit.get(i);
                    cardPositions.put(pid, new double[]{x, y});
                    x += CARD_WIDTH + (i < unit.size() - 1 ? SPOUSE_GAP : 0);
                }
                x += SIBLING_GAP;
            }
            maxWidth = Math.max(maxWidth, x + CANVAS_PADDING);
            maxHeight = Math.max(maxHeight, y + CARD_HEIGHT + CANVAS_PADDING);
        }

        // 3b. Bottom-up centering pass: center parent units above their children while preserving strict non-overlap
        for (int g = maxGen - 1; g >= 0; g--) {
            List<List<String>> units = rowsByGen.get(g);
            for (int uIdx = 0; uIdx < units.size(); uIdx++) {
                List<String> unit = units.get(uIdx);
                double childCenterX = averageChildX(doc, unit);
                if (childCenterX >= Double.MAX_VALUE / 2) continue;

                double unitStartX = cardPositions.get(unit.get(0))[0];
                double unitEndX = cardPositions.get(unit.get(unit.size() - 1))[0] + CARD_WIDTH;
                double unitW = unitEndX - unitStartX;
                double desiredStartX = childCenterX - unitW / 2.0;

                double minAllowedX = CANVAS_PADDING;
                if (uIdx > 0) {
                    List<String> prevUnit = units.get(uIdx - 1);
                    minAllowedX = cardPositions.get(prevUnit.get(prevUnit.size() - 1))[0] + CARD_WIDTH + SIBLING_GAP;
                }
                double maxAllowedX = Double.MAX_VALUE;
                if (uIdx + 1 < units.size()) {
                    List<String> nextUnit = units.get(uIdx + 1);
                    maxAllowedX = cardPositions.get(nextUnit.get(0))[0] - SIBLING_GAP - unitW;
                }
                double clampedStart = Math.max(minAllowedX, Math.min(desiredStartX, maxAllowedX));
                double delta = clampedStart - unitStartX;
                if (Math.abs(delta) > 1.0) {
                    for (String pid : unit) {
                        double[] p = cardPositions.get(pid);
                        p[0] += delta;
                    }
                    maxWidth = Math.max(maxWidth, clampedStart + unitW + CANVAS_PADDING);
                }
            }
        }

        canvasPane.setPrefSize(maxWidth, maxHeight);
        canvasPane.setMinSize(maxWidth, maxHeight);

        if (isSubset) {
            GedcomPerson focus = selectedId != null ? doc.getPerson(selectedId) : null;
            String focusName = focus != null ? focus.displayFullName() : "selected branch";
            Label banner = new Label(String.format(
                    "Showing %,d connected relatives around %s (out of %,d total people) — select anyone in the directory to explore their branch",
                    visibleIds.size(), focusName, doc.getIndividuals().size()));
            banner.setStyle("-fx-background-color: -header-bg; -fx-text-fill: -accent-color; -fx-font-size: 12px; -fx-font-weight: bold; -fx-padding: 6 12; -fx-background-radius: 6; -fx-border-color: -window-border; -fx-border-radius: 6;");
            banner.setLayoutX(CANVAS_PADDING);
            banner.setLayoutY(20);
            canvasPane.getChildren().add(banner);
        }

        // 4. Draw relationship connectors behind cards
        drawConnectors(doc);

        // 5. Render person cards on top
        for (Map.Entry<String, double[]> entry : cardPositions.entrySet()) {
            GedcomPerson person = doc.getPerson(entry.getKey());
            if (person == null) continue;
            VBox card = buildPersonCard(person, person.getId().equals(selectedPersonId));
            card.setLayoutX(entry.getValue()[0]);
            card.setLayoutY(entry.getValue()[1]);
            cardNodes.put(person.getId(), card);
            canvasPane.getChildren().add(card);
        }
    }

    /**
     * Highlights the specified person's card and scrolls the canvas so that the card is centered
     * in the visible viewport.
     *
     * @param personId individual ID to select and focus
     */
    public void selectAndCenterPerson(String personId) {
        this.selectedPersonId = personId;
        if (personId != null && currentDoc != null && !cardPositions.containsKey(personId)
                && currentDoc.getPerson(personId) != null) {
            // Re-render focused branch around the newly selected person in large GEDCOM trees
            renderTree(currentDoc, personId);
        }
        for (Map.Entry<String, VBox> entry : cardNodes.entrySet()) {
            GedcomPerson p = currentDoc != null ? currentDoc.getPerson(entry.getKey()) : null;
            if (p != null) {
                applyCardStyle(entry.getValue(), p, entry.getKey().equals(personId));
            }
        }
        if (personId == null || !cardPositions.containsKey(personId)) {
            return;
        }
        double[] pos = cardPositions.get(personId);
        double centerX = (pos[0] + CARD_WIDTH / 2.0) * zoomLevel;
        double centerY = (pos[1] + CARD_HEIGHT / 2.0) * zoomLevel;

        Platform.runLater(() -> {
            Bounds viewport = getViewportBounds();
            double contentW = canvasPane.getPrefWidth() * zoomLevel;
            double contentH = canvasPane.getPrefHeight() * zoomLevel;
            double maxScrollX = Math.max(1.0, contentW - viewport.getWidth());
            double maxScrollY = Math.max(1.0, contentH - viewport.getHeight());
            double targetH = (centerX - viewport.getWidth() / 2.0) / maxScrollX;
            double targetV = (centerY - viewport.getHeight() / 2.0) / maxScrollY;
            setHvalue(Math.max(0.0, Math.min(1.0, targetH)));
            setVvalue(Math.max(0.0, Math.min(1.0, targetV)));
        });
    }

    private void drawConnectors(GedcomDocument doc) {
        Color spouseLineColor = Color.web("#94a3b8", 0.9);

        // Group families that have visible children by parent bottom Y so each gets its own non-overlapping bus lane
        Map<Integer, List<GedcomFamily>> familiesByRowBucket = new LinkedHashMap<>();
        List<GedcomFamily> allVisibleFamilies = new ArrayList<>();
        for (GedcomFamily fam : doc.getFamilies().values()) {
            double[] hp = !fam.getHusbandId().isBlank() ? cardPositions.get(fam.getHusbandId()) : null;
            double[] wp = !fam.getWifeId().isBlank() ? cardPositions.get(fam.getWifeId()) : null;
            if (hp == null && wp == null) continue;
            allVisibleFamilies.add(fam);
            boolean hasVisibleChild = fam.getChildIds().stream().anyMatch(cardPositions::containsKey);
            if (hasVisibleChild) {
                double parentBottomY = Math.max(hp != null ? hp[1] : 0, wp != null ? wp[1] : 0) + CARD_HEIGHT;
                int bucket = (int) Math.round(parentBottomY / 10.0);
                familiesByRowBucket.computeIfAbsent(bucket, k -> new ArrayList<>()).add(fam);
            }
        }

        // Precompute a dedicated lane Y for each family in its generation gutter
        Map<String, Double> familyBusY = new HashMap<>();
        Map<String, Color> familyColors = new HashMap<>();
        int colorIdx = 0;
        for (Map.Entry<Integer, List<GedcomFamily>> entry : familiesByRowBucket.entrySet()) {
            List<GedcomFamily> rowFams = entry.getValue();
            // Sort left-to-right by parent anchor X so lanes fan out cleanly without crossing unnecessarily
            rowFams.sort(Comparator.comparingDouble(f -> parentAnchorX(f)));
            int count = rowFams.size();
            double gutterTop = entry.getKey() * 10.0 + 18.0;
            double gutterUsable = Math.max(24.0, GENERATION_GAP - 38.0);
            for (int i = 0; i < count; i++) {
                GedcomFamily f = rowFams.get(i);
                double fraction = (count == 1) ? 0.5 : (double) i / (count - 1);
                familyBusY.put(f.getId(), gutterTop + fraction * gutterUsable);
                familyColors.put(f.getId(), Color.web(FAMILY_LINE_PALETTE[colorIdx % FAMILY_LINE_PALETTE.length], 0.82));
                colorIdx++;
            }
        }

        // Track overhead spouse arc offset per row so multiple non-adjacent spouse arcs never overlap
        Map<Integer, Integer> overheadArcCount = new HashMap<>();

        for (GedcomFamily fam : allVisibleFamilies) {
            double[] husbPos = !fam.getHusbandId().isBlank() ? cardPositions.get(fam.getHusbandId()) : null;
            double[] wifePos = !fam.getWifeId().isBlank() ? cardPositions.get(fam.getWifeId()) : null;

            double anchorX;
            double anchorY;

            if (husbPos != null && wifePos != null) {
                double leftX = Math.min(husbPos[0], wifePos[0]);
                double rightX = Math.max(husbPos[0], wifePos[0]);
                double leftEdge = leftX + CARD_WIDTH;
                double gap = rightX - leftEdge;
                boolean sameRow = Math.abs(husbPos[1] - wifePos[1]) < 5.0;

                if (sameRow && gap >= 0 && gap <= SPOUSE_GAP + 8.0) {
                    // Directly adjacent spouses: crisp horizontal bar in the empty gap between cards
                    double midY = husbPos[1] + CARD_HEIGHT / 2.0;
                    Line spouseLine = new Line(leftEdge, midY, rightX, midY);
                    spouseLine.setStroke(spouseLineColor);
                    spouseLine.setStrokeWidth(2.4);
                    canvasPane.getChildren().add(spouseLine);
                    anchorX = (leftEdge + rightX) / 2.0;
                    anchorY = midY;
                } else if (sameRow) {
                    // Non-adjacent spouses on same row: route cleanly OVER the cards in the top gutter
                    int rowKey = (int) Math.round(husbPos[1] / 10.0);
                    int arcIdx = overheadArcCount.merge(rowKey, 1, Integer::sum);
                    double arcY = husbPos[1] - 12.0 - (arcIdx - 1) * 9.0;
                    double hTopX = husbPos[0] + CARD_WIDTH * 0.5;
                    double wTopX = wifePos[0] + CARD_WIDTH * 0.5;
                    Polyline arc = new Polyline(hTopX, husbPos[1], hTopX, arcY, wTopX, arcY, wTopX, wifePos[1]);
                    arc.setStroke(spouseLineColor);
                    arc.setStrokeWidth(1.8);
                    arc.getStrokeDashArray().addAll(6.0, 4.0);
                    canvasPane.getChildren().add(arc);
                    anchorX = (husbPos[0] + CARD_WIDTH / 2.0);
                    anchorY = husbPos[1] + CARD_HEIGHT;
                } else {
                    // Cross-generation spouses: subtle dashed line between bottom/top edges
                    double hBotX = husbPos[0] + CARD_WIDTH / 2.0;
                    double wBotX = wifePos[0] + CARD_WIDTH / 2.0;
                    Line spouseLine = new Line(hBotX, husbPos[1] + CARD_HEIGHT, wBotX, wifePos[1]);
                    spouseLine.setStroke(spouseLineColor);
                    spouseLine.setStrokeWidth(1.6);
                    spouseLine.getStrokeDashArray().addAll(5.0, 5.0);
                    canvasPane.getChildren().add(spouseLine);
                    anchorX = (hBotX + wBotX) / 2.0;
                    anchorY = Math.max(husbPos[1], wifePos[1]) + CARD_HEIGHT;
                }

                Circle unionDot = new Circle(anchorX, anchorY, 3.8, spouseLineColor);
                canvasPane.getChildren().add(unionDot);
            } else if (husbPos != null) {
                anchorX = husbPos[0] + CARD_WIDTH / 2.0;
                anchorY = husbPos[1] + CARD_HEIGHT;
            } else {
                anchorX = wifePos[0] + CARD_WIDTH / 2.0;
                anchorY = wifePos[1] + CARD_HEIGHT;
            }

            List<double[]> childAnchors = new ArrayList<>();
            for (String childId : fam.getChildIds()) {
                double[] cp = cardPositions.get(childId);
                if (cp != null) {
                    childAnchors.add(new double[]{cp[0] + CARD_WIDTH / 2.0, cp[1]});
                }
            }
            if (childAnchors.isEmpty()) continue;

            Color childLineColor = familyColors.getOrDefault(fam.getId(), Color.web("#38bdf8", 0.8));
            double busY = familyBusY.getOrDefault(fam.getId(), anchorY + 32.0);

            // Vertical stem from couple/parent anchor down to this family's dedicated horizontal lane
            Line stem = new Line(anchorX, anchorY, anchorX, busY);
            stem.setStroke(childLineColor);
            stem.setStrokeWidth(2.0);
            canvasPane.getChildren().add(stem);

            // Horizontal sibling bus along this family's dedicated lane
            double minX = anchorX;
            double maxX = anchorX;
            for (double[] ca : childAnchors) {
                minX = Math.min(minX, ca[0]);
                maxX = Math.max(maxX, ca[0]);
            }
            Line bus = new Line(minX, busY, maxX, busY);
            bus.setStroke(childLineColor);
            bus.setStrokeWidth(2.0);
            canvasPane.getChildren().add(bus);

            // Drop from sibling bus into each child's top-center
            for (double[] ca : childAnchors) {
                Polyline drop = new Polyline(ca[0], busY, ca[0], ca[1]);
                drop.setStroke(childLineColor);
                drop.setStrokeWidth(2.0);
                // Use subtle dashed drop if child skips more than one generation row
                if (ca[1] - busY > GENERATION_GAP + 20) {
                    drop.getStrokeDashArray().addAll(6.0, 4.0);
                }
                canvasPane.getChildren().add(drop);
            }
        }
    }

    private double parentAnchorX(GedcomFamily fam) {
        double[] hp = !fam.getHusbandId().isBlank() ? cardPositions.get(fam.getHusbandId()) : null;
        double[] wp = !fam.getWifeId().isBlank() ? cardPositions.get(fam.getWifeId()) : null;
        if (hp != null && wp != null) return (hp[0] + wp[0] + CARD_WIDTH) / 2.0;
        if (hp != null) return hp[0] + CARD_WIDTH / 2.0;
        if (wp != null) return wp[0] + CARD_WIDTH / 2.0;
        return 0;
    }

    private double averageChildX(GedcomDocument doc, List<String> unit) {
        double sum = 0;
        int count = 0;
        Set<String> seen = new LinkedHashSet<>();
        for (String pid : unit) {
            for (GedcomPerson child : doc.getChildren(pid)) {
                if (seen.add(child.getId())) {
                    double[] pos = cardPositions.get(child.getId());
                    if (pos != null) {
                        sum += pos[0] + CARD_WIDTH / 2.0;
                        count++;
                    }
                }
            }
        }
        return count > 0 ? sum / count : Double.MAX_VALUE;
    }

    private VBox buildPersonCard(GedcomPerson person, boolean selected) {
        VBox card = new VBox(4);
        card.setPrefSize(CARD_WIDTH, CARD_HEIGHT);
        card.setMinSize(CARD_WIDTH, CARD_HEIGHT);
        card.setMaxSize(CARD_WIDTH, CARD_HEIGHT);
        card.setPadding(new Insets(8, 10, 8, 12));
        card.setCursor(Cursor.HAND);

        // Top row: Name + Sex/ID badge
        HBox topRow = new HBox(6);
        topRow.setAlignment(Pos.CENTER_LEFT);

        Label nameLabel = new Label(person.displayFullName());
        nameLabel.setStyle("-fx-font-weight: bold; -fx-font-size: 13px; -fx-text-fill: -text-color;");
        nameLabel.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(nameLabel, Priority.ALWAYS);

        Label sexBadge = new Label(sexIcon(person.getSex()));
        sexBadge.setStyle("-fx-font-size: 11px; -fx-font-weight: bold; -fx-text-fill: " + sexAccentHex(person.getSex()) + ";");
        topRow.getChildren().addAll(nameLabel, sexBadge);

        // Middle row: lifespan
        Label lifeLabel = new Label(person.getLifeSpanLabel());
        lifeLabel.setStyle("-fx-font-size: 11.5px; -fx-text-fill: -text-muted;");

        // Bottom row: birthplace (if known)
        String bp = person.getBirthPlace().isBlank() ? "Birthplace unknown" : "📍 " + person.getBirthPlace();
        Label placeLabel = new Label(bp);
        placeLabel.setStyle("-fx-font-size: 10.5px; -fx-text-fill: -text-muted;");
        placeLabel.setMaxWidth(CARD_WIDTH - 24);

        Region spacer = new Region();
        VBox.setVgrow(spacer, Priority.ALWAYS);

        card.getChildren().addAll(topRow, lifeLabel, spacer, placeLabel);
        applyCardStyle(card, person, selected);

        card.setOnMouseClicked(ev -> {
            selectAndCenterPerson(person.getId());
            if (onPersonSelected != null) {
                onPersonSelected.accept(person.getId());
            }
            ev.consume();
        });

        return card;
    }

    private void applyCardStyle(VBox card, GedcomPerson person, boolean selected) {
        String accent = sexAccentHex(person.getSex());
        if (selected) {
            card.setStyle(
                    "-fx-background-color: -panel-bg;"
                            + "-fx-background-radius: 8;"
                            + "-fx-border-color: -accent-color, " + accent + ";"
                            + "-fx-border-width: 2.2, 0 0 0 5;"
                            + "-fx-border-radius: 8, 8;"
                            + "-fx-effect: dropshadow(gaussian, rgba(56,189,248,0.45), 14, 0.25, 0, 0);"
            );
        } else {
            card.setStyle(
                    "-fx-background-color: -panel-bg;"
                            + "-fx-background-radius: 8;"
                            + "-fx-border-color: -window-border, " + accent + ";"
                            + "-fx-border-width: 1, 0 0 0 4;"
                            + "-fx-border-radius: 8, 8;"
            );
        }
    }

    /**
     * Returns all individual IDs for trees up to {@link #FULL_TREE_RENDER_LIMIT}, or a focused
     * multi-generation neighborhood around {@code selectedId} for large GEDCOM files so JavaFX
     * stays instant and responsive.
     */
    private static Set<String> selectVisibleIndividuals(GedcomDocument doc, String selectedId) {
        if (doc.getIndividuals().size() <= FULL_TREE_RENDER_LIMIT) {
            return new LinkedHashSet<>(doc.getIndividuals().keySet());
        }
        String rootId = (selectedId != null && doc.getPerson(selectedId) != null)
                ? selectedId
                : doc.getIndividuals().keySet().iterator().next();

        Set<String> visible = new LinkedHashSet<>();
        java.util.ArrayDeque<String> queue = new java.util.ArrayDeque<>();
        visible.add(rootId);
        queue.add(rootId);

        while (!queue.isEmpty() && visible.size() < FOCUSED_BRANCH_MAX_NODES) {
            String cur = queue.poll();
            for (GedcomPerson rel : doc.getParents(cur)) {
                if (visible.size() < FOCUSED_BRANCH_MAX_NODES && visible.add(rel.getId())) queue.add(rel.getId());
            }
            for (GedcomPerson rel : doc.getSpouses(cur)) {
                if (visible.size() < FOCUSED_BRANCH_MAX_NODES && visible.add(rel.getId())) queue.add(rel.getId());
            }
            for (GedcomPerson rel : doc.getChildren(cur)) {
                if (visible.size() < FOCUSED_BRANCH_MAX_NODES && visible.add(rel.getId())) queue.add(rel.getId());
            }
        }
        return visible;
    }

    private static Map<String, Integer> computeGenerations(GedcomDocument doc, Set<String> visibleIds) {
        Map<String, Integer> gen = new HashMap<>();
        for (String id : visibleIds) {
            gen.put(id, 0);
        }
        int maxIterations = Math.min(MAX_GENERATION_DEPTH, Math.max(10, visibleIds.size()));
        for (int iter = 0; iter < maxIterations; iter++) {
            boolean changed = false;
            for (GedcomFamily fam : doc.getFamilies().values()) {
                boolean hasH = !fam.getHusbandId().isBlank() && gen.containsKey(fam.getHusbandId());
                boolean hasW = !fam.getWifeId().isBlank() && gen.containsKey(fam.getWifeId());
                if (!hasH && !hasW) continue;

                int parentGen = -1;
                if (hasH) parentGen = Math.max(parentGen, gen.get(fam.getHusbandId()));
                if (hasW) parentGen = Math.max(parentGen, gen.get(fam.getWifeId()));

                // Align spouses to the same generation row (bounded)
                if (hasH && hasW) {
                    if (gen.get(fam.getHusbandId()) < parentGen) {
                        gen.put(fam.getHusbandId(), parentGen);
                        changed = true;
                    }
                    if (gen.get(fam.getWifeId()) < parentGen) {
                        gen.put(fam.getWifeId(), parentGen);
                        changed = true;
                    }
                }
                if (parentGen >= 0 && parentGen < MAX_GENERATION_DEPTH) {
                    int childGen = parentGen + 1;
                    for (String cid : fam.getChildIds()) {
                        if (gen.containsKey(cid) && gen.get(cid) < childGen) {
                            gen.put(cid, childGen);
                            changed = true;
                        }
                    }
                }
            }
            if (!changed) break;
        }
        return gen;
    }

    private double averageParentX(GedcomDocument doc, List<String> unit) {
        double sum = 0;
        int count = 0;
        Set<String> seenParents = new LinkedHashSet<>();
        for (String pid : unit) {
            for (GedcomPerson parent : doc.getParents(pid)) {
                if (seenParents.add(parent.getId())) {
                    double[] pos = cardPositions.get(parent.getId());
                    if (pos != null) {
                        sum += pos[0] + CARD_WIDTH / 2.0;
                        count++;
                    }
                }
            }
        }
        return count > 0 ? sum / count : Double.MAX_VALUE;
    }

    private static String sexAccentHex(String sex) {
        return switch (sex != null ? sex.toUpperCase() : "U") {
            case "M" -> "#3b82f6";
            case "F" -> "#ec4899";
            case "X" -> "#a855f7";
            default -> "#64748b";
        };
    }

    private static String sexIcon(String sex) {
        return switch (sex != null ? sex.toUpperCase() : "U") {
            case "M" -> "♂";
            case "F" -> "♀";
            case "X" -> "⚧";
            default -> "•";
        };
    }
}
