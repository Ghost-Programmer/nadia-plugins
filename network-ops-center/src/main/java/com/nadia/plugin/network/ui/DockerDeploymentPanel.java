package com.nadia.plugin.network.ui;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginChatTurn;
import com.nadia.app.plugin.api.PluginI18n;
import com.nadia.plugin.network.service.DockerComposeDeployService;
import com.nadia.plugin.network.service.DockerComposeDeployService.ComposeContainerStatus;
import com.nadia.plugin.network.service.DockerComposeDeployService.DeploymentResult;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.stage.FileChooser;

import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * First control panel docked in the Right Panel of the Network Operations Center (draggable between
 * Right and Left docks): <b>Docker Deployment</b>.
 *
 * <p>Features:
 * <ul>
 *   <li>Drag-and-drop zone (plus file picker) for Docker Compose files ({@code *.yml}, {@code *.yaml}).</li>
 *   <li>Live startup list below the drop zone tracking every container in the compose file.</li>
 *   <li>Dedicated Errors field with one-click Copy to Clipboard.</li>
 *   <li>Automatic handoff to the <b>Network Operations Engineer</b> staff persona on error to analyze
 *       the failure and display actionable remediation feedback directly in the panel.</li>
 * </ul>
 * </p>
 *
 * <p><b>Threading Model:</b> UI mutations run on the JavaFX Application Thread; compose deployments
 * and {@code Network Operations Engineer} LLM reviews execute on virtual threads.</p>
 */
public class DockerDeploymentPanel extends VBox {

    /** Backing Docker Compose parser &amp; deployment service. */
    private final DockerComposeDeployService deployService;
    /** Optional host plugin context used to invoke the {@code Network Operations Engineer} on errors. */
    private final NadiaPluginContext pluginContext;
    /** Optional callback invoked when a deployment completes so Monitored Systems refreshes Docker containers. */
    private final Runnable onDeploymentFinished;

    /** Dashed drag-and-drop target box for compose files. */
    private final VBox dropZone = new VBox(5);
    /** Label showing the currently loaded compose file name. */
    private final Label fileNameLabel = new Label(PluginI18n.t(
            "plugin.network.ui.docker_deploy_no_file", "No compose file loaded"));
    /** Action button re-running {@code docker compose up -d} for the loaded file. */
    private final Button deployBtn = new Button(PluginI18n.t("plugin.network.ui.docker_deploy_up", "▶ Deploy"));
    /** Action button stopping the stack via {@code docker compose down}. */
    private final Button downBtn = new Button(PluginI18n.t("plugin.network.ui.docker_deploy_down", "⏹ Down"));
    /** Live container startup list displayed directly below the drop zone. */
    private final VBox containersBox = new VBox(4);
    /** Read-only error console allowing operators to inspect and copy deployment errors. */
    private final TextArea errorsArea = new TextArea();
    /** Feedback area showing the Network Operations Engineer's review when deployment errors occur. */
    private final TextArea feedbackArea = new TextArea();
    /** Inline status label for deployment and clipboard feedback. */
    private final Label statusLabel = new Label("");

    /** Currently selected Docker Compose file path (nullable until dropped or browsed). */
    private volatile Path currentComposeFile;
    /** Prevents concurrent overlapping compose deployments. */
    private final AtomicBoolean deployInProgress = new AtomicBoolean(false);

