package com.nadia.plugin.pa.ui;

import javafx.scene.Node;
import javafx.scene.control.Label;

/**
 * Lightweight icon helper for Personal Assistant JavaFX buttons.
 */
final class UiIcons {
    private UiIcons() {}

    static Node edit(int size, String color) {
        Label l = new Label("✎");
        l.setStyle("-fx-font-size: " + size + "px;");
        return l;
    }

    static Node trash(int size) {
        Label l = new Label("🗑");
        l.setStyle("-fx-font-size: " + size + "px;");
        return l;
    }
}
