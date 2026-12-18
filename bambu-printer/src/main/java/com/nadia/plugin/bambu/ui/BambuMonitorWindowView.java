package com.nadia.plugin.bambu.ui;

import com.nadia.plugin.bambu.model.BambuPrinterEntity;
import com.nadia.plugin.bambu.service.BambuService;

import eu.hansolo.tilesfx.Tile;
import eu.hansolo.tilesfx.TileBuilder;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.util.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;

/**
 * TilesFX dashboard window view for monitoring telemetry and print states of Bambu 3D printers.
 * Visualizes progress gauges, current print speed mode, nozzle and bed temperatures, and print durations.
 */
public class BambuMonitorWindowView extends VBox {
    /** Logger for printer telemetry dashboard events. */
    private static final Logger logger = LoggerFactory.getLogger(BambuMonitorWindowView.class);

    /** Service used to poll printer telemetry snapshots. */
    private final BambuService bambuService;
    /** Target printer IPv4 address or hostname. */
    private final String ip;
    /** Periodic JavaFX timeline that triggers telemetry refreshes every minute. */
    private final Timeline timeline;

    /** Gauge tile displaying overall print completion percentage. */
    private Tile progressTile;
    /** Numeric tile displaying current and target nozzle temperatures. */
    private Tile nozzleTile;
    /** Numeric tile displaying current and target heatbed temperatures. */
    private Tile bedTile;
    /** Text tile displaying the printer operational state or offline error message. */
    private Tile stateTile;
    /** Text tile displaying the active print speed profile. */
    private Tile speedTile;
    /** Text tile displaying the estimated remaining print time. */
    private Tile etaTile;
    /** Text tile displaying the total elapsed or estimated print duration. */
    private Tile totalTimeTile;

