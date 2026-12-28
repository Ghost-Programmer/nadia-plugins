package com.nadia.plugin.wordpress;

import com.nadia.app.plugin.api.NadiaPluginContext;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.awt.Desktop;
import java.net.URI;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Dedicated WordPress Sites &amp; Editorial Operations dockable view showing configured sites,
 * MCP server bindings, editorial guardrails, live health checks, and one-click Journalist actions.
 */
public class WordpressSitesView extends BorderPane {

    private final NadiaPluginContext context;
    private final WordpressConnectionService service;
    private final VBox cardsContainer = new VBox(12);
    private final Label summaryLabel = new Label();

    public WordpressSitesView(NadiaPluginContext context) {
        this.context = context;
        this.service = WordpressRuntime.getOrCreate(context).getConnectionService();

        setStyle("-fx-background-color: -window-bg;");

        // Header bar
        Label title = new Label("📝 WordPress Sites & Editorial Hub");
        title.setStyle("-fx-font-size: 16px; -fx-font-weight: bold; -fx-text-fill: -title-color;");
        summaryLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: -text-muted;");
        VBox titleBox = new VBox(2, title, summaryLabel);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button refreshBtn = new Button("🔄 Refresh");
        refreshBtn.getStyleClass().add("settings-btn");
        refreshBtn.setStyle("-fx-background-color: rgba(99, 102, 241, 0.18); -fx-text-fill: -title-color; "
                + "-fx-border-color: rgba(99, 102, 241, 0.45); -fx-border-radius: 6px; -fx-background-radius: 6px; "
                + "-fx-font-weight: bold; -fx-padding: 6 12; -fx-cursor: hand;");
        refreshBtn.setOnAction(e -> refreshSites());

        Button settingsBtn = new Button("⚙️ Configure Sites");
        settingsBtn.getStyleClass().add("settings-btn");
        settingsBtn.setStyle("-fx-background-color: -accent-color; -fx-text-fill: #ffffff; "
                + "-fx-background-radius: 6px; -fx-font-weight: bold; -fx-padding: 6 12; -fx-cursor: hand;");
        settingsBtn.setOnAction(e -> {
            if (context != null) {
                context.openDockable("settings");
            }
        });

        HBox headerBar = new HBox(10, titleBox, spacer, refreshBtn, settingsBtn);
        headerBar.setAlignment(Pos.CENTER_LEFT);
        headerBar.setPadding(new Insets(14, 16, 12, 16));
        headerBar.setStyle("-fx-border-color: transparent transparent -window-border transparent; -fx-border-width: 0 0 1 0;");
        setTop(headerBar);

        cardsContainer.setPadding(new Insets(16));
        ScrollPane scroll = new ScrollPane(cardsContainer);
        scroll.setFitToWidth(true);
        scroll.setStyle("-fx-background-color: -window-bg; -fx-background: -window-bg;");
        setCenter(scroll);

        refreshSites();
    }

    public void refreshSites() {
        cardsContainer.getChildren().clear();
        List<WordpressConnectionService.WordpressConnection> sites = service.getAllConnections();
        long mcpBound = sites.stream().filter(WordpressConnectionService.WordpressConnection::hasMcpBinding).count();
        summaryLabel.setText(sites.size() + " configured site(s) · " + mcpBound + " bound to MCP Servers");

        if (sites.isEmpty()) {
            Label empty = new Label("No WordPress sites configured yet. Click 'Configure Sites' to add a site profile and bind it to an MCP Server.");
            empty.setWrapText(true);
            empty.setStyle("-fx-font-size: 13px; -fx-text-fill: -text-muted; -fx-padding: 20;");
            cardsContainer.getChildren().add(empty);
            return;
        }

        for (WordpressConnectionService.WordpressConnection site : sites) {
            cardsContainer.getChildren().add(buildSiteCard(site));
        }
    }

