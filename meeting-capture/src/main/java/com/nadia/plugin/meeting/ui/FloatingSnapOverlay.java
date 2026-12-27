package com.nadia.plugin.meeting.ui;

import com.nadia.plugin.meeting.capture.ScreenCaptureManager.MonitorInfo;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.paint.Color;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.util.Duration;

import java.util.List;

/**
 * Always-on-top floating HUD pill placed directly on the user's focused target monitor during
 * active meeting capture. Provides 1-click {@code 📸 Snap Slide} (temporarily hiding itself
 * during the screenshot so it never appears in the captured slide) and {@code ⏹ Stop}.
 */
public class FloatingSnapOverlay {

    private Stage stage;
    private final Label recLabel = new Label("🔴 00:00");
    private final Button snapBtn = new Button("📸 Snap Slide");
    private final Button stopBtn = new Button("⏹ Stop");
    private double dragOffsetX;
    private double dragOffsetY;

    public void showOnMonitor(MonitorInfo monitor, Runnable onSnapSlide, Runnable onStop) {
        Runnable showTask = () -> {
            closeNow();
            Stage newStage = new Stage(StageStyle.TRANSPARENT);
            this.stage = newStage;
            newStage.setAlwaysOnTop(true);
            newStage.setTitle("Nadia Meeting Snap");

            recLabel.setStyle("-fx-text-fill: #fca5a5; -fx-font-weight: bold; -fx-font-family: 'Consolas', monospace; -fx-font-size: 12.5px;");

            snapBtn.setStyle(
                    "-fx-background-color: #6366f1; -fx-text-fill: white; -fx-font-weight: bold;"
                            + "-fx-background-radius: 14; -fx-padding: 5 12; -fx-font-size: 12px; -fx-cursor: hand;");
            snapBtn.setOnAction(e -> {
                if (onSnapSlide != null) {
                    // Temporarily hide the floating pill so it never appears in the captured slide
                    newStage.setOpacity(0.0);
                    PauseTransition pause = new PauseTransition(Duration.millis(140));
                    pause.setOnFinished(ev -> {
                        onSnapSlide.run();
                        if (this.stage == newStage) {
                            newStage.setOpacity(1.0);
                            flashSnapConfirmation();
                        }
                    });
                    pause.play();
                }
            });

            stopBtn.setStyle(
                    "-fx-background-color: #dc2626; -fx-text-fill: white; -fx-font-weight: bold;"
                            + "-fx-background-radius: 14; -fx-padding: 5 10; -fx-font-size: 11.5px; -fx-cursor: hand;");
            stopBtn.setOnAction(e -> {
                if (onStop != null) onStop.run();
            });

            HBox pill = new HBox(10, recLabel, snapBtn, stopBtn);
            pill.setAlignment(Pos.CENTER);
            pill.setMinSize(320, 48);
            pill.setPrefSize(320, 48);
            pill.setPadding(new Insets(8, 14, 8, 14));
            pill.setStyle(
                    "-fx-background-color: rgba(15, 23, 42, 0.96);"
                            + "-fx-background-radius: 24;"
                            + "-fx-border-color: #6366f1;"
                            + "-fx-border-width: 2;"
                            + "-fx-border-radius: 24;"
                            + "-fx-effect: dropshadow(gaussian, rgba(0,0,0,0.65), 14, 0.25, 0, 4);");

            // Allow dragging the floating pill anywhere on the target monitor
            pill.setOnMousePressed(e -> {
                dragOffsetX = e.getScreenX() - newStage.getX();
                dragOffsetY = e.getScreenY() - newStage.getY();
            });
            pill.setOnMouseDragged(e -> {
                newStage.setX(e.getScreenX() - dragOffsetX);
                newStage.setY(e.getScreenY() - dragOffsetY);
            });

            Scene scene = new Scene(pill, 336, 62);
            scene.setFill(Color.TRANSPARENT);
            newStage.setScene(scene);

            // Resolve target monitor using JavaFX Screen visual bounds (HiDPI-accurate on Windows)
            Rectangle2D vb = resolveFxVisualBounds(monitor);
            double targetX = vb.getMinX() + Math.max(16.0, (vb.getWidth() - 336.0) / 2.0);
            double targetY = vb.getMinY() + 24.0;
            newStage.setX(targetX);
            newStage.setY(targetY);

            newStage.show();
            // Reinforce HWND_TOPMOST after show() so Windows keeps the pill above maximized windows
            newStage.setAlwaysOnTop(false);
            newStage.setAlwaysOnTop(true);
            newStage.toFront();
        };
        if (Platform.isFxApplicationThread()) {
            showTask.run();
        } else {
            Platform.runLater(showTask);
        }
    }

    private static Rectangle2D resolveFxVisualBounds(MonitorInfo monitor) {
        List<Screen> screens = Screen.getScreens();
        if (screens != null && !screens.isEmpty()) {
            if (monitor != null && monitor.index() >= 0 && monitor.index() < screens.size()) {
                return screens.get(monitor.index()).getVisualBounds();
            }
            return Screen.getPrimary().getVisualBounds();
        }
        return new Rectangle2D(0, 0, 1280, 720);
    }

    public boolean isShowing() {
        return stage != null && stage.isShowing();
    }

    public void updateElapsed(long seconds) {
        String text = String.format("🔴 %02d:%02d", seconds / 60, seconds % 60);
        Platform.runLater(() -> recLabel.setText(text));
    }

    private void flashSnapConfirmation() {
        snapBtn.setText("✓ Snapped!");
        snapBtn.setStyle(
                "-fx-background-color: #10b981; -fx-text-fill: #052e16; -fx-font-weight: bold;"
                        + "-fx-background-radius: 14; -fx-padding: 5 12; -fx-font-size: 12px; -fx-cursor: hand;");
        PauseTransition reset = new PauseTransition(Duration.millis(900));
        reset.setOnFinished(e -> {
            snapBtn.setText("📸 Snap Slide");
            snapBtn.setStyle(
                    "-fx-background-color: #6366f1; -fx-text-fill: white; -fx-font-weight: bold;"
                            + "-fx-background-radius: 14; -fx-padding: 5 12; -fx-font-size: 12px; -fx-cursor: hand;");
        });
        reset.play();
    }

    private void closeNow() {
        if (stage != null) {
            stage.close();
            stage = null;
        }
    }

    public void close() {
        if (Platform.isFxApplicationThread()) {
            closeNow();
        } else {
            Platform.runLater(this::closeNow);
        }
    }
}
