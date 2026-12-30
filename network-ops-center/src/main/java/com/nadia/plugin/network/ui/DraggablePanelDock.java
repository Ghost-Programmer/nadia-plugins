package com.nadia.plugin.network.ui;

import com.nadia.app.plugin.api.PluginI18n;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.DataFormat;
import javafx.scene.input.Dragboard;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Sidebar dock container for the Network Operations Center (NOC) 3-pane layout supporting
 * drag-and-drop movement of panels between the Left and Right side docks.
 *
 * <p><b>Threading Model:</b> JavaFX Application Thread only.</p>
 */
public class DraggablePanelDock extends VBox {

    /** Custom JavaFX drag-and-drop MIME format identifying a dragged NOC panel card. */
    public static final DataFormat PANEL_DATA_FORMAT = new DataFormat("application/x-nadia-noc-panel-id");

    /**
     * Identifies which side of the 3-pane NOC workspace a dock occupies.
     */
    public enum Side {
        /** Left sidebar dock. */
        LEFT,
        /** Right sidebar dock. */
        RIGHT
    }

    /**
     * Coordinator managing drag-and-drop transfers across paired Left and Right {@link DraggablePanelDock}s.
     */
    public static final class DockCoordinator {

        /** Registry of all dockable panel cards by unique panel ID. */
        private final Map<String, DockPanelCard> cardsById = new LinkedHashMap<>();
        /** Reference to the left dock. */
        private DraggablePanelDock leftDock;
        /** Reference to the right dock. */
        private DraggablePanelDock rightDock;

        /**
         * Registers the paired Left and Right docks.
         *
         * @param left  left sidebar dock
         * @param right right sidebar dock
         */
        public void registerDocks(DraggablePanelDock left, DraggablePanelDock right) {
            this.leftDock = left;
            this.rightDock = right;
        }

        /**
         * Registers a panel card and attaches it to the specified initial dock.
         *
         * @param card        panel card to register
         * @param initialDock initial dock placement
         */
        public void addPanel(DockPanelCard card, DraggablePanelDock initialDock) {
            cardsById.put(card.getPanelId(), card);
            initialDock.attachCard(card);
        }

        /**
         * Moves a registered panel card to the target dock (or reorders it at the end if already present).
         *
         * @param panelId    unique ID of the panel card being moved
         * @param targetDock destination dock
         */
        public void movePanel(String panelId, DraggablePanelDock targetDock) {
            DockPanelCard card = cardsById.get(panelId);
            if (card == null || targetDock == null) {
                return;
            }
            if (leftDock != null) {
                leftDock.detachCard(card);
            }
            if (rightDock != null) {
                rightDock.detachCard(card);
            }
            targetDock.attachCard(card);
        }

        /**
         * Moves a panel card to the opposite dock (Left &lt;-&gt; Right).
         *
         * @param panelId unique ID of the panel card
         */
        public void moveToOppositeDock(String panelId) {
            DockPanelCard card = cardsById.get(panelId);
            if (card == null || leftDock == null || rightDock == null) {
                return;
            }
            if (leftDock.containsCard(card)) {
                movePanel(panelId, rightDock);
            } else {
                movePanel(panelId, leftDock);
            }
        }
    }

    /**
     * Draggable titled card wrapper placed inside a {@link DraggablePanelDock}.
     */
    public static final class DockPanelCard extends VBox {

        /** Unique stable identifier for drag-and-drop lookup. */
        private final String panelId;
        /** Header bar acting as the drag handle. */
        private final HBox headerBar;

        /**
         * Creates a draggable panel card with a titled drag header and optional header actions.
         *
         * @param panelId       unique panel identifier
         * @param title         localized panel title
         * @param content       inner JavaFX content node
         * @param coordinator   shared {@link DockCoordinator} for drag-and-drop &amp; quick-move
         * @param headerActions optional extra buttons placed on the right side of the header
         */
        public DockPanelCard(String panelId,
                             String title,
                             Node content,
                             DockCoordinator coordinator,
                             Node... headerActions) {
            this.panelId = panelId;
            setSpacing(0);
            setStyle("-fx-background-color: -window-bg; -fx-border-color: -window-border; "
                    + "-fx-border-width: 1px; -fx-border-radius: 8px; -fx-background-radius: 8px;");
            VBox.setVgrow(this, Priority.ALWAYS);

            // Drag handle grip icon
            Label grip = new Label("⋮⋮");
            grip.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 13px; -fx-font-weight: bold;");

            Label titleLbl = new Label(title);
            titleLbl.setStyle("-fx-text-fill: -title-color; -fx-font-size: 12.5px; -fx-font-weight: bold;");

            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);

