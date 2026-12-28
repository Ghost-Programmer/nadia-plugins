package com.nadia.plugin.wordpress;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaUiExtension;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import com.nadia.app.plugin.api.PluginDockableDescriptor;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.pf4j.Extension;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * PF4J UI &amp; Diagnostic extension for {@code wordpress-connector}.
 * Provides the Settings editorial profile tab, the dedicated WordPress Sites dockable hub,
 * and dynamic per-site public REST + MCP binding diagnostic probes.
 */
@Extension
public class WordpressExtensions implements NadiaUiExtension, NadiaDiagnosticExtension {

    private static String tr(NadiaPluginContext ctx, String key, String fallback, Object... args) {
        if (ctx == null) return fallback;
        String resolved = ctx.translate(key, args);
        return (resolved == null || resolved.equals(key)) ? fallback : resolved;
    }

    @Override
    public Optional<PluginDockableDescriptor> createDockableWindow(NadiaPluginContext context) {
        return Optional.of(new PluginDockableDescriptor(
                "wordpress-sites",
                tr(context, "plugin.wp.dockable_title", "📝 WordPress Sites"),
                "left-top",
                () -> new WordpressSitesView(context)
        ));
    }

    @Override
    public Optional<Tab> createSettingsTab(NadiaPluginContext context) {
        WordpressConnectionService service = WordpressRuntime.getOrCreate(context).getConnectionService();

        VBox root = new VBox(14);
        root.setPadding(new Insets(16));
        root.getStyleClass().add("settings-tab-content");
        root.setStyle("-fx-background-color: -window-bg;");

        Label header = new Label(tr(context, "plugin.wp.header", "📝 WordPress Site Profiles & MCP Bindings"));
        header.setStyle("-fx-font-size: 16px; -fx-font-weight: bold; -fx-text-fill: -title-color;");

        Label subtitle = new Label("Bind each WordPress site to its configured MCP Server and define publishing guardrails, editorial voice, feature-image specs (for @Graphic Artist), and weekly maintenance policy.");
        subtitle.setWrapText(true);
        subtitle.setStyle("-fx-font-size: 12px; -fx-text-fill: -text-muted;");

        // Saved sites card
        Label listHeading = new Label("Configured Sites");
        listHeading.setStyle("-fx-font-size: 13px; -fx-font-weight: bold; -fx-text-fill: -title-color;");

        javafx.scene.layout.Region listHeaderSpacer = new javafx.scene.layout.Region();
        HBox.setHgrow(listHeaderSpacer, Priority.ALWAYS);

        Button newSiteBtn = new Button("➕ New Site");
        newSiteBtn.getStyleClass().add("settings-btn");
        newSiteBtn.setStyle("-fx-background-color: rgba(99, 102, 241, 0.18); -fx-text-fill: -title-color; "
                + "-fx-border-color: rgba(99, 102, 241, 0.45); -fx-border-radius: 6px; -fx-background-radius: 6px; "
                + "-fx-font-weight: bold; -fx-padding: 4 10; -fx-cursor: hand;");
        newSiteBtn.setTooltip(new Tooltip("Clear the form to add a new WordPress site profile"));

        HBox listHeaderRow = new HBox(8, listHeading, listHeaderSpacer, newSiteBtn);
        listHeaderRow.setAlignment(Pos.CENTER_LEFT);

        ListView<String> listView = new ListView<>();
        listView.getStyleClass().addAll("settings-list-view", "staff-config-profile-list");
        listView.setPrefHeight(150);
        Runnable refresh = () -> {
            listView.getItems().clear();
            for (var c : service.getAllConnections()) {
                String mcpTag = c.hasMcpBinding() ? " [MCP: " + c.mcpServerName() + "]" : " [No MCP]";
                listView.getItems().add(c.name() + " — " + c.url() + mcpTag);
            }
        };
        refresh.run();

        VBox listCard = new VBox(8, listHeaderRow, listView);
        listCard.setStyle("-fx-background-color: -window-bg; -fx-border-color: -window-border; "
                + "-fx-border-radius: 8px; -fx-background-radius: 8px; -fx-padding: 14px;");

        // Site profile form
        Label formHeading = new Label("Add or Edit WordPress Site Profile");
        formHeading.setStyle("-fx-font-size: 13px; -fx-font-weight: bold; -fx-text-fill: -title-color;");

        TextField nameField = new TextField();
        nameField.getStyleClass().add("settings-input");
        nameField.setPromptText(tr(context, "plugin.wp.site_name", "Site Name (e.g., Main Blog)"));

        TextField urlField = new TextField();
        urlField.getStyleClass().add("settings-input");
        urlField.setPromptText(tr(context, "plugin.wp.site_url", "Site URL (e.g., https://example.com)"));

        ComboBox<String> mcpServerCombo = new ComboBox<>();
        mcpServerCombo.setEditable(true);
        mcpServerCombo.getStyleClass().add("settings-choice-box");
        mcpServerCombo.setMaxWidth(Double.MAX_VALUE);
        mcpServerCombo.setPromptText("Bound MCP Server (select from Settings -> MCP Servers)");
        mcpServerCombo.getEditor().getStyleClass().add("settings-input");
        mcpServerCombo.getEditor().setStyle("-fx-background-color: transparent; -fx-border-color: transparent; -fx-text-fill: -text-color;");
        for (var s : service.discoverConfiguredMcpServers()) {
            mcpServerCombo.getItems().add(s.name());
        }

        ComboBox<String> defaultStatusCombo = new ComboBox<>();
        defaultStatusCombo.getStyleClass().add("settings-choice-box");
        defaultStatusCombo.getItems().addAll("draft", "publish");
        defaultStatusCombo.setValue("draft");
        defaultStatusCombo.setMaxWidth(Double.MAX_VALUE);

        ComboBox<String> autoUpdateCombo = new ComboBox<>();
        autoUpdateCombo.getStyleClass().add("settings-choice-box");
        autoUpdateCombo.getItems().addAll(
                WordpressConnectionService.POLICY_REPORT_ONLY,
                WordpressConnectionService.POLICY_AUTO_UPDATE,
                WordpressConnectionService.POLICY_DISABLED);
        autoUpdateCombo.setValue(WordpressConnectionService.POLICY_REPORT_ONLY);
        autoUpdateCombo.setMaxWidth(Double.MAX_VALUE);

        HBox policyRow = new HBox(10,
                labeledField("Default Post Status", defaultStatusCombo),
                labeledField("Weekly Update Policy (recurring-jrn01)", autoUpdateCombo));
        HBox.setHgrow(policyRow.getChildren().get(0), Priority.ALWAYS);
        HBox.setHgrow(policyRow.getChildren().get(1), Priority.ALWAYS);

        TextField categoriesField = new TextField();
        categoriesField.getStyleClass().add("settings-input");
        categoriesField.setPromptText("Default Categories / Tags (e.g., News, Tech, AI)");

        TextField voiceField = new TextField();
        voiceField.getStyleClass().add("settings-input");
        voiceField.setPromptText("Editorial Voice / Style Guide (e.g., AP style, concise executive tone)");

        TextField featureImgField = new TextField();
        featureImgField.getStyleClass().add("settings-input");
        featureImgField.setPromptText("Feature Image Spec for @Graphic Artist (e.g., 1200x630 landscape, dark-navy banner)");

        TextField noteField = new TextField();
        noteField.getStyleClass().add("settings-input");
        noteField.setPromptText(tr(context, "plugin.wp.notes", "Additional Site Notes"));

        // Optional REST fallback credentials (collapsed by default since MCP handles connections)
        TextField userField = new TextField();
        userField.getStyleClass().add("settings-input");
        userField.setPromptText(tr(context, "plugin.wp.username", "Optional REST API Username"));

        PasswordField passField = new PasswordField();
        passField.getStyleClass().add("settings-input");
        passField.setPromptText(tr(context, "plugin.wp.app_password", "Optional WordPress Application Password"));

        VBox restFallbackContent = new VBox(8,
                labeledField("REST API Username", userField),
                labeledField("WordPress Application Password", passField));
        restFallbackContent.setPadding(new Insets(8, 0, 0, 0));
        restFallbackContent.setVisible(false);
        restFallbackContent.setManaged(false);

        Button restFallbackToggle = new Button("▸ Optional REST API Fallback Credentials (only needed if not using MCP)");
        restFallbackToggle.setMaxWidth(Double.MAX_VALUE);
        restFallbackToggle.setAlignment(Pos.CENTER_LEFT);
        restFallbackToggle.setStyle("-fx-background-color: transparent; -fx-text-fill: -text-muted; "
                + "-fx-font-size: 11.5px; -fx-font-weight: bold; -fx-padding: 2 0; -fx-cursor: hand;");
        Runnable collapseRestFallback = () -> {
            restFallbackContent.setVisible(false);
            restFallbackContent.setManaged(false);
            restFallbackToggle.setText("▸ Optional REST API Fallback Credentials (only needed if not using MCP)");
        };
        restFallbackToggle.setOnAction(e -> {
            boolean show = !restFallbackContent.isVisible();
            restFallbackContent.setVisible(show);
            restFallbackContent.setManaged(show);
            restFallbackToggle.setText((show ? "▾ " : "▸ ")
                    + "Optional REST API Fallback Credentials (only needed if not using MCP)");
        });

        VBox restFallbackPane = new VBox(4, restFallbackToggle, restFallbackContent);
        restFallbackPane.setStyle("-fx-background-color: -input-bg; -fx-border-color: -window-border; "
                + "-fx-border-radius: 6px; -fx-background-radius: 6px; -fx-padding: 8 10;");

        Label statusLabel = new Label();
        statusLabel.setWrapText(true);
        statusLabel.setStyle("-fx-font-size: 11.5px; -fx-text-fill: -text-muted; -fx-font-weight: bold;");

        Runnable clearForm = () -> {
            listView.getSelectionModel().clearSelection();
            nameField.clear();
            urlField.clear();
            mcpServerCombo.setValue("");
            mcpServerCombo.getEditor().clear();
            defaultStatusCombo.setValue(WordpressConnectionService.DEFAULT_POST_STATUS);
            autoUpdateCombo.setValue(WordpressConnectionService.POLICY_REPORT_ONLY);
            categoriesField.clear();
            voiceField.clear();
            featureImgField.clear();
            noteField.clear();
            userField.clear();
            passField.clear();
            collapseRestFallback.run();
            statusLabel.setText("");
            nameField.requestFocus();
        };
        newSiteBtn.setOnAction(e -> clearForm.run());

        // Populate form on selection
        listView.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, sel) -> {
            if (sel != null && sel.contains(" — ")) {
                String name = sel.substring(0, sel.indexOf(" — "));
                service.getConnectionByName(name).ifPresent(c -> {
                    nameField.setText(c.name());
                    urlField.setText(c.url());
                    String mcp = c.mcpServerName() != null ? c.mcpServerName() : "";
                    mcpServerCombo.setValue(mcp);
                    mcpServerCombo.getEditor().setText(mcp);
                    defaultStatusCombo.setValue(c.effectiveDefaultStatus());
                    autoUpdateCombo.setValue(c.effectiveAutoUpdatePolicy());
                    categoriesField.setText(c.defaultCategories() != null ? c.defaultCategories() : "");
                    voiceField.setText(c.editorialVoice() != null ? c.editorialVoice() : "");
                    featureImgField.setText(c.featureImageSpec() != null ? c.featureImageSpec() : "");
                    noteField.setText(c.note() != null ? c.note() : "");
                    userField.setText(c.username() != null ? c.username() : "");
                    passField.setText(c.password() != null ? c.password() : "");
                });
            }
        });

        Button saveBtn = new Button(tr(context, "plugin.wp.save_btn", "Save Site"));
        saveBtn.getStyleClass().add("settings-btn");
        saveBtn.setStyle("-fx-background-color: -accent-color; -fx-text-fill: #ffffff; -fx-font-weight: bold; "
                + "-fx-background-radius: 6px; -fx-padding: 6 14; -fx-cursor: hand;");
        saveBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.wordpress.tooltip.save_this_wordpress_site_connection_profile", "Save this WordPress site profile")));
        saveBtn.setOnAction(e -> {
            try {
                String mcpName = mcpServerCombo.getEditor().getText() != null
                        ? mcpServerCombo.getEditor().getText().trim()
                        : (mcpServerCombo.getValue() != null ? mcpServerCombo.getValue().trim() : "");
                service.saveConnection(new WordpressConnectionService.WordpressConnection(
                        nameField.getText().trim(),
                        urlField.getText().trim(),
                        userField.getText().trim(),
                        passField.getText(),
                        noteField.getText().trim(),
                        mcpName,
                        defaultStatusCombo.getValue(),
                        categoriesField.getText().trim(),
                        voiceField.getText().trim(),
                        featureImgField.getText().trim(),
                        autoUpdateCombo.getValue()
                ));
                refresh.run();
                String savedName = nameField.getText().trim();
                statusLabel.setStyle("-fx-font-size: 11.5px; -fx-text-fill: #22c55e; -fx-font-weight: bold;");
                statusLabel.setText(tr(context, "plugin.wp.saved", "✅ Saved " + savedName, savedName));
            } catch (Exception ex) {
                statusLabel.setStyle("-fx-font-size: 11.5px; -fx-text-fill: #ef4444; -fx-font-weight: bold;");
                statusLabel.setText("❌ " + ex.getMessage());
            }
        });

        Button testBtn = new Button("🩺 Test Site & MCP");
        testBtn.setStyle("-fx-background-color: rgba(34, 197, 94, 0.18); -fx-text-fill: -title-color; "
                + "-fx-border-color: rgba(34, 197, 94, 0.45); -fx-border-radius: 6px; -fx-background-radius: 6px; "
                + "-fx-font-weight: bold; -fx-padding: 6 12; -fx-cursor: hand;");
        testBtn.setOnAction(e -> {
            String testUrl = urlField.getText().trim();
            String mcpName = mcpServerCombo.getEditor().getText() != null ? mcpServerCombo.getEditor().getText().trim() : "";
            statusLabel.setStyle("-fx-font-size: 11.5px; -fx-text-fill: #38bdf8; -fx-font-weight: bold;");
            statusLabel.setText("⏳ Testing " + testUrl + "...");
            Thread.ofVirtual().name("wp-settings-test").start(() -> {
                var health = service.checkPublicSiteHealth(testUrl);
                var mcp = service.findMcpServer(mcpName);
                String mcpMsg = mcpName.isBlank()
                        ? "No MCP bound"
                        : (mcp.isEmpty() ? "MCP '" + mcpName + "' not found" : (mcp.get().enabled() ? "MCP '" + mcpName + "' enabled" : "MCP '" + mcpName + "' disabled"));
                Platform.runLater(() -> {
                    statusLabel.setStyle("-fx-font-size: 11.5px; -fx-font-weight: bold; -fx-text-fill: "
                            + (health.reachable() ? "#22c55e;" : "#ef4444;"));
                    statusLabel.setText((health.reachable() ? "✅ " : "❌ ") + health.message() + " · " + mcpMsg);
                });
            });
        });

        Button deleteBtn = new Button(tr(context, "plugin.wp.delete_btn", "Delete Selected"));
        deleteBtn.setStyle("-fx-background-color: rgba(239, 68, 68, 0.2); -fx-text-fill: #f87171; "
                + "-fx-border-color: rgba(239, 68, 68, 0.5); -fx-border-radius: 6px; -fx-background-radius: 6px; "
                + "-fx-font-weight: bold; -fx-padding: 6 14; -fx-cursor: hand;");
        deleteBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.wordpress.tooltip.delete_the_selected_wordpress_site_connection", "Delete the selected WordPress site profile")));
        deleteBtn.setOnAction(e -> {
            String sel = listView.getSelectionModel().getSelectedItem();
            if (sel != null && sel.contains(" — ")) {
                String name = sel.substring(0, sel.indexOf(" — "));
                service.deleteConnection(name);
                refresh.run();
                statusLabel.setStyle("-fx-font-size: 11.5px; -fx-text-fill: #fbbf24; -fx-font-weight: bold;");
                statusLabel.setText(tr(context, "plugin.wp.deleted", "Deleted " + name, name));
            }
        });

        Button clearBtn = new Button("Clear / New");
        clearBtn.getStyleClass().add("settings-btn");
        clearBtn.setStyle("-fx-background-color: rgba(148, 163, 184, 0.18); -fx-text-fill: -title-color; "
                + "-fx-border-color: -window-border; -fx-border-radius: 6px; -fx-background-radius: 6px; "
                + "-fx-font-weight: bold; -fx-padding: 6 12; -fx-cursor: hand;");
        clearBtn.setTooltip(new Tooltip("Clear all form fields to create a new WordPress site profile"));
        clearBtn.setOnAction(e -> clearForm.run());

        HBox actionRow = new HBox(10, saveBtn, testBtn, clearBtn, deleteBtn, statusLabel);
        actionRow.setAlignment(Pos.CENTER_LEFT);

        VBox formCard = new VBox(10,
                formHeading,
                labeledField("Site Name", nameField),
                labeledField("Site URL", urlField),
                labeledField("Bound MCP Server (Primary Connection)", mcpServerCombo),
                policyRow,
                labeledField("Default Categories / Tags", categoriesField),
                labeledField("Editorial Voice / Style Guide", voiceField),
                labeledField("Feature Image Spec (for @Graphic Artist)", featureImgField),
                labeledField("Notes", noteField),
                restFallbackPane,
                actionRow);
        formCard.setStyle("-fx-background-color: -window-bg; -fx-border-color: -window-border; "
                + "-fx-border-radius: 8px; -fx-background-radius: 8px; -fx-padding: 14px;");

        root.getChildren().addAll(header, subtitle, listCard, formCard);
        VBox.setVgrow(listCard, Priority.NEVER);

        ScrollPane scroll = new ScrollPane(root);
        scroll.setFitToWidth(true);
        scroll.setStyle("-fx-background-color: -window-bg; -fx-background: -window-bg;");

        Tab tab = new Tab(tr(context, "plugin.wp.tab_title", "📝 WordPress"), scroll);
        tab.setClosable(false);
        return Optional.of(tab);
    }

    private static VBox labeledField(String label, javafx.scene.Node control) {
        Label lbl = new Label(label);
        lbl.setStyle("-fx-font-size: 11.5px; -fx-font-weight: bold; -fx-text-fill: -text-muted;");
        return new VBox(4, lbl, control);
    }

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        List<PluginDiagnosticProbe> probes = new ArrayList<>();
        WordpressConnectionService svc = WordpressRuntime.getOrCreate(context).getConnectionService();

        probes.add(PluginDiagnosticProbe.of(
                "wordpress_profiles",
                "WordPress Connector: Configured Sites & MCP Bindings",
                PluginDiagnosticCategory.EXTERNAL,
                "Verifies plugin-local WordPress editorial site profiles and MCP server bindings",
                ctx -> {
                    var sites = WordpressRuntime.getOrCreate(ctx).getConnectionService().getAllConnections();
                    if (sites.isEmpty()) {
                        return PluginDiagnosticResult.warning("No WordPress site profiles configured yet");
                    }
                    long bound = sites.stream().filter(WordpressConnectionService.WordpressConnection::hasMcpBinding).count();
                    return PluginDiagnosticResult.passed(
                            sites.size() + " WordPress site profile(s) configured (" + bound + " bound to MCP Servers)");
                }
        ));

        // Dynamic per-site probe verifying public WP REST API health, MCP server binding, and optional Basic Auth
        for (WordpressConnectionService.WordpressConnection site : svc.getAllConnections()) {
            String slug = site.name().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_");
            probes.add(PluginDiagnosticProbe.of(
                    "site_" + slug,
                    "WordPress Site: " + site.name(),
                    PluginDiagnosticCategory.EXTERNAL,
                    "Verifies public REST API health (" + site.url() + "/wp-json/) and MCP server binding",
                    ctx -> runSiteDiagnostic(WordpressRuntime.getOrCreate(ctx).getConnectionService(), site)
            ));
        }

        return probes;
    }

    static PluginDiagnosticResult runSiteDiagnostic(WordpressConnectionService svc,
                                                    WordpressConnectionService.WordpressConnection site) {
        var health = svc.checkPublicSiteHealth(site.url());
        StringBuilder details = new StringBuilder();
        details.append("URL: ").append(site.url()).append("\n");
        details.append("Public REST API (/wp-json/): ").append(health.message()).append("\n");
        details.append("Default Status: ").append(site.effectiveDefaultStatus())
                .append(" | Update Policy: ").append(site.effectiveAutoUpdatePolicy()).append("\n");

        boolean mcpWarning = false;
        if (site.hasMcpBinding()) {
            var mcp = svc.findMcpServer(site.mcpServerName());
            if (mcp.isEmpty()) {
                mcpWarning = true;
                details.append("MCP Binding: MISSING ('").append(site.mcpServerName()).append("' not found in mcp-servers.json)\n");
            } else if (!mcp.get().enabled()) {
                mcpWarning = true;
                details.append("MCP Binding: DISABLED ('").append(site.mcpServerName()).append("')\n");
            } else {
                details.append("MCP Binding: OK ('").append(site.mcpServerName()).append("' enabled)\n");
            }
        } else {
            mcpWarning = true;
            details.append("MCP Binding: Unbound (bind an MCP server in Settings -> WordPress)\n");
        }

        if (site.hasRestCredentials()) {
            try {
                svc.testConnection(site.url(), site.username(), site.password());
                details.append("Optional REST Basic Auth: OK\n");
            } catch (Exception ex) {
                details.append("Optional REST Basic Auth: FAILED (").append(ex.getMessage()).append(")\n");
                return PluginDiagnosticResult.warning(
                        site.name() + ": REST Basic Auth failed (" + ex.getMessage() + ")", details.toString());
            }
        }

        if (!health.reachable()) {
            return PluginDiagnosticResult.failed(site.name() + " unreachable: " + health.message(), details.toString());
        }
        if (mcpWarning) {
            return PluginDiagnosticResult.warning(
                    site.name() + " reachable (" + health.latencyMs() + " ms) but MCP server binding needs attention",
                    details.toString());
        }
        return PluginDiagnosticResult.passed(
                site.name() + " healthy (" + health.latencyMs() + " ms, MCP: " + site.mcpServerName() + ")",
                details.toString());
    }
}
