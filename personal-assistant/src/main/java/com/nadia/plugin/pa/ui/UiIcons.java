package com.nadia.plugin.pa.ui;

import javafx.scene.Node;
import javafx.scene.control.Label;

/**
 * Lightweight icon helper for Personal Assistant JavaFX buttons.
 * Ensures explicit foreground color styling so glyph icons remain high-contrast
 * across both dark and light application themes.
 */
final class UiIcons {

    /**
     * Private constructor to prevent instantiation of this static helper class.
     */
    private UiIcons() {}

    /**
     * Creates a pencil/edit icon label with the specified font size and CSS foreground color.
     *
     * @param size  font size in pixels
     * @param color CSS color token or hex value (defaults to {@code -text-color} when blank)
     * @return styled {@link Label} node
     */
    static Node edit(int size, String color) {
        Label l = new Label("✎");
        String fill = (color != null && !color.isBlank()) ? color : "-text-color";
        l.setStyle("-fx-font-size: " + size + "px; -fx-text-fill: " + fill + ";");
        return l;
    }

    /**
     * Creates a trash/delete icon label rendered in high-contrast white for danger/remove buttons.
     *
     * @param size font size in pixels
     * @return styled {@link Label} node
     */
    static Node trash(int size) {
        return trash(size, "#ffffff");
    }

    /**
     * Creates a trash/delete icon label with the specified font size and CSS foreground color.
     *
     * @param size  font size in pixels
     * @param color CSS color token or hex value (defaults to {@code #ffffff} when blank)
     * @return styled {@link Label} node
     */
    static Node trash(int size, String color) {
        Label l = new Label("🗑");
        String fill = (color != null && !color.isBlank()) ? color : "#ffffff";
        l.setStyle("-fx-font-size: " + size + "px; -fx-text-fill: " + fill + ";");
        return l;
    }
}