    private VBox buildSiteCard(WordpressConnectionService.WordpressConnection site) {
        Label nameLbl = new Label(site.name());
        nameLbl.setStyle("-fx-font-size: 14px; -fx-font-weight: bold; -fx-text-fill: -title-color;");

        Label urlLbl = new Label(site.url());
        urlLbl.setStyle("-fx-font-size: 12px; -fx-text-fill: -text-muted;");

        // Badges
        FlowPane badges = new FlowPane(8, 6);
        if (site.hasMcpBinding()) {
            var mcp = service.findMcpServer(site.mcpServerName());
            boolean active = mcp.isPresent() && mcp.get().enabled();
            badges.getChildren().add(createBadge(
                    (active ? "🔌 MCP: " : "⚠️ MCP: ") + site.mcpServerName()
                            + (mcp.isEmpty() ? " (not found)" : (active ? "" : " (disabled)")),
                    active ? "#22c55e" : "#f59e0b"));
        } else {
            badges.getChildren().add(createBadge("⚠️ No MCP Server bound", "#f59e0b"));
        }
        String status = site.effectiveDefaultStatus();
        badges.getChildren().add(createBadge(
                ("publish".equalsIgnoreCase(status) ? "🚀 Default: publish" : "📝 Default: draft"),
                "publish".equalsIgnoreCase(status) ? "#ef4444" : "#38bdf8"));
        badges.getChildren().add(createBadge("🔄 Updates: " + site.effectiveAutoUpdatePolicy(), "#a78bfa"));

        // Metadata summary
        VBox metaBox = new VBox(4);
        if (site.defaultCategories() != null && !site.defaultCategories().isBlank()) {
            metaBox.getChildren().add(metaLine("Categories / Tags:", site.defaultCategories()));
        }
        if (site.editorialVoice() != null && !site.editorialVoice().isBlank()) {
            metaBox.getChildren().add(metaLine("Editorial Voice:", site.editorialVoice()));
        }
        metaBox.getChildren().add(metaLine("Feature Image Spec:", site.effectiveFeatureImageSpec()));
        if (site.note() != null && !site.note().isBlank()) {
            metaBox.getChildren().add(metaLine("Notes:", site.note()));
        }

        Label healthLabel = new Label("Health: Not tested yet");
        healthLabel.setWrapText(true);
        healthLabel.setStyle("-fx-font-size: 11.5px; -fx-text-fill: -text-muted; -fx-font-weight: bold;");

        // Quick action buttons
        Button draftBtn = actionButton("✍️ Draft Article (@Journalist)", "-accent-color", "#ffffff");
        draftBtn.setTooltip(new Tooltip("Ask @Journalist to draft an article for " + site.name() + " using its editorial profile & MCP server"));
        draftBtn.setOnAction(e -> promptDraftArticle(site, healthLabel));

        Button updateCheckBtn = actionButton("🔄 Check Updates", "rgba(167, 139, 250, 0.20)", "-title-color");
        updateCheckBtn.setTooltip(new Tooltip("Ask @Journalist to check pending WordPress updates for " + site.name()));
        updateCheckBtn.setOnAction(e -> triggerUpdateCheck(site, healthLabel));

        Button healthBtn = actionButton("🩺 Test Health", "rgba(34, 197, 94, 0.18)", "-title-color");
        healthBtn.setTooltip(new Tooltip("Verify public WP REST API health and MCP server binding"));
        healthBtn.setOnAction(e -> runHealthCheck(site, healthLabel));

        Button wpAdminBtn = actionButton("🌐 WP-Admin", "rgba(148, 163, 184, 0.18)", "-title-color");
        wpAdminBtn.setTooltip(new Tooltip("Open " + site.wpAdminUrl() + " in your browser"));
        wpAdminBtn.setOnAction(e -> openUrlInBrowser(site.wpAdminUrl(), healthLabel));

        FlowPane actions = new FlowPane(8, 8, draftBtn, updateCheckBtn, healthBtn, wpAdminBtn);

        VBox card = new VBox(8, nameLbl, urlLbl, badges, metaBox, actions, healthLabel);
        card.setStyle("-fx-background-color: -window-bg; -fx-border-color: -window-border; "
                + "-fx-border-radius: 8px; -fx-background-radius: 8px; -fx-padding: 14px;");
        return card;
    }