            Button swapBtn = new Button("⇄");
            swapBtn.setTooltip(new Tooltip(PluginI18n.t(
                    "plugin.network.tooltip.move_panel_side",
                    "Move panel to the opposite side (or drag header)")));
            swapBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: -text-muted; "
                    + "-fx-border-color: -input-border; -fx-border-radius: 5px; -fx-background-radius: 5px; "
                    + "-fx-font-size: 11px; -fx-padding: 1 6; -fx-cursor: hand;");
            swapBtn.setOnAction(e -> {
                if (coordinator != null) {
                    coordinator.moveToOppositeDock(panelId);
                }
            });

            headerBar = new HBox(6);
            headerBar.setAlignment(Pos.CENTER_LEFT);
            headerBar.setPadding(new Insets(7, 9, 7, 9));
            headerBar.setCursor(Cursor.OPEN_HAND);
            headerBar.setStyle("-fx-background-color: -header-bg; -fx-border-color: -window-border; "
                    + "-fx-border-width: 0 0 1px 0; -fx-background-radius: 8px 8px 0 0;");
            headerBar.getChildren().addAll(grip, titleLbl, spacer);
            if (headerActions != null) {
                for (Node act : headerActions) {
                    if (act != null) {
                        headerBar.getChildren().add(act);
                    }
                }
            }
            headerBar.getChildren().add(swapBtn);

            // Enable JavaFX drag-and-drop initiation from the card header
            headerBar.setOnDragDetected(event -> {
                Dragboard db = startDragAndDrop(TransferMode.MOVE);
                ClipboardContent cc = new ClipboardContent();
                cc.put(PANEL_DATA_FORMAT, panelId);
                cc.putString(panelId);
                db.setContent(cc);
                setOpacity(0.55);
                event.consume();
            });
            setOnDragDone(event -> {
                setOpacity(1.0);
                event.consume();
            });

            VBox bodyWrap = new VBox(content);
            bodyWrap.setPadding(new Insets(8));
            VBox.setVgrow(content, Priority.ALWAYS);
            VBox.setVgrow(bodyWrap, Priority.ALWAYS);

