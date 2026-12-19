package com.nadia.plugin.wordpress;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaUiExtension;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.PasswordField;
import javafx.scene.control.Tab;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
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
        VBox root = new VBox(10);
        root.setPadding(new Insets(12));

        Label header = new Label(tr(context, "plugin.wp.header", "📝 WordPress Site Connections"));
        header.setStyle("-fx-font-size: 14px; -fx-font-weight: bold;");

        ListView<String> listView = new ListView<>();
        listView.setPrefHeight(160);
        Runnable refresh = () -> {
            listView.getItems().clear();
            for (var c : service.getAllConnections()) {
                listView.getItems().add(c.name() + " — " + c.url());
            }
        };
        refresh.run();

        TextField nameField = new TextField();
        nameField.setPromptText(tr(context, "plugin.wp.site_name", "Site Name (e.g., Main Blog)"));
        TextField urlField = new TextField();
        urlField.setPromptText(tr(context, "plugin.wp.site_url", "Site URL (e.g., https://example.com)"));
        TextField userField = new TextField();
        userField.setPromptText(tr(context, "plugin.wp.username", "Username"));
        PasswordField passField = new PasswordField();
        passField.setPromptText(tr(context, "plugin.wp.app_password", "Application Password"));
        TextField noteField = new TextField();
        noteField.setPromptText(tr(context, "plugin.wp.notes", "Notes / Description"));
        Label statusLabel = new Label();

        Button saveBtn = new Button(tr(context, "plugin.wp.save_btn", "Save Site"));
        saveBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.wordpress.tooltip.save_this_wordpress_site_connection_profile", "Save this WordPress site connection profile")));
        saveBtn.setOnAction(e -> {
            try {
                service.saveConnection(new WordpressConnectionService.WordpressConnection(
                        nameField.getText().trim(), urlField.getText().trim(),
                        userField.getText().trim(), passField.getText(), noteField.getText().trim()));
                refresh.run();
                String savedName = nameField.getText().trim();
                statusLabel.setText(tr(context, "plugin.wp.saved", "✅ Saved " + savedName, savedName));
            } catch (Exception ex) {
                statusLabel.setText("❌ " + ex.getMessage());
            }
        });

        Button deleteBtn = new Button(tr(context, "plugin.wp.delete_btn", "Delete Selected"));
        deleteBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.wordpress.tooltip.delete_the_selected_wordpress_site_connection", "Delete the selected WordPress site connection")));
        deleteBtn.setOnAction(e -> {
            String sel = listView.getSelectionModel().getSelectedItem();
            if (sel != null && sel.contains(" — ")) {
                String name = sel.substring(0, sel.indexOf(" — "));
                service.deleteConnection(name);
                refresh.run();
                statusLabel.setText(tr(context, "plugin.wp.deleted", "Deleted " + name, name));
            }
        });

        root.getChildren().addAll(header, listView, nameField, urlField, userField, passField, noteField,
                new HBox(8, saveBtn, deleteBtn), statusLabel);
        Tab tab = new Tab(tr(context, "plugin.wp.tab_title", "📝 WordPress"), root);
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
