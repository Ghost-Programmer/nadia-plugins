package com.nadia.plugin.network.ui;

import com.nadia.app.plugin.api.PluginI18n;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/**
 * Placeholder sidebar panel initially docked in the Right Panel of the Network Operations Center
 * workspace. Can be dragged freely between the Right and Left side panels via its card header.
 *
 * <p><b>Threading Model:</b> JavaFX Application Thread only.</p>
 */
public class RightPlaceholderPanel extends VBox {

    /**
     * Constructs the themed right-panel placeholder.
     */
    public RightPlaceholderPanel() {
        setSpacing(8);
        setPadding(new Insets(16, 12, 16, 12));
        setAlignment(Pos.CENTER);
        VBox.setVgrow(this, Priority.ALWAYS);
        setStyle("-fx-background-color: -input-bg; -fx-border-color: -input-border; "
                + "-fx-border-style: dashed; -fx-border-radius: 8px; -fx-background-radius: 8px;");

        Label icon = new Label("📋");
        icon.setStyle("-fx-font-size: 24px;");

        Label title = new Label(PluginI18n.t(
                "plugin.network.ui.right_placeholder_title",
                "Operations Panel Placeholder"));
        title.setWrapText(true);
        title.setStyle("-fx-text-fill: -title-color; -fx-font-size: 12.5px; -fx-font-weight: bold;");

        Label body = new Label(PluginI18n.t(
                "plugin.network.ui.right_placeholder_body",
                "Reserved for upcoming NOC widgets (incidents, alerts, and staff actions). Drag the header to move this panel between Left and Right docks."));
        body.setWrapText(true);
        body.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 11px; -fx-text-alignment: center;");

        getChildren().addAll(icon, title, body);
    }
}