    /**
     * Constructs a {@code DockerDeploymentPanel}.
     *
     * @param deployService        Docker Compose deployment service
     * @param pluginContext        optional host {@link NadiaPluginContext} for Network Operations Engineer review
     * @param onDeploymentFinished optional callback fired after deployment finishes
     */
    public DockerDeploymentPanel(DockerComposeDeployService deployService,
                                 NadiaPluginContext pluginContext,
                                 Runnable onDeploymentFinished) {
        this.deployService = deployService != null ? deployService : new DockerComposeDeployService();
        this.pluginContext = pluginContext;
        this.onDeploymentFinished = onDeploymentFinished;

        setSpacing(8);
        setFillWidth(true);
        VBox.setVgrow(this, Priority.ALWAYS);

        // 1. Compose File Drag-and-Drop Zone
        buildDropZone();

        // 2. Action Buttons Row (Deploy / Down / Browse)
        deployBtn.setDisable(true);
        deployBtn.setStyle("-fx-background-color: rgba(16, 185, 129, 0.22); -fx-text-fill: #6ee7b7; "
                + "-fx-border-color: rgba(16, 185, 129, 0.55); -fx-border-radius: 6px; -fx-background-radius: 6px; "
                + "-fx-font-size: 11px; -fx-font-weight: bold; -fx-padding: 4 10; -fx-cursor: hand;");
        deployBtn.setOnAction(e -> startDeployment());

        downBtn.setDisable(true);
        downBtn.setStyle("-fx-background-color: rgba(239, 68, 68, 0.18); -fx-text-fill: #fca5a5; "
                + "-fx-border-color: rgba(239, 68, 68, 0.45); -fx-border-radius: 6px; -fx-background-radius: 6px; "
                + "-fx-font-size: 11px; -fx-font-weight: bold; -fx-padding: 4 10; -fx-cursor: hand;");
        downBtn.setOnAction(e -> stopDeployment());

        Button browseBtn = new Button(PluginI18n.t("plugin.network.ui.docker_deploy_browse", "📂 Browse"));
        browseBtn.setStyle("-fx-background-color: -window-border; -fx-text-fill: -text-color; "
                + "-fx-border-radius: 6px; -fx-background-radius: 6px; "
                + "-fx-font-size: 11px; -fx-padding: 4 8; -fx-cursor: hand;");
        browseBtn.setOnAction(e -> browseComposeFile());

        Region actSpacer = new Region();
        HBox.setHgrow(actSpacer, Priority.ALWAYS);
        HBox actionsRow = new HBox(6, deployBtn, downBtn, actSpacer, browseBtn);
        actionsRow.setAlignment(Pos.CENTER_LEFT);

        // 3. Container Startup Section (below drop zone)
        Label containersHeader = sectionLabel(PluginI18n.t(
                "plugin.network.ui.docker_deploy_containers", "Container Startup"));
        containersBox.setFillWidth(true);
        showEmptyContainersHint();

        ScrollPane containersScroll = new ScrollPane(containersBox);
        containersScroll.setFitToWidth(true);
        containersScroll.setPrefHeight(130);
        containersScroll.setMinHeight(80);
        containersScroll.setStyle("-fx-background-color: -input-bg; -fx-background: -input-bg; "
                + "-fx-border-color: -window-border; -fx-border-radius: 6px; -fx-background-radius: 6px;");

        // 4. Errors Section + Copy Button
        Label errorsHeader = sectionLabel(PluginI18n.t("plugin.network.ui.docker_deploy_errors", "Errors"));
        Region errSpacer = new Region();
        HBox.setHgrow(errSpacer, Priority.ALWAYS);

        Button copyErrBtn = smallBtn(PluginI18n.t("plugin.network.ui.copy", "📋 Copy"), () -> {
            String txt = errorsArea.getText();
            if (txt != null && !txt.isBlank()) {
                copyToClipboard(txt);
                statusLabel.setText(PluginI18n.t("plugin.network.ui.errors_copied", "📋 Errors copied to clipboard"));
            }
        });
        Button clearErrBtn = smallBtn("🗑", () -> errorsArea.clear());
        clearErrBtn.setTooltip(new Tooltip(PluginI18n.t("plugin.network.ui.clear_errors", "Clear errors")));

        HBox errHeaderRow = new HBox(5, errorsHeader, errSpacer, copyErrBtn, clearErrBtn);
        errHeaderRow.setAlignment(Pos.CENTER_LEFT);

        errorsArea.setEditable(false);
        errorsArea.setWrapText(true);
        errorsArea.setPrefRowCount(4);
        errorsArea.setPromptText(PluginI18n.t(
                "plugin.network.ui.docker_deploy_errors_placeholder",
                "Deployment errors will appear here..."));
        errorsArea.setStyle("-fx-font-family: 'Consolas', 'Courier New', monospace; -fx-font-size: 10.5px; "
                + "-fx-control-inner-background: -input-bg; -fx-text-fill: #fca5a5; "
                + "-fx-border-color: -input-border; -fx-border-radius: 6px; -fx-background-radius: 6px;");

        // 5. Network Operations Engineer Review Feedback Section
        Label fbHeader = sectionLabel(PluginI18n.t(
                "plugin.network.ui.docker_deploy_noc_feedback", "👷 NOC Engineer Feedback"));
        Region fbSpacer = new Region();
        HBox.setHgrow(fbSpacer, Priority.ALWAYS);

        Button reviewBtn = smallBtn(PluginI18n.t("plugin.network.ui.ask_noc_review", "🔍 Review"), () -> {
            String errs = errorsArea.getText();
            if (errs != null && !errs.isBlank()) {
                requestNocEngineerReview(currentComposeFile, -1, List.of(), errs);
            }
        });
        reviewBtn.setTooltip(new Tooltip(PluginI18n.t(
                "plugin.network.tooltip.ask_noc_review",
                "Ask Network Operations Engineer to review the current errors")));

        Button copyFbBtn = smallBtn("📋", () -> {
            String txt = feedbackArea.getText();
            if (txt != null && !txt.isBlank()) {
                copyToClipboard(txt);
                statusLabel.setText(PluginI18n.t("plugin.network.ui.feedback_copied", "📋 Feedback copied to clipboard"));
            }
        });
        copyFbBtn.setTooltip(new Tooltip(PluginI18n.t("plugin.network.ui.copy_feedback", "Copy feedback")));

        HBox fbHeaderRow = new HBox(5, fbHeader, fbSpacer, reviewBtn, copyFbBtn);
        fbHeaderRow.setAlignment(Pos.CENTER_LEFT);

        feedbackArea.setEditable(false);
        feedbackArea.setWrapText(true);
        feedbackArea.setPrefRowCount(5);
        feedbackArea.setPromptText(PluginI18n.t(
                "plugin.network.ui.docker_deploy_feedback_placeholder",
                "On error, the Network Operations Engineer automatically reviews the failure and provides feedback here..."));
        feedbackArea.setStyle("-fx-font-size: 11px; -fx-control-inner-background: -input-bg; "
                + "-fx-text-fill: -text-color; -fx-border-color: -input-border; "
                + "-fx-border-radius: 6px; -fx-background-radius: 6px;");
        VBox.setVgrow(feedbackArea, Priority.ALWAYS);

        statusLabel.setWrapText(true);
        statusLabel.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 10.5px;");

        getChildren().addAll(
                dropZone, actionsRow,
                containersHeader, containersScroll,
                errHeaderRow, errorsArea,
                fbHeaderRow, feedbackArea,
                statusLabel);
    }

