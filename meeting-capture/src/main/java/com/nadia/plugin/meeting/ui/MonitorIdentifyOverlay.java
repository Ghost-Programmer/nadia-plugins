package com.nadia.plugin.meeting.ui;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;

/**
 * Displays large, translucent always-on-top monitor identification numbers ({@code 1}, {@code 2}, ...)
 * across all connected screens for ~2.2 seconds whenever the user selects or identifies a display,
 * highlighting the currently selected monitor.
 */
public final class MonitorIdentifyOverlay {

    private static final List<Stage> ACTIVE_STAGES = new ArrayList<>();
    private static PauseTransition activeAutoClose;

    private MonitorIdentifyOverlay() {}

    /**
     * Flashes display numbers across all connected JavaFX {@link Screen}s, highlighting
     * {@code selectedIndex} (0-based) if valid.
     */
    public static void showScreenNumbers(int selectedIndex) {
        Runnable task = () -> {
            closeAllNow();
            List<Screen> screens = Screen.getScreens();
            if (screens == null || screens.isEmpty()) return;

            for (int i = 0; i < screens.size(); i++) {
                Screen screen = screens.get(i);
                Rectangle2D vb = screen.getVisualBounds();
                boolean selected = (i == selectedIndex);

                Stage st = new Stage(StageStyle.TRANSPARENT);
                st.setAlwaysOnTop(true);

                Label numLabel = new Label(String.valueOf(i + 1));
                numLabel.setStyle("-fx-text-fill: " + (selected ? "#6ee7b7" : "#f8fafc")
                        + "; -fx-font-size: 64px; -fx-font-weight: bold;");

                Label subLabel = new Label("Display " + (i + 1)
                        + " (" + (int) vb.getWidth() + "×" + (int) vb.getHeight() + ")"
                        + (selected ? "  ✓ SELECTED" : ""));
                subLabel.setStyle("-fx-text-fill: " + (selected ? "#a7f3d0" : "#cbd5e1")
                        + "; -fx-font-size: 13px; -fx-font-weight: bold;");

                VBox box = new VBox(4, numLabel, subLabel);
                box.setAlignment(Pos.CENTER);
                box.setMinSize(240, 136);
                box.setPrefSize(240, 136);
                box.setStyle(
                        "-fx-background-color: " + (selected ? "rgba(16, 185, 129, 0.28)" : "rgba(15, 23, 42, 0.90)") + ";"
                                + "-fx-background-radius: 20;"
                                + "-fx-border-color: " + (selected ? "#10b981" : "#6366f1") + ";"
                                + "-fx-border-width: " + (selected ? "3" : "2") + ";"
                                + "-fx-border-radius: 20;"
                                + "-fx-effect: dropshadow(gaussian, rgba(0,0,0,0.65), 18, 0.25, 0, 6);");

                Scene scene = new Scene(box, 256, 152);
                scene.setFill(Color.TRANSPARENT);
                st.setScene(scene);

                st.setX(vb.getMinX() + (vb.getWidth() - 256.0) / 2.0);
                st.setY(vb.getMinY() + (vb.getHeight() - 152.0) / 2.0);
                st.show();
                st.setAlwaysOnTop(false);
                st.setAlwaysOnTop(true);
                st.toFront();
                ACTIVE_STAGES.add(st);
            }

            activeAutoClose = new PauseTransition(Duration.seconds(2.2));
            activeAutoClose.setOnFinished(e -> closeAllNow());
            activeAutoClose.play();
        };

        if (Platform.isFxApplicationThread()) {
            task.run();
        } else {
            Platform.runLater(task);
        }
    }

    private static void closeAllNow() {
        if (activeAutoClose != null) {
            activeAutoClose.stop();
            activeAutoClose = null;
        }
        for (Stage st : ACTIVE_STAGES) {
            try { st.close(); } catch (Exception ignored) {}
        }
        ACTIVE_STAGES.clear();
    }
}