    private void promptDraftArticle(WordpressConnectionService.WordpressConnection site, Label statusLbl) {
        TextInputDialog dialog = new TextInputDialog();
        dialog.setTitle("Draft Article for " + site.name());
        dialog.setHeaderText("What should @Journalist write for " + site.name() + "?");
        dialog.setContentText("Topic / Notes:");
        Optional<String> topicOpt = dialog.showAndWait();
        if (topicOpt.isEmpty() || topicOpt.get().isBlank()) {
            return;
        }
        String topic = topicOpt.get().trim();
        String prompt = "Draft an article for WordPress site '" + site.name() + "' (" + site.url() + ").\n"
                + "- Bound MCP Server: " + (site.hasMcpBinding() ? site.mcpServerName() : "(discover via listMcpServers)") + "\n"
                + "- Default Status: " + site.effectiveDefaultStatus() + "\n"
                + (site.defaultCategories() != null && !site.defaultCategories().isBlank() ? "- Default Categories/Tags: " + site.defaultCategories() + "\n" : "")
                + (site.editorialVoice() != null && !site.editorialVoice().isBlank() ? "- Editorial Voice: " + site.editorialVoice() + "\n" : "")
                + "- Feature Image Spec (for @Graphic Artist): " + site.effectiveFeatureImageSpec() + "\n\n"
                + "Topic / Notes:\n" + topic;

        dispatchToJournalist(site, "Article draft requested", prompt, statusLbl);
    }

    private void triggerUpdateCheck(WordpressConnectionService.WordpressConnection site, Label statusLbl) {
        String policy = site.effectiveAutoUpdatePolicy();
        String prompt = "Run a WordPress maintenance & update check for site '" + site.name() + "' (" + site.url() + ").\n"
                + "- Bound MCP Server: " + (site.hasMcpBinding() ? site.mcpServerName() : "(discover via listMcpServers)") + "\n"
                + "- Maintenance Policy: " + policy + "\n"
                + (WordpressConnectionService.POLICY_AUTO_UPDATE.equals(policy)
                        ? "Apply pending updates strictly one at a time with a site health check after each."
                        : "REPORT ONLY: list pending core/plugin/theme updates and site health without modifying anything.");
        dispatchToJournalist(site, "Update check requested", prompt, statusLbl);
    }

    private void dispatchToJournalist(WordpressConnectionService.WordpressConnection site,
                                      String actionSummary,
                                      String prompt,
                                      Label statusLbl) {
        if (context == null) {
            statusLbl.setText("⚠️ Nadia plugin context unavailable.");
            return;
        }
        statusLbl.setStyle("-fx-font-size: 11.5px; -fx-text-fill: #38bdf8; -fx-font-weight: bold;");
        statusLbl.setText("⏳ " + actionSummary + " — @Journalist is working...");
        Thread.ofVirtual().name("wp-journalist-action").start(() -> {
            try {
                String sessionId = "wp-site-" + UUID.randomUUID().toString().substring(0, 8);
                var turns = context.submitChatQuery(sessionId, prompt, List.of(), "Journalist", null);
                String reply = turns.isEmpty() ? "Completed." : turns.get(turns.size() - 1).text();
                String preview = reply != null && reply.length() > 280 ? reply.substring(0, 280) + "..." : (reply != null ? reply : "Completed.");
                context.publishActionInboxNotification("SUCCESS", "WordPress (" + site.name() + ")",
                        actionSummary + " completed", preview, "wordpress-sites");
                Platform.runLater(() -> {
                    statusLbl.setStyle("-fx-font-size: 11.5px; -fx-text-fill: #22c55e; -fx-font-weight: bold;");
                    statusLbl.setText("✅ @Journalist finished (" + actionSummary + ") — see Action Inbox / Briefs.");
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    statusLbl.setStyle("-fx-font-size: 11.5px; -fx-text-fill: #ef4444; -fx-font-weight: bold;");
                    statusLbl.setText("❌ Failed: " + ex.getMessage());
                });
            }
        });
    }