    /**
     * Builds the drag-and-drop target zone accepting Docker Compose YAML files.
     */
    private void buildDropZone() {
        dropZone.setAlignment(Pos.CENTER);
        dropZone.setPadding(new Insets(12, 10, 12, 10));
        applyNormalDropZoneStyle();

        Label icon = new Label("🐳");
        icon.setStyle("-fx-font-size: 20px;");

        Label prompt = new Label(PluginI18n.t(
                "plugin.network.ui.docker_deploy_drop_hint",
                "Drag & drop docker-compose.yml here"));
        prompt.setWrapText(true);
        prompt.setStyle("-fx-text-fill: -title-color; -fx-font-size: 11.5px; -fx-font-weight: bold;");

        fileNameLabel.setWrapText(true);
        fileNameLabel.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 10.5px;");

        dropZone.getChildren().addAll(icon, prompt, fileNameLabel);

        dropZone.setOnDragOver(event -> {
            Dragboard db = event.getDragboard();
            if (db.hasFiles() && findFirstComposeFile(db.getFiles()) != null) {
                event.acceptTransferModes(TransferMode.COPY_OR_MOVE);
                applyHighlightDropZoneStyle();
            }
            event.consume();
        });
        dropZone.setOnDragExited(event -> {
            applyNormalDropZoneStyle();
            event.consume();
        });
        dropZone.setOnDragDropped(event -> {
            Dragboard db = event.getDragboard();
            boolean accepted = false;
            if (db.hasFiles()) {
                File compose = findFirstComposeFile(db.getFiles());
                if (compose != null) {
                    loadComposeFile(compose.toPath(), true);
                    accepted = true;
                }
            }
            applyNormalDropZoneStyle();
            event.setDropCompleted(accepted);
            event.consume();
        });
    }

