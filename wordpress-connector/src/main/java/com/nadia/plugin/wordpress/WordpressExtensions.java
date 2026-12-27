package com.nadia.plugin.wordpress;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaUiExtension;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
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

import java.util.List;
import java.util.Optional;

/**
 * PF4J UI &amp; Diagnostic extension for {@code wordpress-connector}.
 */
@Extension
public class WordpressExtensions implements NadiaUiExtension, NadiaDiagnosticExtension {

    /**
     * Resolves a localized string via {@link NadiaPluginContext#translate(String, Object...)},
     * falling back to {@code fallback} when no context is bound or the key is undefined.
     *
     * @param ctx      optional host plugin context
     * @param key      i18n message key
     * @param fallback default English label when translation is unavailable
     * @param args     optional indexed format arguments ({@code {0}}, {@code {1}}, ...)
     * @return localized string or fallback
     */
    private static String tr(NadiaPluginContext ctx, String key, String fallback, Object... args) {
        if (ctx == null) return fallback;
        String resolved = ctx.translate(key, args);
        // NadiaPluginContext.translate returns the raw key when unresolved
        return (resolved == null || resolved.equals(key)) ? fallback : resolved;
    }

    @Override
    public Optional<Tab> createSettingsTab(NadiaPluginContext context) {
        WordpressConnectionService service = WordpressRuntime.getOrCreate(context).getConnectionService();

        VBox root = new VBox(14);
        root.setPadding(new Insets(16));
        root.getStyleClass().add("settings-tab-content");
        root.setStyle("-fx-background-color: -window-bg;");

        Label header = new Label(tr(context, "plugin.wp.header", "📝 WordPress Site Connections"));
        header.setStyle("-fx-font-size: 16px; -fx-font-weight: bold; -fx-text-fill: -title-color;");

        Label subtitle = new Label("Manage WordPress REST API site profiles used by Nadia and staff personas.");
        subtitle.setWrapText(true);
        subtitle.setStyle("-fx-font-size: 12px; -fx-text-fill: -text-muted;");

        // Saved sites card
        Label listHeading = new Label("Configured Sites");
        listHeading.setStyle("-fx-font-size: 13px; -fx-font-weight: bold; -fx-text-fill: -title-color;");

        ListView<String> listView = new ListView<>();
        listView.getStyleClass().addAll("settings-list-view", "staff-config-profile-list");
        listView.setPrefHeight(160);
        Runnable refresh = () -> {
            listView.getItems().clear();
            for (var c : service.getAllConnections()) {
                listView.getItems().add(c.name() + " — " + c.url());
            }
        };
        refresh.run();

        VBox listCard = new VBox(8, listHeading, listView);
        listCard.setStyle("-fx-background-color: -window-bg; -fx-border-color: -window-border; "
                + "-fx-border-radius: 8px; -fx-background-radius: 8px; -fx-padding: 14px;");

        // Connection form card
        Label formHeading = new Label("Add or Edit Site Connection");
        formHeading.setStyle("-fx-font-size: 13px; -fx-font-weight: bold; -fx-text-fill: -title-color;");

        TextField nameField = new TextField();
        nameField.getStyleClass().add("settings-input");
        nameField.setPromptText(tr(context, "plugin.wp.site_name", "Site Name (e.g., Main Blog)"));

        TextField urlField = new TextField();
        urlField.getStyleClass().add("settings-input");
        urlField.setPromptText(tr(context, "plugin.wp.site_url", "Site URL (e.g., https://example.com)"));

        TextField userField = new TextField();
        userField.getStyleClass().add("settings-input");
        userField.setPromptText(tr(context, "plugin.wp.username", "Username"));

        PasswordField passField = new PasswordField();
        passField.getStyleClass().add("settings-input");
        passField.setPromptText(tr(context, "plugin.wp.app_password", "Application Password"));

        TextField noteField = new TextField();
        noteField.getStyleClass().add("settings-input");
        noteField.setPromptText(tr(context, "plugin.wp.notes", "Notes / Description"));

        Label statusLabel = new Label();
        statusLabel.setWrapText(true);
        statusLabel.setStyle("-fx-font-size: 11.5px; -fx-text-fill: -text-muted; -fx-font-weight: bold;");

        // Selecting a saved site populates the form for quick editing
        listView.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, sel) -> {
            if (sel != null && sel.contains(" — ")) {
                String name = sel.substring(0, sel.indexOf(" — "));
                for (var c : service.getAllConnections()) {
                    if (name.equals(c.name())) {
                        nameField.setText(c.name());
                        urlField.setText(c.url());
                        userField.setText(c.username());
                        passField.setText(c.password() != null ? c.password() : "");
                        noteField.setText(c.note() != null ? c.note() : "");
                        break;
                    }
                }
            }
        });

        Button saveBtn = new Button(tr(context, "plugin.wp.save_btn", "Save Site"));
        saveBtn.getStyleClass().add("settings-btn");
        saveBtn.setStyle("-fx-background-color: -accent-color; -fx-text-fill: #ffffff; -fx-font-weight: bold; "
                + "-fx-background-radius: 6px; -fx-padding: 6 14; -fx-cursor: hand;");
        saveBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.wordpress.tooltip.save_this_wordpress_site_connection_profile", "Save this WordPress site connection profile")));
        saveBtn.setOnAction(e -> {
            try {
                service.saveConnection(new WordpressConnectionService.WordpressConnection(
                        nameField.getText().trim(), urlField.getText().trim(),
                        userField.getText().trim(), passField.getText(), noteField.getText().trim()));
                refresh.run();
                String savedName = nameField.getText().trim();
                statusLabel.setStyle("-fx-font-size: 11.5px; -fx-text-fill: #22c55e; -fx-font-weight: bold;");
                statusLabel.setText(tr(context, "plugin.wp.saved", "✅ Saved " + savedName, savedName));
            } catch (Exception ex) {
                statusLabel.setStyle("-fx-font-size: 11.5px; -fx-text-fill: #ef4444; -fx-font-weight: bold;");
                statusLabel.setText("❌ " + ex.getMessage());
            }
        });

        Button deleteBtn = new Button(tr(context, "plugin.wp.delete_btn", "Delete Selected"));
        deleteBtn.setStyle("-fx-background-color: rgba(239, 68, 68, 0.2); -fx-text-fill: #f87171; "
                + "-fx-border-color: rgba(239, 68, 68, 0.5); -fx-border-radius: 6px; -fx-background-radius: 6px; "
                + "-fx-font-weight: bold; -fx-padding: 6 14; -fx-cursor: hand;");
        deleteBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.wordpress.tooltip.delete_the_selected_wordpress_site_connection", "Delete the selected WordPress site connection")));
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

        HBox actionRow = new HBox(10, saveBtn, deleteBtn, statusLabel);
        actionRow.setAlignment(Pos.CENTER_LEFT);

        VBox formCard = new VBox(10, formHeading, nameField, urlField, userField, passField, noteField, actionRow);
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

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(
                PluginDiagnosticProbe.of(
                        "wordpress_profiles",
                        "WordPress Connector: Configured Sites",
                        PluginDiagnosticCategory.EXTERNAL,
                        "Verifies plugin-local WordPress site profile storage",
                        ctx -> {
                            int count = WordpressRuntime.getOrCreate(ctx).getConnectionService().getAllConnections().size();
                            return count > 0
                                    ? PluginDiagnosticResult.passed(count + " WordPress site profile(s) configured")
                                    : PluginDiagnosticResult.warning("No WordPress site profiles configured yet");
                        }
                )
        );
    }
}