    /**
     * Constructs a new {@code BambuMonitorWindowView} for the specified printer IP.
     *
     * @param bambuService the service used to retrieve Bambu 3D printer telemetry
     * @param ip the IPv4 address or hostname of the printer
     */
    public BambuMonitorWindowView(BambuService bambuService, String ip) {
        this.bambuService = bambuService;
        this.ip = ip;

        getStyleClass().add("bambu-monitor-view");
        setPadding(new Insets(20));
        setSpacing(15);
        setAlignment(Pos.TOP_CENTER);

        // Build TilesFX dashboard UI
        GridPane grid = new GridPane();
        grid.setHgap(15);
        grid.setVgap(15);
        grid.setAlignment(Pos.CENTER);

        progressTile = TileBuilder.create()
                .skinType(Tile.SkinType.GAUGE)
                .prefSize(220, 220)
                .title("Print Progress")
                .unit("%")
                .minValue(0)
                .maxValue(100)
                .value(0)
                .valueColor(Color.web("#10b981"))
                .titleColor(Color.web("#94a3b8"))
                .build();

        stateTile = TileBuilder.create()
                .skinType(Tile.SkinType.TEXT)
                .prefSize(150, 100)
                .title("CURRENT STATE")
                .text("Offline")
                .titleColor(Color.web("#fbbf24"))
                .build();

        speedTile = TileBuilder.create()
                .skinType(Tile.SkinType.TEXT)
                .prefSize(150, 100)
                .title("SPEED MODE")
                .text("Standard")
                .titleColor(Color.web("#3b82f6"))
                .build();

        nozzleTile = TileBuilder.create()
                .skinType(Tile.SkinType.NUMBER)
                .prefSize(150, 105)
                .title("NOZZLE TEMP")
                .unit("°C")
                .value(0)
                .text("Target: 0°C")
                .valueColor(Color.web("#f87171"))
                .titleColor(Color.web("#94a3b8"))
                .build();

        bedTile = TileBuilder.create()
                .skinType(Tile.SkinType.NUMBER)
                .prefSize(150, 105)
                .title("BED TEMP")
                .unit("°C")
                .value(0)
                .text("Target: 0°C")
                .valueColor(Color.web("#f87171"))
                .titleColor(Color.web("#94a3b8"))
                .build();

        etaTile = TileBuilder.create()
                .skinType(Tile.SkinType.TEXT)
                .prefSize(220, 100)
                .title("ESTIMATED ETA")
                .text("0m")
                .titleColor(Color.web("#10b981"))
                .build();

        totalTimeTile = TileBuilder.create()
                .skinType(Tile.SkinType.TEXT)
                .prefSize(220, 100)
                .title("TOTAL PRINT TIME")
                .text("0m")
                .titleColor(Color.web("#cbd5e1"))
                .build();

        // Position items in Grid
        grid.add(progressTile, 0, 0, 2, 2);
        grid.add(stateTile, 2, 0);
        grid.add(speedTile, 3, 0);
        grid.add(nozzleTile, 2, 1);
        grid.add(bedTile, 3, 1);
        grid.add(etaTile, 0, 2, 2, 1);
        grid.add(totalTimeTile, 2, 2, 2, 1);

        getChildren().add(grid);
        VBox.setVgrow(grid, Priority.ALWAYS);

        // Fetch initial stats
        refreshStats();

        // Setup timeline to refresh every 60 seconds (1 minute)
        timeline = new Timeline(new KeyFrame(Duration.minutes(1), event -> refreshStats()));
        timeline.setCycleCount(Timeline.INDEFINITE);
        timeline.play();

        // Prevent thread leaks when the container is detached from the layout/scene
        sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene == null) {
                logger.info("[BambuMonitorWindowView] Detached from scene. Stopping refresh timeline.");
                timeline.stop();
            }
        });
    }

    /** Guard preventing overlapping background telemetry polls while a refresh is already in flight. */
    private final java.util.concurrent.atomic.AtomicBoolean isRefreshInProgress = new java.util.concurrent.atomic.AtomicBoolean(false);

    /**
     * Fetches the latest printer telemetry asynchronously on a virtual thread and schedules
     * a JavaFX Application Thread update when complete.
     */
    private void refreshStats() {
        // Skip scheduling if a previous telemetry request has not completed yet
        if (!isRefreshInProgress.compareAndSet(false, true)) {
            return;
        }
        Thread.ofVirtual().name("bambu-monitor-refresh-" + ip.replace(".", "_")).start(() -> {
            try {
                logger.trace("[BambuMonitorWindowView] Refreshing printer status for IP: {}", ip);
                Map<String, Object> stats = bambuService.getPrinterStats(ip);
                javafx.application.Platform.runLater(() -> applyStatsToTiles(stats));
            } finally {
                isRefreshInProgress.set(false);
            }
        });
    }

    /**
     * Populates all dashboard tiles from a telemetry map on the JavaFX Application Thread.
     *
     * @param stats key-value telemetry map returned by {@link BambuService#getPrinterStats(String)}
     */
    private void applyStatsToTiles(Map<String, Object> stats) {
        // Short-circuit and surface error status when the printer is unreachable or returns an error
        if (stats.containsKey("error")) {
            stateTile.setText("Offline");
            stateTile.setDescription((String) stats.get("error"));
            return;
        }

        // Extract numeric progress safely, defaulting to 0 when absent or non-numeric
        Object progressObj = stats.get("progress");
        double progress = 0.0;
        if (progressObj instanceof Number) {
            progress = ((Number) progressObj).doubleValue();
        }
        progressTile.setValue(progress);

        // Extract state and speed mode with sensible defaults
        String currentState = (String) stats.getOrDefault("current_state", "Offline");
        stateTile.setText(currentState);

        String speedMode = (String) stats.getOrDefault("speed_mode", "Standard");
        speedTile.setText(speedMode);

        // Extract and format remaining ETA duration
        Object etaObj = stats.get("eta_minutes");
        int eta = 0;
        if (etaObj instanceof Number) {
            eta = ((Number) etaObj).intValue();
        }
        etaTile.setText(formatDuration(eta));

        // Extract and format total print duration
        Object totalTimeObj = stats.get("total_time_minutes");
        int totalTime = 0;
        if (totalTimeObj instanceof Number) {
            totalTime = ((Number) totalTimeObj).intValue();
        }
        totalTimeTile.setText(formatDuration(totalTime));

        // Extract current and target nozzle temperatures
        Object nozzleTempObj = stats.get("nozzle_temp");
        double nozzleTemp = 0.0;
        if (nozzleTempObj instanceof Number) {
            nozzleTemp = ((Number) nozzleTempObj).doubleValue();
        }
        nozzleTile.setValue(nozzleTemp);

        Object nozzleTargetObj = stats.get("nozzle_target_temp");
        double nozzleTarget = 0.0;
        if (nozzleTargetObj instanceof Number) {
            nozzleTarget = ((Number) nozzleTargetObj).doubleValue();
        }
        nozzleTile.setText("Target: " + nozzleTarget + "°C");

        // Extract current and target bed temperatures
        Object bedTempObj = stats.get("bed_temp");
        double bedTemp = 0.0;
        if (bedTempObj instanceof Number) {
            bedTemp = ((Number) bedTempObj).doubleValue();
        }
        bedTile.setValue(bedTemp);

        Object bedTargetObj = stats.get("bed_target_temp");
        double bedTarget = 0.0;
        if (bedTargetObj instanceof Number) {
            bedTarget = ((Number) bedTargetObj).doubleValue();
        }
        bedTile.setText("Target: " + bedTarget + "°C");
    }

    /**
     * Formats a duration in minutes into a compact hours/minutes display string.
     *
     * @param minutes non-negative duration in whole minutes
     * @return formatted string such as {@code "2h 15m"} or {@code "45m"} (or {@code "0m"} if {@code minutes <= 0})
     */
    private String formatDuration(int minutes) {
        if (minutes <= 0) {
            return "0m";
        }
        int h = minutes / 60;
        int m = minutes % 60;
        // Omit the hour component for durations under one hour
        if (h > 0) {
            return h + "h " + m + "m";
        } else {
            return m + "m";
        }
    }
}
