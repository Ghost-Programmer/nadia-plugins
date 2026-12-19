package com.nadia.plugin.database;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaUiExtension;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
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
 * PF4J UI &amp; Diagnostic extension for {@code database-query}.
 */
@Extension
public class DatabaseQueryExtensions implements NadiaUiExtension, NadiaDiagnosticExtension {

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
        DatabaseConnectionService svc = DatabaseQueryRuntime.getOrCreate(context).getConnectionService();
        VBox root = new VBox(8);
        root.setPadding(new Insets(12));

        Label header = new Label(tr(context, "plugin.db.header", "🗄️ External Database Connections"));
        header.setStyle("-fx-font-size: 14px; -fx-font-weight: bold;");

        ListView<String> listView = new ListView<>();
        listView.setPrefHeight(140);
        Runnable refresh = () -> {
            listView.getItems().clear();
            for (var c : svc.getAllConnections()) {
                listView.getItems().add(c.name() + " (" + c.driver() + ") — " + c.dbName());
            }
        };
        refresh.run();

        TextField nameField = new TextField();
        nameField.setPromptText(tr(context, "plugin.db.profile_name", "Profile Name"));
        ComboBox<String> driverBox = new ComboBox<>();
        driverBox.getItems().addAll("postgresql", "mysql", "mariadb", "sqlite", "h2");
        driverBox.setValue("postgresql");
        TextField hostField = new TextField("localhost");
        TextField portField = new TextField("5432");
        TextField dbField = new TextField();
        dbField.setPromptText(tr(context, "plugin.db.db_name", "Database Name or File Path"));
        TextField userField = new TextField();
        userField.setPromptText(tr(context, "plugin.db.username", "Username"));
        PasswordField passField = new PasswordField();
        passField.setPromptText(tr(context, "plugin.db.password", "Password"));
        TextField noteField = new TextField();
        noteField.setPromptText(tr(context, "plugin.db.notes", "Notes"));
        Label statusLabel = new Label();

        Button saveBtn = new Button(tr(context, "plugin.db.save_btn", "Save Profile"));
        saveBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.database.tooltip.save_this_external_database_connection_profile", "Save this external database connection profile")));
        saveBtn.setOnAction(e -> {
            try {
                svc.saveConnection(new DatabaseConnectionService.DatabaseConnection(
                        nameField.getText().trim(), driverBox.getValue(), hostField.getText().trim(),
                        portField.getText().trim(), dbField.getText().trim(), userField.getText().trim(),
                        passField.getText(), noteField.getText().trim()));
                refresh.run();
                String savedName = nameField.getText().trim();
                statusLabel.setText(tr(context, "plugin.db.saved", "✅ Saved " + savedName, savedName));
            } catch (Exception ex) {
                statusLabel.setText("❌ " + ex.getMessage());
            }
        });

        Button deleteBtn = new Button(tr(context, "plugin.db.delete_btn", "Delete Selected"));
        deleteBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.database.tooltip.delete_the_selected_database_connection_profile", "Delete the selected database connection profile")));
        deleteBtn.setOnAction(e -> {
            String sel = listView.getSelectionModel().getSelectedItem();
            if (sel != null && sel.contains(" (")) {
                String name = sel.substring(0, sel.indexOf(" ("));
                svc.deleteConnection(name);
                refresh.run();
                statusLabel.setText(tr(context, "plugin.db.deleted", "Deleted " + name, name));
            }
        });

        root.getChildren().addAll(header, listView, nameField, driverBox,
                new HBox(8, hostField, portField), dbField, userField, passField, noteField,
                new HBox(8, saveBtn, deleteBtn), statusLabel);
        Tab tab = new Tab(tr(context, "plugin.db.tab_title", "🗄️ Databases"), root);
        tab.setClosable(false);
        return Optional.of(tab);
    }

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(
                PluginDiagnosticProbe.of(
                        "database_profiles",
                        "Database Query: Configured Profiles",
                        PluginDiagnosticCategory.EXTERNAL,
                        "Verifies plugin-local external database connection profiles",
                        ctx -> {
                            int count = DatabaseQueryRuntime.getOrCreate(ctx).getConnectionService().getAllConnections().size();
                            return count > 0
                                    ? PluginDiagnosticResult.passed(count + " external database profile(s) configured")
                                    : PluginDiagnosticResult.warning("No external database profiles configured yet");
                        }
                )
        );
    }
}
