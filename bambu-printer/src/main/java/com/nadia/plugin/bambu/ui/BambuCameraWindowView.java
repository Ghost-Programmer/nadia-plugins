package com.nadia.plugin.bambu.ui;

import com.nadia.plugin.bambu.model.BambuPrinterEntity;
import com.nadia.plugin.bambu.service.BambuService;

import javafx.animation.AnimationTimer;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.*;
import javafx.scene.image.Image;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import pl.grzeslowski.jbambuapi.camera.TlsCamera;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Live Camera Stream viewer component for Bambu 3D printers using JBambuAPI.
 * Connects directly via TLS (port 6000) using JBambuAPI's TlsCamera, decodes real-time JPEG frames,
 * renders HUD telemetry overlays, controls chamber LED illumination, and supports high-res snapshot export.
 */
public class BambuCameraWindowView extends VBox {

    /** Logger for camera streaming, snapshot, and telemetry diagnostics. */
    private static final Logger logger = LoggerFactory.getLogger(BambuCameraWindowView.class);

    /** Service managing Bambu printer discovery, camera creation, and telemetry queries. */
    private final BambuService bambuService;
    /** Target printer IPv4 address or hostname. */
    private final String ip;
    /** Display model name of the printer. */
    private final String model;
    /** Printer serial number used for identification. */
    private final String serial;
    /** TLS stream URI pointing to the printer's port 6000 camera endpoint. */
    private final String streamUri;

    /** Fixed-size JavaFX canvas onto which live JPEG frames or fallback chamber graphics are drawn. */
    private final Canvas streamCanvas = new Canvas(640, 360);
    /** Top-left HUD badge indicating connection state (connecting, live, standby, unapproved). */
    private final Label statusOverlayLabel = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.connecting", "🟡 CONNECTING"));
    /** Top-right HUD badge displaying live measured FPS or standby stream info. */
    private final Label telemetryOverlayLabel = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.jbambuapi_tls_30_fps", "JBambuAPI TLS @ 30 FPS"));
    /** Bottom-left HUD label showing print state, layer progress, and completion percentage. */
    private final Label hudBottomLeft = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.layer_progress", "Layer: -- | Progress: --"));
    /** Bottom-right HUD label showing nozzle, bed, and chamber temperatures. */
    private final Label hudBottomRight = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.nozzle_bed", "Nozzle: -- | Bed: --"));
    /** Centered transient toast label for user action feedback. */
    private final Label notificationLabel = new Label("");

    /** JavaFX animation timer driving the simulated standby chamber view when live frames are absent. */
    private AnimationTimer fallbackRenderLoop;
    /** Virtual thread reading JPEG frames from the TLS camera stream. */
    private Thread cameraStreamThread;
    /** Virtual thread polling printer telemetry every 5 seconds. */
    private Thread telemetryThread;
    /** Lifecycle flag controlling active stream and polling loops. */
    private volatile boolean isRunning = true;
    /** Flag indicating whether live frames are currently arriving from the camera stream. */
    private volatile boolean isReceivingLiveFrames = false;
    /** Idempotency guard ensuring {@link #dispose()} tears down resources only once. */
    private final java.util.concurrent.atomic.AtomicBoolean isDisposed = new java.util.concurrent.atomic.AtomicBoolean(false);

    /** Currently open JBambuAPI TLS camera client, or {@code null} when disconnected. */
    private TlsCamera activeCamera;
    /** Most recently decoded live camera frame, used to suppress fallback rendering. */
    private volatile Image latestFrameImage = null;
    /** Rolling frame counter reset every second for FPS calculation. */
    private final AtomicInteger frameCounter = new AtomicInteger(0);
    /** Epoch millisecond timestamp of the last FPS computation. */
    private final AtomicLong lastFpsCalcTime = new AtomicLong(System.currentTimeMillis());
    /** Most recently computed live stream frame rate in frames per second. */
    private volatile double currentFps = 0.0;

    /** Latest printer telemetry snapshot shared between the HUD and fallback chamber renderer. */
    private Map<String, Object> currentStats = Map.of();
    /** Local toggle state for the printer chamber LED illumination. */
    private boolean chamberLightOn = true;