    private void runHealthCheck(WordpressConnectionService.WordpressConnection site, Label statusLbl) {
        statusLbl.setStyle("-fx-font-size: 11.5px; -fx-text-fill: #38bdf8; -fx-font-weight: bold;");
        statusLbl.setText("⏳ Checking public REST API & MCP server binding...");
        Thread.ofVirtual().name("wp-health-check").start(() -> {
            var health = service.checkPublicSiteHealth(site.url());
            String mcpNote;
            boolean mcpOk;
            if (!site.hasMcpBinding()) {
                mcpOk = false;
                mcpNote = "No MCP server bound";
            } else {
                var mcp = service.findMcpServer(site.mcpServerName());
                if (mcp.isEmpty()) {
                    mcpOk = false;
                    mcpNote = "MCP server '" + site.mcpServerName() + "' not found in mcp-servers.json";
                } else if (!mcp.get().enabled()) {
                    mcpOk = false;
                    mcpNote = "MCP server '" + site.mcpServerName() + "' is disabled";
                } else {
                    mcpOk = true;
                    mcpNote = "MCP server '" + site.mcpServerName() + "' enabled";
                }
            }
            Platform.runLater(() -> {
                if (health.reachable() && mcpOk) {
                    statusLbl.setStyle("-fx-font-size: 11.5px; -fx-text-fill: #22c55e; -fx-font-weight: bold;");
                    statusLbl.setText("✅ " + health.message() + " · " + mcpNote);
                } else if (health.reachable()) {
                    statusLbl.setStyle("-fx-font-size: 11.5px; -fx-text-fill: #f59e0b; -fx-font-weight: bold;");
                    statusLbl.setText("⚠️ " + health.message() + " · " + mcpNote);
                } else {
                    statusLbl.setStyle("-fx-font-size: 11.5px; -fx-text-fill: #ef4444; -fx-font-weight: bold;");
                    statusLbl.setText("❌ " + health.message() + " · " + mcpNote);
                }
            });
        });
    }

    private void openUrlInBrowser(String url, Label statusLbl) {
        if (url == null || url.isBlank()) return;
        Thread.ofVirtual().name("wp-open-admin").start(() -> {
            try {
                if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                    Desktop.getDesktop().browse(URI.create(url));
                }
            } catch (Exception ex) {
                Platform.runLater(() -> statusLbl.setText("⚠️ Could not open browser: " + ex.getMessage()));
            }
        });
    }

    private static Label createBadge(String text, String colorHex) {
        Label lbl = new Label(text);
        lbl.setStyle("-fx-background-color: " + colorHex + "22; -fx-text-fill: " + colorHex + "; "
                + "-fx-border-color: " + colorHex + "66; -fx-border-radius: 999px; -fx-background-radius: 999px; "
                + "-fx-font-size: 11px; -fx-font-weight: bold; -fx-padding: 2 8;");
        return lbl;
    }

    private static HBox metaLine(String key, String value) {
        Label k = new Label(key);
        k.setStyle("-fx-font-size: 11.5px; -fx-font-weight: bold; -fx-text-fill: -text-muted;");
        Label v = new Label(value);
        v.setWrapText(true);
        v.setStyle("-fx-font-size: 11.5px; -fx-text-fill: -title-color;");
        HBox row = new HBox(6, k, v);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private static Button actionButton(String text, String bg, String fg) {
        Button btn = new Button(text);
        btn.setStyle("-fx-background-color: " + bg + "; -fx-text-fill: " + fg + "; "
                + "-fx-background-radius: 6px; -fx-font-size: 11.5px; -fx-font-weight: bold; "
                + "-fx-padding: 5 10; -fx-cursor: hand;");
        return btn;
    }
}
