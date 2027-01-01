package com.nadia.plugin.genealogy.ui;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginChatTurn;
import com.nadia.plugin.genealogy.model.GedcomDocument;
import com.nadia.plugin.genealogy.model.GedcomPerson;
import com.nadia.plugin.genealogy.service.GedcomService;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.io.File;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Direct-to-Genealogist chat panel hosted inside Nadia's bottom dock container whenever
 * the Genealogy view is open.
 * <p>
 * Routes every message directly to the {@code Genealogist} staff persona via
 * {@link NadiaPluginContext#submitChatQuery} with active GEDCOM file and selected-person
 * context so edits made by the Genealogist immediately reflect in the open tree and auto-save.
 */
public class GenealogistChatPanel extends BorderPane {

    private static final String STAFF_NAME = "Genealogist";

    private final GedcomService gedcomService;
    private final NadiaPluginContext pluginContext;
    private String sessionId = "genealogy-chat-" + UUID.randomUUID();

    private final VBox messagesBox = new VBox(8);
    private final ScrollPane scrollPane = new ScrollPane(messagesBox);
    private final TextArea inputArea = new TextArea();
    private final Button sendBtn = new Button("Send");
    private final Label contextBadge = new Label("No GEDCOM loaded");
    private final Label statusLabel = new Label("Direct to Genealogist");

    private volatile GedcomPerson selectedPerson;
    private volatile boolean busy = false;

    public GenealogistChatPanel(GedcomService gedcomService, NadiaPluginContext pluginContext) {
        this.gedcomService = gedcomService;
        this.pluginContext = pluginContext;

        setStyle("-fx-background-color: -window-bg;");
        setTop(buildHeader());
        setCenter(buildMessageStream());
        setBottom(buildInputBar());

        if (gedcomService != null) {
            gedcomService.addChangeListener(() -> Platform.runLater(this::refreshContextBadge));
        }
        refreshContextBadge();
        appendSystemWelcome();
    }

    public void setSelectedPerson(GedcomPerson person) {
        this.selectedPerson = person;
        Platform.runLater(this::refreshContextBadge);
    }

    private HBox buildHeader() {
        HBox header = new HBox(10);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(6, 12, 6, 12));
        header.setStyle("-fx-background-color: -header-bg; -fx-border-color: -window-border; -fx-border-width: 0 0 1 0;");

        Label title = new Label("🌳 Genealogist Chat");
        title.setStyle("-fx-font-weight: bold; -fx-font-size: 13px; -fx-text-fill: -title-color;");

        contextBadge.setStyle("-fx-font-size: 11px; -fx-text-fill: -text-muted; -fx-background-color: -input-bg; -fx-padding: 2 8; -fx-background-radius: 10;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        statusLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: -text-muted;");

        Button clearBtn = new Button("Clear");
        clearBtn.setStyle("-fx-font-size: 11px; -fx-padding: 3 8;");
        clearBtn.setOnAction(e -> {
            sessionId = "genealogy-chat-" + UUID.randomUUID();
            messagesBox.getChildren().clear();
            appendSystemWelcome();
        });

        header.getChildren().addAll(title, contextBadge, spacer, statusLabel, clearBtn);
        return header;
    }

    private ScrollPane buildMessageStream() {
        messagesBox.setPadding(new Insets(10, 12, 10, 12));
        messagesBox.setFillWidth(true);
        messagesBox.setStyle("-fx-background-color: -window-bg;");

        scrollPane.setFitToWidth(true);
        scrollPane.setStyle("-fx-background: -window-bg; -fx-background-color: -window-bg; -fx-border-color: transparent;");
        return scrollPane;
    }

    private HBox buildInputBar() {
        HBox bar = new HBox(8);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(6, 12, 8, 12));
        bar.setStyle("-fx-background-color: -panel-bg; -fx-border-color: -window-border; -fx-border-width: 1 0 0 0;");

        inputArea.setPromptText("Ask the Genealogist about this family tree, relationships, records, or edits... (Enter to send)");
        inputArea.setPrefRowCount(2);
        inputArea.setMaxHeight(64);
        inputArea.setWrapText(true);
        HBox.setHgrow(inputArea, Priority.ALWAYS);

        inputArea.setOnKeyPressed(ev -> {
            if (ev.getCode() == KeyCode.ENTER && !ev.isShiftDown()) {
                ev.consume();
                sendCurrentMessage();
            }
        });

        sendBtn.setStyle("-fx-background-color: -accent-color; -fx-text-fill: white; -fx-font-weight: bold; -fx-padding: 8 16; -fx-background-radius: 6;");
        sendBtn.setOnAction(e -> sendCurrentMessage());

        bar.getChildren().addAll(inputArea, sendBtn);
        return bar;
    }

    private void appendSystemWelcome() {
        appendBubble("🌳 Genealogist",
                "Ready to assist with your family tree. Ask me to trace relationships, inspect or edit people, attach census/occupation facts, validate timelines, or research historical records.",
                false);
    }

    private void refreshContextBadge() {
        GedcomDocument doc = gedcomService != null ? gedcomService.getActiveDocument() : null;
        String filePart = (doc != null && doc.getSourcePath() != null)
                ? doc.getSourcePath().getFileName().toString()
                : (doc != null && !doc.getIndividuals().isEmpty() ? "Unsaved Tree (" + doc.getIndividuals().size() + ")" : "No GEDCOM loaded");
        GedcomPerson sel = this.selectedPerson;
        if (sel != null) {
            contextBadge.setText(filePart + "  •  Selected: " + sel.displayFullName() + " (" + sel.getId() + ")");
        } else {
            contextBadge.setText(filePart);
        }
    }

    private void sendCurrentMessage() {
        if (busy) return;
        String userText = inputArea.getText();
        if (userText == null || userText.isBlank()) return;

        inputArea.clear();
        appendBubble("You", userText.trim(), true);

        if (pluginContext == null) {
            appendBubble("🌳 Genealogist", "Host chat context is unavailable in standalone mode.", false);
            return;
        }

        busy = true;
        sendBtn.setDisable(true);
        statusLabel.setText("Genealogist is thinking...");

        String enrichedPrompt = buildEnrichedPrompt(userText.trim());
        List<File> attached = List.of();
        GedcomDocument doc = gedcomService != null ? gedcomService.getActiveDocument() : null;
        if (doc != null && doc.getSourcePath() != null && doc.getSourcePath().toFile().exists()) {
            attached = List.of(doc.getSourcePath().toFile());
        }
        final List<File> finalAttached = attached;

        CompletableFuture.runAsync(() -> {
            try {
                final boolean[] streamedAny = {false};
                List<PluginChatTurn> turns = pluginContext.submitChatQuery(
                        sessionId,
                        enrichedPrompt,
                        finalAttached,
                        STAFF_NAME,
                        (staff, reply) -> {
                            if (reply != null && !reply.isBlank()) {
                                streamedAny[0] = true;
                                String speaker = (staff != null && !staff.isBlank()) ? "🌳 " + staff : "🌳 Genealogist";
                                Platform.runLater(() -> appendBubble(speaker, reply, false));
                            }
                        }
                );
                if (!streamedAny[0] && turns != null && !turns.isEmpty()) {
                    for (PluginChatTurn turn : turns) {
                        if (turn != null && turn.text() != null && !turn.text().isBlank()) {
                            String speaker = (turn.staffName() != null && !turn.staffName().isBlank())
                                    ? "🌳 " + turn.staffName() : "🌳 Genealogist";
                            Platform.runLater(() -> appendBubble(speaker, turn.text(), false));
                        }
                    }
                }
            } catch (Exception ex) {
                Platform.runLater(() -> appendBubble("⚠ Error", "Failed to reach Genealogist: " + ex.getMessage(), false));
            } finally {
                Platform.runLater(() -> {
                    busy = false;
                    sendBtn.setDisable(false);
                    statusLabel.setText("Direct to Genealogist");
                    inputArea.requestFocus();
                });
            }
        });
    }

    private String buildEnrichedPrompt(String rawPrompt) {
        StringBuilder sb = new StringBuilder();
        GedcomDocument doc = gedcomService != null ? gedcomService.getActiveDocument() : null;
        if (doc != null) {
            sb.append("[Genealogy Context: ");
            if (doc.getSourcePath() != null) {
                sb.append("Active GEDCOM file='").append(doc.getSourcePath().toAbsolutePath()).append("', ");
            }
            sb.append("Individuals=").append(doc.getIndividuals().size())
                    .append(", Families=").append(doc.getFamilies().size());
            GedcomPerson sel = this.selectedPerson;
            if (sel != null) {
                sb.append(", Currently Selected Person=").append(sel.displayFullName())
                        .append(" (").append(sel.getId()).append(")");
            }
            sb.append("]\n\n");
        }
        sb.append(rawPrompt);
        return sb.toString();
    }

    private void appendBubble(String speaker, String message, boolean isUser) {
        VBox bubble = new VBox(3);
        bubble.setPadding(new Insets(7, 10, 7, 10));
        bubble.setMaxWidth(Double.MAX_VALUE);

        if (isUser) {
            bubble.setStyle("-fx-background-color: -input-bg; -fx-border-color: -accent-color; -fx-border-width: 0 0 0 3; -fx-background-radius: 6; -fx-border-radius: 6;");
        } else {
            bubble.setStyle("-fx-background-color: -panel-bg; -fx-border-color: -window-border; -fx-border-width: 1; -fx-background-radius: 6; -fx-border-radius: 6;");
        }

        Label speakerLbl = new Label(speaker);
        speakerLbl.setStyle("-fx-font-weight: bold; -fx-font-size: 11px; -fx-text-fill: " + (isUser ? "-accent-color" : "-title-color") + ";");

        Label bodyLbl = new Label(message);
        bodyLbl.setWrapText(true);
        bodyLbl.setStyle("-fx-font-size: 12px; -fx-text-fill: -text-color;");

        bubble.getChildren().addAll(speakerLbl, bodyLbl);
        messagesBox.getChildren().add(bubble);

        Platform.runLater(() -> scrollPane.setVvalue(1.0));
    }
}