    /**
     * Opens a native file chooser filtered to Docker Compose YAML files.
     */
    private void browseComposeFile() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(PluginI18n.t("plugin.network.ui.docker_deploy_choose_file", "Select Docker Compose File"));
        chooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("Docker Compose (*.yml, *.yaml)", "*.yml", "*.yaml"),
                new FileChooser.ExtensionFilter("All Files", "*.*"));
        File selected = chooser.showOpenDialog(getScene() != null ? getScene().getWindow() : null);
        if (selected != null) {
            loadComposeFile(selected.toPath(), true);
        }
    }

    /**
     * Loads a Docker Compose file, populates the service startup list, and optionally starts deployment.
     *
     * @param composePath path to the compose file
     * @param autoDeploy  when {@code true}, immediately starts {@code docker compose up -d}
     */
    public void loadComposeFile(Path composePath, boolean autoDeploy) {
        if (composePath == null) {
            return;
        }
        this.currentComposeFile = composePath;
        fileNameLabel.setText("📄 " + composePath.getFileName().toString());
        fileNameLabel.setTooltip(new Tooltip(composePath.toAbsolutePath().toString()));
        deployBtn.setDisable(false);
        downBtn.setDisable(false);

        try {
            List<String> services = DockerComposeDeployService.parseComposeServices(composePath);
            List<ComposeContainerStatus> initial = services.stream()
                    .map(s -> new ComposeContainerStatus(
                            s, s, DockerComposeDeployService.ContainerDeployState.PENDING, "Ready"))
                    .toList();
            renderContainers(initial);
        } catch (Exception ex) {
            errorsArea.setText("Failed to read compose file: " + ex.getMessage());
        }

        if (autoDeploy) {
            startDeployment();
        }
    }

    /**
     * Starts {@code docker compose -f <file> up -d} asynchronously, streaming container startup state
     * and errors, and automatically invoking the {@code Network Operations Engineer} on failure.
     */
    private void startDeployment() {
        Path file = currentComposeFile;
        if (file == null || !deployInProgress.compareAndSet(false, true)) {
            return;
        }
        deployBtn.setDisable(true);
        downBtn.setDisable(true);
        errorsArea.clear();
        feedbackArea.clear();
        statusLabel.setText("⏳ " + PluginI18n.t("plugin.network.ui.docker_deploying", "Deploying compose stack..."));

        Thread.ofVirtual().name("noc-docker-compose-deploy").start(() -> {
            try {
                DeploymentResult result = deployService.deployCompose(
                        file,
                        statuses -> Platform.runLater(() -> renderContainers(statuses)),
                        errLine -> Platform.runLater(() -> {
                            if (!errorsArea.getText().isEmpty()) {
                                errorsArea.appendText("\n");
                            }
                            errorsArea.appendText(errLine);
                        })
                );

                Platform.runLater(() -> {
                    renderContainers(result.containers());
                    if (result.isSuccess()) {
                        statusLabel.setText("✅ " + PluginI18n.t(
                                "plugin.network.ui.docker_deploy_success",
                                "Compose stack started ({0} container(s))", result.containers().size()));
                    } else {
                        if (errorsArea.getText().isBlank() && result.errorText() != null && !result.errorText().isBlank()) {
                            errorsArea.setText(result.errorText());
                        }
                        statusLabel.setText("⚠ " + PluginI18n.t(
                                "plugin.network.ui.docker_deploy_failed",
                                "Deployment failed (exit {0}) — requesting NOC Engineer review...", result.exitCode()));
                        requestNocEngineerReview(file, result.exitCode(), result.containers(), errorsArea.getText());
                    }
                    deployBtn.setDisable(false);
                    downBtn.setDisable(false);
                });

                if (onDeploymentFinished != null) {
                    onDeploymentFinished.run();
                }
            } finally {
                deployInProgress.set(false);
            }
        });
    }

    /**
     * Stops the active compose stack via {@code docker compose down} on a virtual thread.
     */
    private void stopDeployment() {
        Path file = currentComposeFile;
        if (file == null || !deployInProgress.compareAndSet(false, true)) {
            return;
        }
        deployBtn.setDisable(true);
        downBtn.setDisable(true);
        statusLabel.setText("⏳ Stopping compose stack...");

        Thread.ofVirtual().name("noc-docker-compose-down").start(() -> {
            try {
                int exit = deployService.downCompose(file, errLine -> Platform.runLater(() -> {
                    if (!errorsArea.getText().isEmpty()) errorsArea.appendText("\n");
                    errorsArea.appendText(errLine);
                }));
                Platform.runLater(() -> {
                    statusLabel.setText(exit == 0 ? "⏹ Compose stack stopped" : "⚠ docker compose down failed (exit " + exit + ")");
                    deployBtn.setDisable(false);
                    downBtn.setDisable(false);
                });
                if (onDeploymentFinished != null) {
                    onDeploymentFinished.run();
                }
            } finally {
                deployInProgress.set(false);
            }
        });
    }

    /**
     * Sends the deployment error details and compose file to the {@code Network Operations Engineer}
     * staff persona via {@link NadiaPluginContext#submitChatQuery} and displays the feedback.
     *
     * @param composeFile path to the compose file
     * @param exitCode    process exit code
     * @param containers  final container status list
     * @param errorText   captured error output
     */
    private void requestNocEngineerReview(Path composeFile,
                                          int exitCode,
                                          List<ComposeContainerStatus> containers,
                                          String errorText) {
        if (pluginContext == null) {
            feedbackArea.setText("Network Operations Engineer review unavailable (no active Nadia host context).");
            return;
        }
        feedbackArea.setText("⏳ " + PluginI18n.t(
                "plugin.network.ui.noc_engineer_reviewing",
                "Network Operations Engineer is reviewing the error..."));

        StringBuilder prompt = new StringBuilder();
        prompt.append("A Docker Compose deployment failed in the Network Operations Center.\n");
        if (composeFile != null) {
            prompt.append("Compose file: ").append(composeFile.toAbsolutePath()).append("\n");
        }
        if (exitCode >= 0) {
            prompt.append("Exit code: ").append(exitCode).append("\n");
        }
        if (containers != null && !containers.isEmpty()) {
            prompt.append("Container states:\n");
            for (ComposeContainerStatus c : containers) {
                prompt.append("- ").append(c.serviceName()).append(" [").append(c.state().getLabel())
                        .append("]: ").append(c.detail()).append("\n");
            }
        }
        prompt.append("\nError output:\n```\n").append(errorText != null ? errorText : "").append("\n```\n\n");
        prompt.append("Please review this Docker Compose deployment error, identify the root cause, and provide concise, actionable steps to fix it.");

        List<File> attachments = (composeFile != null && composeFile.toFile().isFile())
                ? List.of(composeFile.toFile())
                : List.of();

        Thread.ofVirtual().name("noc-engineer-error-review").start(() -> {
            try {
                String sessionId = "noc-docker-deploy-" + UUID.randomUUID();
                StringBuilder replyBuf = new StringBuilder();
                List<PluginChatTurn> turns = pluginContext.submitChatQuery(
                        sessionId,
                        prompt.toString(),
                        attachments,
                        "Network Operations Engineer",
                        (staffName, reply) -> {
                            if (reply != null && !reply.isBlank()) {
                                Platform.runLater(() -> feedbackArea.setText(reply.trim()));
                            }
                        });
                if (turns != null) {
                    for (PluginChatTurn t : turns) {
                        if (t != null && t.text() != null && !t.text().isBlank()) {
                            if (replyBuf.length() > 0) replyBuf.append("\n\n");
                            replyBuf.append(t.text().trim());
                        }
                    }
                }
                String finalFeedback = replyBuf.toString();
                Platform.runLater(() -> {
                    if (!finalFeedback.isBlank()) {
                        feedbackArea.setText(finalFeedback);
                    } else if (feedbackArea.getText().startsWith("⏳")) {
                        feedbackArea.setText("No feedback returned by Network Operations Engineer.");
                    }
                    statusLabel.setText("👷 " + PluginI18n.t(
                            "plugin.network.ui.noc_review_ready",
                            "Network Operations Engineer review ready"));
                });
            } catch (Exception ex) {
                Platform.runLater(() -> feedbackArea.setText(
                        "⚠ Could not reach Network Operations Engineer: " + ex.getMessage()));
            }
        });
    }

    /**
     * Renders all compose container startup rows inside {@link #containersBox}.
     *
     * @param statuses current container status list
     */
    private void renderContainers(List<ComposeContainerStatus> statuses) {
        containersBox.getChildren().clear();
        if (statuses == null || statuses.isEmpty()) {
            showEmptyContainersHint();
            return;
        }
        for (ComposeContainerStatus c : statuses) {
            Circle dot = new Circle(4.5, Color.web(c.state().getHexColor()));
            Label nameLbl = new Label(c.serviceName());
            nameLbl.setStyle("-fx-text-fill: -text-color; -fx-font-size: 11px; -fx-font-weight: bold;");

            Label detailLbl = new Label(c.detail() != null && !c.detail().isBlank() ? c.detail() : c.state().getLabel());
            detailLbl.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 10px;");
            detailLbl.setWrapText(true);

            VBox textCol = new VBox(1, nameLbl, detailLbl);
            HBox.setHgrow(textCol, Priority.ALWAYS);

            Label badge = new Label(c.state().getLabel());
            badge.setStyle("-fx-text-fill: " + c.state().getHexColor() + "; -fx-font-size: 9.5px; -fx-font-weight: bold;");

            HBox row = new HBox(7, dot, textCol, badge);
            row.setAlignment(Pos.CENTER_LEFT);
            row.setPadding(new Insets(4, 7, 4, 7));
            row.setStyle("-fx-background-color: -window-bg; -fx-border-color: -input-border; "
                    + "-fx-border-width: 1px; -fx-border-radius: 5px; -fx-background-radius: 5px;");
            containersBox.getChildren().add(row);
        }
    }

    /**
     * Displays a subtle empty-state prompt inside {@link #containersBox}.
     */
    private void showEmptyContainersHint() {
        containersBox.getChildren().clear();
        Label hint = new Label(PluginI18n.t(
                "plugin.network.ui.docker_deploy_containers_empty",
                "Drop a compose file above to see container startup status."));
        hint.setWrapText(true);
        hint.setPadding(new Insets(8));
        hint.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 10.5px; -fx-font-style: italic;");
        containersBox.getChildren().add(hint);
    }

    /**
     * Finds the first {@code .yml} or {@code .yaml} file in a dropped file list.
     *
     * @param files dropped files
     * @return first YAML file or {@code null}
     */
    private static File findFirstComposeFile(List<File> files) {
        if (files == null) return null;
        for (File f : files) {
            if (f != null && f.isFile()) {
                String lower = f.getName().toLowerCase(Locale.ROOT);
                if (lower.endsWith(".yml") || lower.endsWith(".yaml")) {
                    return f;
                }
            }
        }
        return null;
    }

    /**
     * Copies text to the system clipboard.
     *
     * @param text string to copy
     */
    private static void copyToClipboard(String text) {
        ClipboardContent cc = new ClipboardContent();
        cc.putString(text);
        Clipboard.getSystemClipboard().setContent(cc);
    }

    /**
     * Applies the resting style to {@link #dropZone}.
     */
    private void applyNormalDropZoneStyle() {
        dropZone.setStyle("-fx-background-color: -input-bg; -fx-border-color: -input-border; "
                + "-fx-border-style: dashed; -fx-border-width: 1.5px; "
                + "-fx-border-radius: 8px; -fx-background-radius: 8px;");
    }

    /**
     * Applies an accent highlight style to {@link #dropZone} while a compose file is dragged over it.
     */
    private void applyHighlightDropZoneStyle() {
        dropZone.setStyle("-fx-background-color: rgba(56, 189, 248, 0.14); -fx-border-color: -accent-color; "
                + "-fx-border-style: dashed; -fx-border-width: 2px; "
                + "-fx-border-radius: 8px; -fx-background-radius: 8px;");
    }

    /**
     * Creates a compact styled section heading label.
     *
     * @param text heading text
     * @return styled {@link Label}
     */
    private static Label sectionLabel(String text) {
        Label l = new Label(text);
        l.setStyle("-fx-text-fill: -title-color; -fx-font-size: 11px; -fx-font-weight: bold;");
        return l;
    }

    /**
     * Creates a compact secondary action button.
     *
     * @param text   button text
     * @param action click handler
     * @return styled {@link Button}
     */
    private static Button smallBtn(String text, Runnable action) {
        Button b = new Button(text);
        b.setStyle("-fx-background-color: transparent; -fx-text-fill: -text-muted; "
                + "-fx-border-color: -input-border; -fx-border-radius: 4px; -fx-background-radius: 4px; "
                + "-fx-font-size: 10px; -fx-padding: 1 6; -fx-cursor: hand;");
        b.setOnAction(e -> action.run());
        return b;
    }
}