    /**
     * Constructs a new {@code BambuCameraWindowView} for monitoring a Bambu 3D printer.
     *
     * @param bambuService the service used to communicate with Bambu Lab 3D printers
     * @param ip the IPv4 address or hostname of the printer
     * @param model the model name of the printer (e.g., "X1-Carbon", "P1S")
     * @param serial the serial number of the printer
     */
    public BambuCameraWindowView(BambuService bambuService, String ip, String model, String serial) {
        this.bambuService = bambuService;
        this.ip = ip;
        this.model = model != null ? model : "Bambu 3D Printer";
        this.serial = serial != null ? serial : "Unknown";
        this.streamUri = "tls://" + ip + ":6000";

        setPadding(new Insets(15));
        setSpacing(12);
        setAlignment(Pos.TOP_CENTER);
        getStyleClass().add("bambu-camera-view");
        setStyle("-fx-background-color: -header-bg;");

        buildUI();
        startStreamServices();

        // Lifecycle listener to stop animation timers and threads on detach
        sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene == null) {
                dispose();
            }
        });
    }

    /**
     * Constructs the header bar, video viewport with HUD overlays, and camera control toolbar.
     */
    private void buildUI() {
        // 1. Header Bar
        HBox headerBar = new HBox(10);
        headerBar.setAlignment(Pos.CENTER_LEFT);

        VBox titleBox = new VBox(2);
        Label titleLabel = new Label("📹 Live Camera Stream: " + model);
        titleLabel.setStyle("-fx-font-size: 15px; -fx-font-weight: bold; -fx-text-fill: -title-color;");

        Label uriLabel = new Label("JBambuAPI TLS Stream: " + streamUri);
        uriLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: -text-muted; -fx-font-family: monospace;");
        titleBox.getChildren().addAll(titleLabel, uriLabel);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button copyUrlBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.copy_stream_uri", "📋 Copy Stream URI"));
        copyUrlBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.tooltip.copy_the_printer_s_tls_camera", "Copy the printer's TLS camera stream URI to clipboard")));
        copyUrlBtn.getStyleClass().add("btn-secondary");
        copyUrlBtn.setStyle("-fx-font-size: 11px; -fx-cursor: hand;");
        copyUrlBtn.setOnAction(e -> {
            Clipboard clipboard = Clipboard.getSystemClipboard();
            ClipboardContent content = new ClipboardContent();
            content.putString(streamUri);
            clipboard.setContent(content);
            showNotification("✅ Camera URI copied to clipboard: " + streamUri);
        });

        headerBar.getChildren().addAll(titleBox, spacer, copyUrlBtn);

        // 2. Video Viewport Frame with HUD Overlays
        StackPane videoFrame = new StackPane();
        videoFrame.setStyle("-fx-background-color: #020617; -fx-border-color: -window-border; -fx-border-width: 1px; -fx-border-radius: 8; -fx-background-radius: 8;");
        videoFrame.setPadding(new Insets(0));
        videoFrame.setAlignment(Pos.CENTER);
        videoFrame.setMinSize(640, 360);
        videoFrame.setMaxSize(640, 360);

        // Canvas for live rendering
        streamCanvas.setWidth(640);
        streamCanvas.setHeight(360);

        // HUD Overlay elements
        statusOverlayLabel.setStyle("-fx-background-color: rgba(234, 179, 8, 0.85); -fx-text-fill: black; -fx-font-size: 10px; -fx-font-weight: bold; -fx-padding: 3 8; -fx-background-radius: 4;");
        StackPane.setAlignment(statusOverlayLabel, Pos.TOP_LEFT);
        StackPane.setMargin(statusOverlayLabel, new Insets(12));

        telemetryOverlayLabel.setStyle("-fx-background-color: rgba(15, 23, 42, 0.8); -fx-text-fill: #94a3b8; -fx-font-size: 10px; -fx-font-weight: bold; -fx-padding: 3 8; -fx-background-radius: 4; -fx-border-color: rgba(255,255,255,0.1); -fx-border-radius: 4;");
        StackPane.setAlignment(telemetryOverlayLabel, Pos.TOP_RIGHT);
        StackPane.setMargin(telemetryOverlayLabel, new Insets(12));

        hudBottomLeft.setStyle("-fx-background-color: rgba(15, 23, 42, 0.8); -fx-text-fill: #e2e8f0; -fx-font-size: 11px; -fx-padding: 4 10; -fx-background-radius: 4; -fx-font-family: monospace;");
        StackPane.setAlignment(hudBottomLeft, Pos.BOTTOM_LEFT);
        StackPane.setMargin(hudBottomLeft, new Insets(12));

        hudBottomRight.setStyle("-fx-background-color: rgba(15, 23, 42, 0.8); -fx-text-fill: #e2e8f0; -fx-font-size: 11px; -fx-padding: 4 10; -fx-background-radius: 4; -fx-font-family: monospace;");
        StackPane.setAlignment(hudBottomRight, Pos.BOTTOM_RIGHT);
        StackPane.setMargin(hudBottomRight, new Insets(12));

        notificationLabel.setStyle("-fx-background-color: rgba(16, 185, 129, 0.9); -fx-text-fill: white; -fx-font-size: 11px; -fx-font-weight: bold; -fx-padding: 6 12; -fx-background-radius: 20;");
        notificationLabel.setVisible(false);
        StackPane.setAlignment(notificationLabel, Pos.CENTER);

        videoFrame.getChildren().addAll(streamCanvas, statusOverlayLabel, telemetryOverlayLabel, hudBottomLeft, hudBottomRight, notificationLabel);

        // 3. Camera Controls Toolbar
        HBox controlsToolbar = new HBox(8);
        controlsToolbar.setAlignment(Pos.CENTER);
        controlsToolbar.setMaxWidth(640);

        Button snapshotBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.capture_snapshot", "📸 Capture Snapshot"));
        snapshotBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.tooltip.save_a_png_snapshot_of_the", "Save a PNG snapshot of the current camera frame")));
        snapshotBtn.getStyleClass().add("btn-primary");
        snapshotBtn.setStyle("-fx-font-size: 11px; -fx-cursor: hand; -fx-padding: 6 12;");
        snapshotBtn.setOnAction(e -> handleCaptureSnapshot());

        Button lightBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.chamber_light_on", "💡 Chamber Light: ON"));
        lightBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.tooltip.toggle_the_printer_chamber_led_light", "Toggle the printer chamber LED light")));
        lightBtn.getStyleClass().add("btn-secondary");
        lightBtn.setStyle("-fx-font-size: 11px; -fx-cursor: hand; -fx-padding: 6 12;");
        lightBtn.setOnAction(e -> {
            chamberLightOn = !chamberLightOn;
            lightBtn.setText("💡 Chamber Light: " + (chamberLightOn ? "ON" : "OFF"));
            if (bambuService != null) {
                bambuService.setChamberLight(ip, chamberLightOn);
            }
            showNotification(chamberLightOn ? "💡 Chamber LED illumination activated" : "💡 Chamber LED illumination dimmed");
        });

        Button reconnectBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.reconnect_stream", "🔄 Reconnect Stream"));
        reconnectBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.tooltip.reconnect_the_tls_camera_stream_and", "Reconnect the TLS camera stream and refresh telemetry")));
        reconnectBtn.getStyleClass().add("btn-secondary");
        reconnectBtn.setStyle("-fx-font-size: 11px; -fx-cursor: hand; -fx-padding: 6 12;");
        reconnectBtn.setOnAction(e -> {
            showNotification("🔄 Reconnecting JBambuAPI camera stream on port 6000...");
            restartCameraStream();
            refreshTelemetry();
        });

        Region toolSpacer = new Region();
        HBox.setHgrow(toolSpacer, Priority.ALWAYS);

        Label resolutionTag = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.bambu.ui.jbambuapi_tls_stream_port_6000", "JBambuAPI TLS Stream | Port 6000"));
        resolutionTag.setStyle("-fx-font-size: 11px; -fx-text-fill: -text-muted;");

        controlsToolbar.getChildren().addAll(snapshotBtn, lightBtn, reconnectBtn, toolSpacer, resolutionTag);

        getChildren().addAll(headerBar, videoFrame, controlsToolbar);
    }

    /**
     * Starts the TLS camera stream worker, fallback chamber renderer, and telemetry polling loop.
     */
    private void startStreamServices() {
        startCameraStream();
        startFallbackRenderer();
        startTelemetryPoller();
    }

    /**
     * Launches a virtual thread that connects to the printer's TLS camera stream, decodes incoming
     * JPEG frames, updates FPS telemetry, and automatically retries on transient disconnects.
     */
    private void startCameraStream() {
        // Do not spawn background workers after view disposal
        if (isDisposed.get()) return;
        stopCameraStream();
        isRunning = true;

        cameraStreamThread = Thread.ofVirtual()
                .name("bambu-cam-stream-" + ip.replace(".", "_"))
                .start(() -> {
                    logger.info("[BambuCameraWindowView] Initiating JBambuAPI camera stream for {}", ip);

                    while (isRunning && !isDisposed.get() && !Thread.currentThread().isInterrupted()) {
                        // Enforce network approval guardrail before opening a socket to the printer
                        if (bambuService != null && !bambuService.isNetworkApprovedFor(ip)) {
                            logger.info("[BambuCameraWindowView] Network is not approved for printer at {}. Standing by without connecting.", ip);
                            if (isRunning && !isDisposed.get()) {
                                Platform.runLater(() -> {
                                    if (!isRunning || isDisposed.get()) return;
                                    statusOverlayLabel.setText("🚫 UNAPPROVED NETWORK");
                                    statusOverlayLabel.setStyle("-fx-background-color: rgba(239, 68, 68, 0.85); -fx-text-fill: white; -fx-font-size: 10px; -fx-font-weight: bold; -fx-padding: 3 8; -fx-background-radius: 4;");
                                });
                            }
                            try {
                                Thread.sleep(3000);
                            } catch (InterruptedException ie) {
                                Thread.currentThread().interrupt();
                                break;
                            }
                            continue;
                        }

                        // Without a service reference (e.g. preview mode), stay in fallback rendering permanently
                        if (bambuService == null) {
                            logger.debug("[BambuCameraWindowView] BambuService is null, staying in fallback mode");
                            if (isRunning && !isDisposed.get()) {
                                Platform.runLater(this::setStandbyStatus);
                            }
                            break;
                        }

                        // Probe port reachability first to avoid blocking TLS handshakes against offline printers
                        if (!bambuService.isPrinterCameraReachable(ip, BambuService.DEFAULT_CAMERA_PORT)) {
                            logger.debug("[BambuCameraWindowView] Printer camera at {}:{} is offline/unreachable. Standing by.", ip, BambuService.DEFAULT_CAMERA_PORT);
                            if (isRunning && !isDisposed.get()) {
                                Platform.runLater(this::setStandbyStatus);
                            }
                            try {
                                Thread.sleep(10000);
                            } catch (InterruptedException ie) {
                                Thread.currentThread().interrupt();
                                break;
                            }
                            continue;
                        }

                        if (isRunning && !isDisposed.get()) {
                            Platform.runLater(() -> {
                                if (!isRunning || isDisposed.get()) return;
                                statusOverlayLabel.setText("🟡 CONNECTING");
                                statusOverlayLabel.setStyle("-fx-background-color: rgba(234, 179, 8, 0.85); -fx-text-fill: black; -fx-font-size: 10px; -fx-font-weight: bold; -fx-padding: 3 8; -fx-background-radius: 4;");
                            });
                        }

                        TlsCamera camera = null;
                        try {
                            camera = bambuService.createCamera(ip);
                            if (camera == null) {
                                logger.warn("[BambuCameraWindowView] Could not create camera config for IP: {}", ip);
                                if (isRunning && !isDisposed.get()) {
                                    Platform.runLater(this::setStandbyStatus);
                                }
                                Thread.sleep(3000);
                                continue;
                            }

                            // Re-check lifecycle flags before initiating blocking TLS connect
                            if (!isRunning || isDisposed.get() || Thread.currentThread().isInterrupted()) {
                                final TlsCamera c = camera;
                                Thread.ofVirtual().name("bambu-cam-close-cancel").start(() -> {
                                    try { c.close(); } catch (Throwable ignored) {}
                                });
                                break;
                            }

                            activeCamera = camera;
                            camera.connect();
                            logger.info("[BambuCameraWindowView] JBambuAPI TLS Camera connected successfully to {}:6000", ip);

                            if (isRunning && !isDisposed.get()) {
                                Platform.runLater(() -> {
                                    if (!isRunning || isDisposed.get()) return;
                                    statusOverlayLabel.setText("🔴 LIVE (TLS)");
                                    statusOverlayLabel.setStyle("-fx-background-color: rgba(239, 68, 68, 0.85); -fx-text-fill: white; -fx-font-size: 10px; -fx-font-weight: bold; -fx-padding: 3 8; -fx-background-radius: 4;");
                                });
                            }

                            for (byte[] frameBytes : camera) {
                                if (!isRunning || isDisposed.get() || Thread.currentThread().isInterrupted()) {
                                    break;
                                }

                                if (frameBytes != null && frameBytes.length > 0) {
                                    isReceivingLiveFrames = true;
                                    Image frame = new Image(new ByteArrayInputStream(frameBytes));

                                    // Compute instantaneous FPS once per second and push HUD label update
                                    int count = frameCounter.incrementAndGet();
                                    long now = System.currentTimeMillis();
                                    long elapsed = now - lastFpsCalcTime.get();
                                    if (elapsed >= 1000) {
                                        currentFps = (count * 1000.0) / elapsed;
                                        frameCounter.set(0);
                                        lastFpsCalcTime.set(now);
                                        if (isRunning && !isDisposed.get()) {
                                            Platform.runLater(() -> {
                                                if (!isRunning || isDisposed.get()) return;
                                                telemetryOverlayLabel.setText(String.format("JBambuAPI TLS @ %.1f FPS", currentFps));
                                            });
                                        }
                                    }

                                    // Marshal canvas drawing onto the JavaFX Application Thread
                                    if (isRunning && !isDisposed.get()) {
                                        Platform.runLater(() -> {
                                            if (!isRunning || isDisposed.get()) return;
                                            latestFrameImage = frame;
                                            renderLiveFrame(frame);
                                        });
                                    }
                                }
                            }
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            break;
                        } catch (Exception e) {
                            logger.warn("[BambuCameraWindowView] JBambuAPI camera stream disconnected or unavailable for {}: {}", ip, e.getMessage());
                        } finally {
                            isReceivingLiveFrames = false;
                            if (isRunning && !isDisposed.get()) {
                                Platform.runLater(this::setStandbyStatus);
                            }
                            // Close TLS camera asynchronously so socket teardown cannot stall stream cleanup
                            if (camera != null) {
                                final TlsCamera c = camera;
                                Thread.ofVirtual().name("bambu-cam-close-finally").start(() -> {
                                    try {
                                        c.close();
                                    } catch (Throwable ignored) {}
                                });
                            }
                            if (activeCamera == camera) {
                                activeCamera = null;
                            }
                        }

                        // Back off briefly before attempting to reconnect after a stream drop
                        if (isRunning && !isDisposed.get() && !Thread.currentThread().isInterrupted()) {
                            try {
                                Thread.sleep(3000);
                            } catch (InterruptedException ie) {
                                Thread.currentThread().interrupt();
                                break;
                            }
                        }
                    }
                });
    }

    /**
     * Resets the top HUD overlay badges to the standby state on the JavaFX Application Thread.
     */
    private void setStandbyStatus() {
        if (!isRunning || isDisposed.get()) return;
        statusOverlayLabel.setText("⚪ STANDBY");
        statusOverlayLabel.setStyle("-fx-background-color: rgba(100, 116, 139, 0.85); -fx-text-fill: white; -fx-font-size: 10px; -fx-font-weight: bold; -fx-padding: 3 8; -fx-background-radius: 4;");
        telemetryOverlayLabel.setText("JBambuAPI TLS @ 30 FPS");
    }

    /**
     * Interrupts the active camera stream thread and asynchronously closes any open TLS camera socket.
     */
    private void stopCameraStream() {
        if (cameraStreamThread != null) {
            cameraStreamThread.interrupt();
            cameraStreamThread = null;
        }
        final TlsCamera cam = activeCamera;
        activeCamera = null;
        if (cam != null) {
            Thread.ofVirtual().name("bambu-cam-close-" + ip.replace(".", "_")).start(() -> {
                try {
                    cam.close();
                } catch (Throwable ignored) {}
            });
        }
        isReceivingLiveFrames = false;
    }

    /**
     * Stops any existing camera stream and starts a fresh connection attempt unless already disposed.
     */
    private void restartCameraStream() {
        if (isDisposed.get()) return;
        stopCameraStream();
        startCameraStream();
    }

    /**
     * Renders a decoded JPEG camera frame onto {@link #streamCanvas} along with a center crosshair
     * reticle and live timestamp overlay. Must be called on the JavaFX Application Thread.
     *
     * @param frame decoded JavaFX image frame from the TLS camera stream
     */
    private void renderLiveFrame(Image frame) {
        if (frame == null || frame.isError() || streamCanvas == null) return;
        GraphicsContext gc = streamCanvas.getGraphicsContext2D();
        double w = streamCanvas.getWidth();
        double h = streamCanvas.getHeight();

        // 1. Draw camera JPEG image
        gc.drawImage(frame, 0, 0, w, h);

        // 2. Crosshair targeting reticle in center
        gc.setStroke(Color.web("#38bdf8", 0.4));
        gc.setLineWidth(1.0);
        gc.strokeLine(w * 0.50 - 15, h * 0.50, w * 0.50 + 15, h * 0.50);
        gc.strokeLine(w * 0.50, h * 0.50 - 15, w * 0.50, h * 0.50 + 15);

        // 3. Live Timestamp overlay
        String timeStr = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SS").format(new Date());
        gc.setFill(Color.web("#cbd5e1"));
        gc.fillText("CAM-01 | JBambuAPI TLS | " + timeStr, 15, h - 35);
    }

    /**
     * Captures the current contents of {@link #streamCanvas} and writes it as a timestamped PNG
     * inside the application snapshots directory.
     */
    private void handleCaptureSnapshot() {
        try {
            File snapshotDir = new File(System.getProperty("user.home"), ".nadia/session/snapshots");
            String timestamp = new SimpleDateFormat("yyyyMMdd_HHmmss").format(new Date());
            File snapshotFile = new File(snapshotDir, "bambu_" + ip.replace(".", "_") + "_" + timestamp + ".png");

            // Convert JavaFX WritableImage pixels into an ARGB BufferedImage for ImageIO PNG export
            WritableImage image = streamCanvas.snapshot(null, null);
            int width = (int) image.getWidth();
            int height = (int) image.getHeight();
            BufferedImage bImage = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            PixelReader pixelReader = image.getPixelReader();
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    bImage.setRGB(x, y, pixelReader.getArgb(x, y));
                }
            }
            ImageIO.write(bImage, "png", snapshotFile);

            showNotification("📸 Snapshot saved: " + snapshotFile.getName());
            logger.info("[BambuCameraWindowView] Snapshot captured and saved to: {}", snapshotFile.getAbsolutePath());
        } catch (Exception ex) {
            logger.error("[BambuCameraWindowView] Failed to save camera snapshot", ex);
            showNotification("❌ Failed to save snapshot: " + ex.getMessage());
        }
    }

    /**
     * Displays a transient centered notification pill over the viewport and hides it after 3 seconds.
     *
     * @param text notification message to display
     */
    private void showNotification(String text) {
        notificationLabel.setText(text);
        notificationLabel.setVisible(true);
        Thread.ofVirtual().start(() -> {
            try {
                Thread.sleep(3000);
                Platform.runLater(() -> notificationLabel.setVisible(false));
            } catch (InterruptedException ignored) {}
        });
    }

    /**
     * Starts the JavaFX {@link AnimationTimer} that renders a simulated 3D chamber preview at ~30 FPS
     * whenever live TLS frames are unavailable.
     */
    private void startFallbackRenderer() {
        if (fallbackRenderLoop != null) {
            fallbackRenderLoop.stop();
        }

        GraphicsContext gc = streamCanvas.getGraphicsContext2D();

        fallbackRenderLoop = new AnimationTimer() {
            /** Nanosecond timestamp of the previous rendered fallback frame. */
            private long lastUpdate = 0;
            /** Phase angle (radians) animating the simulated toolhead sweep. */
            private double sweepAngle = 0;

            /**
             * Invoked on each JavaFX pulse to draw the simulated chamber view when live frames are absent.
             *
             * @param now current frame timestamp in nanoseconds
             */
            @Override
            public void handle(long now) {
                if (!isRunning) return;
                // If live frames are actively arriving, do not overwrite with fallback simulation
                if (isReceivingLiveFrames && latestFrameImage != null) {
                    return;
                }

                // Throttle fallback redraws to ~30 FPS (33.3 ms per frame)
                if (now - lastUpdate < 33_333_333) { // ~30 FPS
                    return;
                }
                lastUpdate = now;
                sweepAngle += 0.05;

                drawSimulatedChamber(gc, sweepAngle);
            }
        };
        fallbackRenderLoop.start();
    }

    /**
     * Draws a stylized animated 3D printer chamber onto the canvas using current progress,
     * active filament color, and chamber light state when the live camera feed is on standby.
     *
     * @param gc canvas graphics context
     * @param angle animation phase angle in radians controlling toolhead horizontal oscillation
     */
    private void drawSimulatedChamber(GraphicsContext gc, double angle) {
        double w = streamCanvas.getWidth();
        double h = streamCanvas.getHeight();

        // 1. Background chamber view
        LinearGradient bgGradient = new LinearGradient(
                0, 0, 0, h, false, CycleMethod.NO_CYCLE,
                new Stop(0.0, chamberLightOn ? Color.web("#1e293b") : Color.web("#0f172a")),
                new Stop(0.7, chamberLightOn ? Color.web("#0f172a") : Color.web("#020617")),
                new Stop(1.0, Color.web("#020617"))
        );
        gc.setFill(bgGradient);
        gc.fillRect(0, 0, w, h);

        // 2. Build Plate Grid (Perspective lines)
        gc.setStroke(Color.web(chamberLightOn ? "#334155" : "#1e293b"));
        gc.setLineWidth(1.0);

        double gridBottomY = h * 0.85;
        double gridTopY = h * 0.50;

        for (int i = 0; i <= 6; i++) {
            double y = gridTopY + (i / 6.0) * (gridBottomY - gridTopY);
            double inset = (1.0 - (i / 6.0)) * 60;
            gc.strokeLine(w * 0.15 + inset, y, w * 0.85 - inset, y);
        }

        for (int i = 0; i <= 8; i++) {
            double bottomX = w * 0.15 + (i / 8.0) * (w * 0.70);
            double topX = w * 0.25 + (i / 8.0) * (w * 0.50);
            gc.strokeLine(topX, gridTopY, bottomX, gridBottomY);
        }

        // 3. 3D Model on build plate
        double progress = 0.0;
        if (currentStats.get("progress") instanceof Number p) {
            progress = p.doubleValue();
        }
        double modelHeight = Math.max(10, (progress / 100.0) * 120);
        double modelBaseY = gridBottomY - 30;
        double modelTopY = modelBaseY - modelHeight;

        String filamentHex = getActiveFilamentColor();
        Color filamentColor;
        try {
            filamentColor = Color.web(filamentHex);
        } catch (Exception e) {
            filamentColor = Color.web("#00AE42");
        }

        gc.setFill(filamentColor);
        gc.fillRoundRect(w * 0.42, modelTopY, w * 0.16, modelHeight, 6, 6);
        gc.setStroke(filamentColor.brighter());
        gc.strokeRoundRect(w * 0.42, modelTopY, w * 0.16, modelHeight, 6, 6);

        // Layer scan lines
        gc.setStroke(filamentColor.darker());
        for (double ly = modelBaseY; ly >= modelTopY; ly -= 6) {
            gc.strokeLine(w * 0.42, ly, w * 0.58, ly);
        }

        // 4. Hotend Toolhead & Glowing Nozzle Tip
        double nozzleX = w * 0.50 + Math.sin(angle) * (w * 0.06);
        double nozzleY = modelTopY - 2;

        gc.setFill(Color.web("#475569"));
        gc.fillRoundRect(nozzleX - 25, nozzleY - 35, 50, 25, 4, 4);

        gc.setStroke(Color.web("#64748b"));
        gc.setLineWidth(3.0);
        gc.strokeLine(0, nozzleY - 22, w, nozzleY - 22);
        gc.strokeLine(0, nozzleY - 30, w, nozzleY - 30);

        gc.setFill(Color.web("#f59e0b"));
        gc.fillPolygon(
                new double[]{nozzleX - 6, nozzleX + 6, nozzleX},
                new double[]{nozzleY - 10, nozzleY - 10, nozzleY},
                3
        );

        if (progress > 0 && progress < 100) {
            gc.setFill(Color.web("#ef4444", 0.8));
            gc.fillOval(nozzleX - 3, nozzleY - 1, 6, 6);
        }

        // 5. Crosshair targeting reticle in center
        gc.setStroke(Color.web("#38bdf8", 0.25));
        gc.setLineWidth(1.0);
        gc.strokeLine(w * 0.50 - 15, h * 0.50, w * 0.50 + 15, h * 0.50);
        gc.strokeLine(w * 0.50, h * 0.50 - 15, w * 0.50, h * 0.50 + 15);

        // 6. Live Timestamp overlay
        String timeStr = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SS").format(new Date());
        gc.setFill(Color.web("#94a3b8"));
        gc.fillText("CAM-01 (STANDBY) | " + timeStr, 15, h - 35);
    }

    /**
     * Starts a virtual thread that polls printer telemetry every 5 seconds while the view is active.
     */
    private void startTelemetryPoller() {
        if (isDisposed.get()) return;
        telemetryThread = Thread.ofVirtual()
                .name("bambu-cam-telemetry-" + ip.replace(".", "_"))
                .start(() -> {
                    while (isRunning && !isDisposed.get() && !Thread.currentThread().isInterrupted()) {
                        try {
                            refreshTelemetry();
                            Thread.sleep(5000); // refresh every 5s while camera view is open
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            break;
                        } catch (Exception e) {
                            logger.error("[BambuCameraWindowView] Error polling camera telemetry", e);
                        }
                    }
                });
    }

    /**
     * Queries current printer stats from {@link #bambuService} and dispatches a HUD update
     * onto the JavaFX Application Thread if the view has not been disposed.
     */
    private void refreshTelemetry() {
        if (bambuService == null || !isRunning || isDisposed.get()) return;
        try {
            Map<String, Object> stats = bambuService.getPrinterStats(ip);
            if (isRunning && !isDisposed.get()) {
                Platform.runLater(() -> {
                    if (!isRunning || isDisposed.get()) return;
                    this.currentStats = stats;
                    applyTelemetryHUD(stats);
                });
            }
        } catch (Exception e) {
            logger.error("[BambuCameraWindowView] Failed to retrieve stats", e);
        }
    }

    /**
     * Updates the bottom HUD telemetry labels from the latest printer stats map.
     *
     * @param stats key-value telemetry map from {@link BambuService#getPrinterStats(String)}
     */
    private void applyTelemetryHUD(Map<String, Object> stats) {
        if (stats == null) return;

        double progress = stats.get("progress") instanceof Number p ? p.doubleValue() : 0.0;
        int layerNum = stats.get("layer_num") instanceof Number l ? l.intValue() : 0;
        int totalLayers = stats.get("total_layer_num") instanceof Number tl ? tl.intValue() : 0;
        String state = stats.get("current_state") != null ? String.valueOf(stats.get("current_state")) : "Printing";

        hudBottomLeft.setText(String.format("State: %s | Layer: %d/%d (%.1f%%)", state, layerNum, totalLayers, progress));

        double nozzle = stats.get("nozzle_temp") instanceof Number n ? n.doubleValue() : 0.0;
        double bed = stats.get("bed_temp") instanceof Number b ? b.doubleValue() : 0.0;
        double chamber = stats.get("chamber_temp") instanceof Number c ? c.doubleValue() : 0.0;

        hudBottomRight.setText(String.format("🔥 %.0f°C | 🛏️ %.0f°C | 🌡️ %.0f°C", nozzle, bed, chamber));
    }

    /**
     * Extracts the hex color of the currently active AMS filament tray, defaulting to Bambu green.
     *
     * @return normalized {@code #RRGGBB} or {@code #RGB} CSS hex color string
     */
    private String getActiveFilamentColor() {
        if (currentStats != null && currentStats.get("ams_trays") instanceof java.util.List<?> trays) {
            for (Object item : trays) {
                if (item instanceof Map<?, ?> trayMap && Boolean.TRUE.equals(trayMap.get("active"))) {
                    String raw = trayMap.get("color") != null ? String.valueOf(trayMap.get("color"))
                            : (trayMap.get("tray_color") != null ? String.valueOf(trayMap.get("tray_color")) : "#00AE42");
                    return normalizeHexColor(raw);
                }
            }
        }
        return "#00AE42";
    }

    /**
     * Normalizes raw filament color strings (including {@code 0x} prefixes and 8-digit RGBA values)
     * into a valid CSS hex color, falling back to {@code "#00AE42"} if invalid.
     *
     * @param raw raw color string from printer telemetry
     * @return sanitized {@code #RRGGBB} or {@code #RGB} hex color string
     */
    private String normalizeHexColor(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return "#00AE42";
        }
        String cleaned = raw.trim();
        if (cleaned.startsWith("#")) {
            cleaned = cleaned.substring(1);
        } else if (cleaned.startsWith("0x") || cleaned.startsWith("0X")) {
            cleaned = cleaned.substring(2);
        }
        // Strip trailing alpha channel byte when Bambu telemetry supplies RRGGBBAA
        if (cleaned.length() == 8) {
            cleaned = cleaned.substring(0, 6);
        }
        if (cleaned.matches("^[0-9a-fA-F]{6}$") || cleaned.matches("^[0-9a-fA-F]{3}$")) {
            return "#" + cleaned;
        }
        return "#00AE42";
    }

    /**
     * Disposes active camera stream threads, closes TLS connections, and cancels telemetry pollers.
     */
    public void dispose() {
        // Ensure cleanup runs at most once even if triggered by both scene detach and explicit close
        if (!isDisposed.compareAndSet(false, true)) {
            return;
        }
        isRunning = false;
        isReceivingLiveFrames = false;

        if (fallbackRenderLoop != null) {
            fallbackRenderLoop.stop();
            fallbackRenderLoop = null;
        }
        if (telemetryThread != null) {
            telemetryThread.interrupt();
            telemetryThread = null;
        }
        if (cameraStreamThread != null) {
            cameraStreamThread.interrupt();
            cameraStreamThread = null;
        }

        // Close TLS socket asynchronously to avoid blocking the JavaFX Application Thread
        final TlsCamera cam = activeCamera;
        activeCamera = null;
        if (cam != null) {
            Thread.ofVirtual().name("bambu-cam-close-" + ip.replace(".", "_")).start(() -> {
                try {
                    cam.close();
                } catch (Throwable ignored) {}
            });
        }
    }
}