            getChildren().addAll(headerBar, bodyWrap);
        }

        /**
         * Returns the unique identifier of this panel card.
         *
         * @return panel ID
         */
        public String getPanelId() {
            return panelId;
        }
    }

    /** Side of the 3-pane workspace this dock occupies. */
    private final Side side;
    /** Shared coordinator for moving panels between Left and Right docks. */
    private final DockCoordinator coordinator;
    /** Vertical container holding active {@link DockPanelCard} instances. */
    private final VBox cardContainer = new VBox(8);
    /** Subtle dashed drop-zone hint shown when no panels are docked on this side. */
    private final Label emptyHintLabel;
    /** Ordered list of panel cards currently attached to this dock. */
    private final List<DockPanelCard> attachedCards = new ArrayList<>();

    /**
     * Constructs a {@code DraggablePanelDock} for the given side.
     *
     * @param side        {@link Side#LEFT} or {@link Side#RIGHT}
     * @param coordinator shared {@link DockCoordinator}
     */
    public DraggablePanelDock(Side side, DockCoordinator coordinator) {
        this.side = side;
        this.coordinator = coordinator;

        setSpacing(6);
        setPadding(new Insets(6));
        setMinWidth(175);
        setPrefWidth(275);
        applyNormalStyle();

        String sideLabel = side == Side.LEFT
                ? PluginI18n.t("plugin.network.ui.left_panel", "Left Panel")
                : PluginI18n.t("plugin.network.ui.right_panel", "Right Panel");
        Label dockHeader = new Label(sideLabel);
        dockHeader.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 10.5px; -fx-font-weight: bold;");

        emptyHintLabel = new Label(PluginI18n.t(
                "plugin.network.ui.drop_panel_here",
                "Drag a panel header here to dock it on this side."));
        emptyHintLabel.setWrapText(true);
        emptyHintLabel.setAlignment(Pos.CENTER);
        emptyHintLabel.setMaxWidth(Double.MAX_VALUE);
        emptyHintLabel.setPadding(new Insets(24, 12, 24, 12));
        emptyHintLabel.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 11px; "
                + "-fx-border-color: -input-border; -fx-border-style: dashed; "
                + "-fx-border-radius: 8px; -fx-background-radius: 8px;");

        cardContainer.setFillWidth(true);
        VBox.setVgrow(cardContainer, Priority.ALWAYS);

        ScrollPane scroll = new ScrollPane(cardContainer);
        scroll.setFitToWidth(true);
        scroll.setFitToHeight(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setStyle("-fx-background-color: transparent; -fx-background: transparent; -fx-border-color: transparent;");
        VBox.setVgrow(scroll, Priority.ALWAYS);

        getChildren().addAll(dockHeader, scroll);
        wireDropHandlers();
        refreshEmptyState();
    }

    /**
     * Returns which side this dock occupies.
     *
     * @return dock {@link Side}
     */
    public Side getSide() {
        return side;
    }

    /**
     * Returns whether this dock currently contains the specified panel card.
     *
     * @param card panel card to check
     * @return {@code true} if attached
     */
    public boolean containsCard(DockPanelCard card) {
        return attachedCards.contains(card);
    }

    /**
     * Attaches a panel card to this dock and refreshes the empty-state hint.
     *
     * @param card panel card to attach
     */
    void attachCard(DockPanelCard card) {
        if (!attachedCards.contains(card)) {
            attachedCards.add(card);
            cardContainer.getChildren().add(card);
        }
        refreshEmptyState();
    }

    /**
     * Detaches a panel card from this dock and refreshes the empty-state hint.
     *
     * @param card panel card to detach
     */
    void detachCard(DockPanelCard card) {
        if (attachedCards.remove(card)) {
            cardContainer.getChildren().remove(card);
        }
        refreshEmptyState();
    }

    /**
     * Configures JavaFX drag-over, drag-entered, drag-exited, and drag-dropped handlers so any
     * {@link DockPanelCard} can be dropped onto this dock.
     */
    private void wireDropHandlers() {
        setOnDragOver(event -> {
            if (event.getDragboard().hasContent(PANEL_DATA_FORMAT)) {
                event.acceptTransferModes(TransferMode.MOVE);
            }
            event.consume();
        });
        setOnDragEntered(event -> {
            if (event.getDragboard().hasContent(PANEL_DATA_FORMAT)) {
                applyDropHighlightStyle();
            }
            event.consume();
        });
        setOnDragExited(event -> {
            applyNormalStyle();
            event.consume();
        });
        setOnDragDropped(event -> {
            Dragboard db = event.getDragboard();
            boolean success = false;
            if (db.hasContent(PANEL_DATA_FORMAT)) {
                Object raw = db.getContent(PANEL_DATA_FORMAT);
                if (raw instanceof String panelId && coordinator != null) {
                    coordinator.movePanel(panelId, this);
                    success = true;
                }
            }
            applyNormalStyle();
            event.setDropCompleted(success);
            event.consume();
        });
    }

    /**
     * Toggles the dashed empty-drop-zone hint when the dock has zero attached panel cards.
     */
    private void refreshEmptyState() {
        if (attachedCards.isEmpty()) {
            if (!cardContainer.getChildren().contains(emptyHintLabel)) {
                cardContainer.getChildren().add(emptyHintLabel);
            }
        } else {
            cardContainer.getChildren().remove(emptyHintLabel);
        }
    }

    /**
     * Applies the resting dock background and border style using Nadia theme variables.
     */
    private void applyNormalStyle() {
        setStyle("-fx-background-color: -input-bg; -fx-border-color: -window-border; "
                + "-fx-border-width: 1px; -fx-border-radius: 8px; -fx-background-radius: 8px;");
    }

    /**
     * Applies an accent drop-target highlight while a panel card is being dragged over this dock.
     */
    private void applyDropHighlightStyle() {
        setStyle("-fx-background-color: rgba(56, 189, 248, 0.10); -fx-border-color: -accent-color; "
                + "-fx-border-width: 2px; -fx-border-radius: 8px; -fx-background-radius: 8px;");
    }
}
