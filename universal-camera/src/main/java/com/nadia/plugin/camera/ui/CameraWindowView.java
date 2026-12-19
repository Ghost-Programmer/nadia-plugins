package com.nadia.plugin.camera.ui;

import com.nadia.plugin.camera.CameraEvent;
import com.nadia.plugin.camera.model.*;
import com.nadia.plugin.camera.service.CameraService;
import com.nadia.plugin.camera.service.EmeetPixyService;

import javafx.animation.AnimationTimer;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.*;
import javafx.scene.effect.ColorAdjust;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.util.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Modern dark-themed JavaFX desktop window and real-time camera monitor view.
 * <p>
 * Features interactive camera selection, live video rendering with aspect-ratio preservation,
 * HUD telemetry overlays (FPS, resolution, timestamp, recording indicator), photo snapshot capture,
 * video recording controls, image adjustment sliders (brightness, contrast, digital zoom, mirror),
 * Bambu 3D printer chamber light toggling, EMEET Pixy AI person-tracking &amp; PTZ controls,
 * and a remote IP camera manual registration dialog.
 * </p>
 * <p>
 * Lifecycle &amp; Threading: Rendering runs via an {@link AnimationTimer} on the JavaFX Application Thread,
 * automatically pausing when detached from a {@link Scene} and resuming on re-attachment until
 * {@link #dispose()} is called. Incoming frames arrive on camera capture threads and update
 * {@code volatile} snapshot fields read by the render loop.
 * </p>
 */
public class CameraWindowView extends VBox {

    /** SLF4J logger for camera UI events, frame decoding warnings, and capture actions. */
    private static final Logger logger = LoggerFactory.getLogger(CameraWindowView.class);

    /** Backend service managing camera discovery, connections, frames, and recordings. */
    private final CameraService cameraService;
    /** Parent workspace canvas used to open captured photos in an image viewer. */
        /** Observable backing list of discovered and registered cameras for the selector combo box. */
    private final ObservableList<CameraDevice> cameraList = FXCollections.observableArrayList();
    /** Dropdown selector for choosing the active camera device. */
    private final ComboBox<CameraDevice> cameraSelector = new ComboBox<>(cameraList);

    /** Button toggling connection/disconnection for the currently selected camera. */
    private final Button connectToggleBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.connect", "▶ Connect"));
    /** Shutter button capturing a still photo snapshot from the active camera. */
    private final Button photoBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.photo", "📸 Photo"));
    /** Toggle button starting or stopping video recording on the active camera. */
    private final Button recordBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.record", "⏺ Record"));
    /** Button opening the modal dialog to manually register a remote RTSP/HTTP/ONVIF camera. */
    private final Button addRemoteBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.add_ip", "+ Add IP"));
    /** Button triggering asynchronous camera discovery across local and network sources. */
    private final Button scanBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.rescan", "🔄 Rescan"));
    /** Button toggling visibility of the optics and image-adjustment drawer. */
    private final Button controlsToggleBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.controls", "⚙ Controls"));
    /** Contextual button toggling the chamber light on Bambu 3D printer cameras. */
    private final Button bambuLightBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.light", "💡 Light"));
    /** Tracks the locally toggled Bambu chamber light state for button labeling. */
    private boolean bambuLightOn = true;
    /** Optional service providing EMEET Pixy AI person tracking, PTZ gimbal, and audio controls. */
    private final EmeetPixyService emeetPixyService;
    /** Contextual button toggling the EMEET Pixy AI &amp; PTZ drawer when a Pixy camera is selected. */
    private final Button pixyToggleBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.pixy_ptz", "🎯 Pixy PTZ"));
    /** Overlay drawer housing EMEET Pixy occupancy, tracking mode, D-pad PTZ, and audio controls. */
    private final VBox pixyDrawer = new VBox(8);
    /** Badge displaying the current room occupancy count reported by EMEET Pixy detection. */
    private final Label occupancyBadge = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.occupancy_0", "👥 Occupancy: 0"));
    /** Selector for the EMEET Pixy AI subject-tracking mode. */
    private final ComboBox<EmeetPixyTrackingMode> trackingModeSelector = new ComboBox<>(FXCollections.observableArrayList(EmeetPixyTrackingMode.values()));
    /** Selector for the EMEET Pixy microphone noise-cancellation profile. */
    private final ComboBox<EmeetPixyAudioMode> audioModeSelector = new ComboBox<>(FXCollections.observableArrayList(EmeetPixyAudioMode.values()));
    /** Checkbox enabling/disabling person-tracking bounding-box HUD overlays on the video feed. */
    private final CheckBox personTrackingHudCheckBox = new CheckBox(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.person_hud", "Person HUD"));

    /** Circular LED indicator colored by the selected camera's connection/recording state. */
    private final Label statusLedLabel = new Label("●");
    /** Status text readout accompanying {@link #statusLedLabel}. */
    private final Label statusTextLabel = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.disconnected", "Disconnected"));
    /** Elapsed recording duration badge updated periodically while recording. */
    private final Label recordingTimerLabel = new Label("");

    /** Layered viewport container stacking the video canvas, shutter flash, and control drawers. */
    private final StackPane viewportStack = new StackPane();
    /** Resizable JavaFX canvas onto which video frames and HUD overlays are painted. */
    private final ResizableCanvas videoCanvas = new ResizableCanvas();
    /** White overlay region briefly animated to simulate a camera shutter flash on photo capture. */
    private final Region flashOverlay = new Region();

    /** Overlay drawer containing brightness, contrast, zoom, mirror, and grid controls. */
    private final VBox controlsDrawer = new VBox(10);
    /** Slider adjusting rendered brightness offset in the range {@code [-50, 50]}. */
    private final Slider brightnessSlider = new Slider(-50, 50, 0);
    /** Slider adjusting rendered contrast multiplier in the range {@code [0.5, 2.0]}. */
    private final Slider contrastSlider = new Slider(0.5, 2.0, 1.0);
    /** Slider adjusting center-crop digital zoom factor in the range {@code [1.0, 4.0]}. */
    private final Slider zoomSlider = new Slider(1.0, 4.0, 1.0);
    /** Checkbox toggling horizontal mirror flip on the rendered video stream. */
    private final CheckBox mirrorCheckBox = new CheckBox(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.mirror_flip_horizontal", "Mirror / Flip Horizontal"));
    /** Checkbox toggling a 3x3 rule-of-thirds composition grid over the video frame. */
    private final CheckBox gridCheckBox = new CheckBox(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.show_3x3_composition_grid", "Show 3x3 Composition Grid"));

    /** Horizontal thumbnail strip displaying recent photo captures. */
    private final HBox galleryStrip = new HBox(8);
    /** Scroll container wrapping {@link #galleryStrip} along the bottom of the view. */
    private final ScrollPane galleryScroll = new ScrollPane(galleryStrip);

    /** Most recently decoded video frame image published from the frame listener thread. */
    private volatile Image currentFrameImage = null;
    /** Currently bound camera device whose frames and status are displayed. */
    private volatile CameraDevice activeDevice = null;
    /** Latest measured frame rate (FPS) from the active device. */
    private volatile double latestFps = 0.0;
    /** Width in pixels of the latest decoded camera frame. */
    private volatile int latestWidth = 0;
    /** Height in pixels of the latest decoded camera frame. */
    private volatile int latestHeight = 0;
    /** Capture timestamp (epoch milliseconds) of the latest decoded camera frame. */
    private volatile long latestTimestamp = 0;
    /** Monotonic frame sequence number of the latest decoded camera frame. */
    private volatile long latestFrameIndex = 0;

    /** JavaFX {@link AnimationTimer} driving continuous frame and HUD repainting at display refresh rate. */
    private AnimationTimer renderTimer;
    /** Periodic JavaFX {@link Timeline} refreshing {@link #recordingTimerLabel} every 500 ms during capture. */
    private Timeline recordingTimeline;

    /** Frame callback registered with {@link CameraService} for the active device. */
    private final Consumer<CameraFrame> frameListener = this::onNewFrame;
    /** Service-level event callback listening for camera status and discovery updates. */
    private final Consumer<CameraEvent> cameraEventListener = this::handleCameraEvent;
    /** Idempotent disposal flag preventing listener/timer reactivation after {@link #dispose()}. */
    private final AtomicBoolean disposed = new AtomicBoolean(false);
    /** Tracks whether {@link #cameraEventListener} is currently registered on {@link #cameraService}. */
    private boolean listenersAttached = false;
    /** Ensures initial startup auto-connect runs at most once for non-printer cameras. */
    private boolean hasAutoConnected = false;

    /**
     * Resizable {@link Canvas} subclass that reports unbounded max size and tiny minimum size
     * so parent containers (such as {@link StackPane}) can freely resize it without circular layout binding loops.
     */
    public static class ResizableCanvas extends Canvas {
        /**
         * Constructs a new resizable canvas with default 800x450 initial dimensions.
         */
        public ResizableCanvas() {
            super(800, 450);
        }

        /**
         * Marks this canvas as resizable so JavaFX layout panes manage its dimensions.
         *
         * @return {@code true} always
         */
        @Override
        public boolean isResizable() {
            return true;
        }

        /**
         * Returns the preferred width for layout sizing.
         *
         * @param height layout height constraint (unused)
         * @return preferred width in pixels ({@code 800})
         */
        @Override
        public double prefWidth(double height) {
            return 800;
        }

        /**
         * Returns the preferred height for layout sizing.
         *
         * @param width layout width constraint (unused)
         * @return preferred height in pixels ({@code 450})
         */
        @Override
        public double prefHeight(double width) {
            return 450;
        }

        /**
         * Returns a 1-pixel minimum width so the viewport can shrink arbitrarily.
         *
         * @param height layout height constraint (unused)
         * @return minimum width in pixels ({@code 1})
         */
        @Override
        public double minWidth(double height) {
            return 1;
        }

        /**
         * Returns a 1-pixel minimum height so the viewport can shrink arbitrarily.
         *
         * @param width layout width constraint (unused)
         * @return minimum height in pixels ({@code 1})
         */
        @Override
        public double minHeight(double width) {
            return 1;
        }

        /**
         * Returns {@link Double#MAX_VALUE} so the canvas can expand to fill available viewport width.
         *
         * @param height layout height constraint (unused)
         * @return {@link Double#MAX_VALUE}
         */
        @Override
        public double maxWidth(double height) {
            return Double.MAX_VALUE;
        }

        /**
         * Returns {@link Double#MAX_VALUE} so the canvas can expand to fill available viewport height.
         *
         * @param width layout width constraint (unused)
         * @return {@link Double#MAX_VALUE}
         */
        @Override
        public double maxHeight(double width) {
            return Double.MAX_VALUE;
        }

        /**
         * Updates the underlying canvas dimensions when given positive bounds.
         *
         * @param width  new canvas width in pixels
         * @param height new canvas height in pixels
         */
        @Override
        public void resize(double width, double height) {
            if (width > 0 && height > 0) {
                super.setWidth(width);
                super.setHeight(height);
            }
        }
    }

    /**
     * Constructs a new {@code CameraWindowView} with basic camera service.
     *
     * @param cameraService the backend camera service
     * @param canvas        the parent workspace canvas
     */
    public CameraWindowView(CameraService cameraService) {
        this(cameraService, (EmeetPixyService) null);
    }

    /**
     * Constructs a new {@code CameraWindowView} with EMEET Pixy AI tracking and PTZ support.
     *
     * @param cameraService    the backend camera service
     * @param emeetPixyService the EMEET Pixy AI camera hardware service
     * @param canvas           the parent workspace canvas
     */
    public CameraWindowView(CameraService cameraService, EmeetPixyService emeetPixyService) {
        this.cameraService = cameraService;
        this.emeetPixyService = emeetPixyService;
                setPadding(new Insets(12));
        setSpacing(10);
        setAlignment(Pos.TOP_CENTER);
        getStyleClass().add("camera-window-view");
        setStyle("-fx-background-color: #0b0f19;");

        buildUI();
        initRenderLoop();
        refreshCameraList();

        attachListeners();

        // Pause rendering when detached from scene (tab close/undock) and resume when re-attached
        sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene == null) {
                pauseRendering();
            } else if (!disposed.get()) {
                resumeRendering();
            }
        });
    }

    /**
     * Builds the full JavaFX layout hierarchy consisting of the top control toolbar,
     * the stacked video viewport with floating drawers, and the bottom captures gallery strip.
     */
    private void buildUI() {
        // 1. Top Control Bar
        HBox topBar = new HBox(10);
        topBar.setAlignment(Pos.CENTER_LEFT);
        topBar.setPadding(new Insets(6, 10, 6, 10));
        topBar.setStyle("-fx-background-color: #131b2e; -fx-background-radius: 8; -fx-border-color: #1e293b; -fx-border-radius: 8;");

        Label titleIcon = new Label("📹");
        titleIcon.setStyle("-fx-font-size: 16px;");

        // Camera Dropdown
        cameraSelector.setPrefWidth(260);
        cameraSelector.setStyle("-fx-background-color: #1e293b; -fx-text-fill: #f8fafc; -fx-background-radius: 6;");
        cameraSelector.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(CameraDevice item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                } else {
                    String typeEmoji = switch (item.getType()) {
                        case LOCAL_USB, LOCAL_INTEGRATED -> "📷";
                        case ONVIF -> "🌐";
                        case IP_CAMERA_RTSP -> "📡";
                        case IP_CAMERA_SNAPSHOT_HTTP -> "🖼";
                        case BAMBU_3D_PRINTER -> "🖨";
                        default -> "📹";
                    };
                    setText(typeEmoji + " " + item.getName());
                }
            }
        });
        cameraSelector.setButtonCell(new ListCell<>() {
            @Override
            protected void updateItem(CameraDevice item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText("Select Camera...");
                } else {
                    String prefix = item.getType() == CameraType.BAMBU_3D_PRINTER ? "🖨 " : "";
                    setText(prefix + item.getName());
                }
            }
        });
        cameraSelector.setOnAction(e -> handleCameraSelectionChanged());

        // Buttons
        styleButton(connectToggleBtn, "#2563eb", "#1d4ed8");
        connectToggleBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.tooltip.connect_or_disconnect_the_selected_camera", "Connect or disconnect the selected camera")));
        connectToggleBtn.setOnAction(e -> handleToggleConnect());

        styleButton(photoBtn, "#059669", "#047857");
        photoBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.tooltip.capture_a_photo_snapshot_from_the", "Capture a photo snapshot from the active camera")));
        photoBtn.setOnAction(e -> handleTakePhoto());

        styleButton(recordBtn, "#dc2626", "#b91c1c");
        recordBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.tooltip.start_or_stop_video_recording_on", "Start or stop video recording on the active camera")));
        recordBtn.setOnAction(e -> handleToggleRecord());

        styleButton(addRemoteBtn, "#475569", "#334155");
        addRemoteBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.tooltip.register_a_remote_rtsp_mjpeg_http", "Register a remote RTSP, MJPEG, HTTP, or ONVIF IP camera")));
        addRemoteBtn.setOnAction(e -> showAddRemoteCameraDialog());

        styleButton(scanBtn, "#475569", "#334155");
        scanBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.tooltip.rescan_for_local_and_network_cameras", "Rescan for local and network cameras")));
        scanBtn.setOnAction(e -> handleRescan());

        styleButton(pixyToggleBtn, "#7c3aed", "#6d28d9");
        pixyToggleBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.tooltip.show_or_hide_emeet_pixy_ai", "Show or hide EMEET Pixy AI tracking and PTZ controls")));
        pixyToggleBtn.setOnAction(e -> pixyDrawer.setVisible(!pixyDrawer.isVisible()));

        styleButton(bambuLightBtn, "#ca8a04", "#a16207");
        bambuLightBtn.setVisible(false);
        bambuLightBtn.setManaged(false);
        bambuLightBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.tooltip.toggle_the_bambu_3d_printer_chamber", "Toggle the Bambu 3D printer chamber light")));
        bambuLightBtn.setOnAction(e -> handleToggleBambuChamberLight());

        styleButton(controlsToggleBtn, "#334155", "#1e293b");
        controlsToggleBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.tooltip.show_or_hide_video_and_optics", "Show or hide video and optics adjustment controls")));
        controlsToggleBtn.setOnAction(e -> controlsDrawer.setVisible(!controlsDrawer.isVisible()));

        // Status Indicators
        HBox statusBox = new HBox(6);
        statusBox.setAlignment(Pos.CENTER_RIGHT);
        statusLedLabel.setStyle("-fx-text-fill: #64748b; -fx-font-size: 14px;");
        statusTextLabel.setStyle("-fx-text-fill: #94a3b8; -fx-font-size: 11px; -fx-font-weight: bold;");
        recordingTimerLabel.setStyle("-fx-text-fill: #ef4444; -fx-font-size: 11px; -fx-font-weight: bold;");
        statusBox.getChildren().addAll(statusLedLabel, statusTextLabel, recordingTimerLabel);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        topBar.getChildren().addAll(
                titleIcon,
                cameraSelector,
                connectToggleBtn,
                photoBtn,
                recordBtn,
                addRemoteBtn,
                scanBtn,
                bambuLightBtn,
                pixyToggleBtn,
                controlsToggleBtn,
                spacer,
                statusBox
        );

        // 2. Viewport Stack (Canvas + HUD + Controls Drawer + Pixy Drawer)
        viewportStack.setAlignment(Pos.CENTER);
        viewportStack.setStyle("-fx-background-color: #020617; -fx-background-radius: 8; -fx-border-color: #1e293b; -fx-border-radius: 8;");
        VBox.setVgrow(viewportStack, Priority.ALWAYS);

        // Synchronize canvas size dynamically with viewport
        viewportStack.widthProperty().addListener((obs, oldW, newW) -> {
            if (newW.doubleValue() > 0) {
                videoCanvas.setWidth(newW.doubleValue());
                renderVideoFrame();
            }
        });
        viewportStack.heightProperty().addListener((obs, oldH, newH) -> {
            if (newH.doubleValue() > 0) {
                videoCanvas.setHeight(newH.doubleValue());
                renderVideoFrame();
            }
        });

        // Flash overlay for photo capture
        flashOverlay.setStyle("-fx-background-color: white;");
        flashOverlay.setOpacity(0.0);
        flashOverlay.setMouseTransparent(true);

        // Controls Drawer & Pixy Drawer
        buildControlsDrawer();
        buildPixyDrawer();

        viewportStack.getChildren().addAll(videoCanvas, flashOverlay, controlsDrawer, pixyDrawer);

        // 3. Captures Gallery Bottom Strip
        galleryScroll.setFitToHeight(true);
        galleryScroll.setPrefHeight(90);
        galleryScroll.setMaxHeight(90);
        galleryScroll.setStyle("-fx-background: #0f172a; -fx-border-color: #1e293b; -fx-border-radius: 6;");
        galleryStrip.setAlignment(Pos.CENTER_LEFT);
        galleryStrip.setPadding(new Insets(6));

        refreshGalleryStrip();

        getChildren().addAll(topBar, viewportStack, galleryScroll);
    }

    /**
     * Builds the floating optics and video adjustment drawer (brightness, contrast,
     * digital zoom, horizontal mirror, 3x3 composition grid, and reset button).
     */
    private void buildControlsDrawer() {
        controlsDrawer.setMaxWidth(280);
        controlsDrawer.setMaxHeight(260);
        controlsDrawer.setPadding(new Insets(14));
        controlsDrawer.setStyle("-fx-background-color: rgba(15, 23, 42, 0.95); -fx-background-radius: 8; -fx-border-color: #38bdf8; -fx-border-radius: 8;");
        controlsDrawer.setVisible(false);
        StackPane.setAlignment(controlsDrawer, Pos.TOP_RIGHT);
        StackPane.setMargin(controlsDrawer, new Insets(15, 12, 12, 12));

        Label drawerTitle = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.video_optics_controls", "🎛 Video & Optics Controls"));
        drawerTitle.setStyle("-fx-font-weight: bold; -fx-text-fill: #f8fafc; -fx-font-size: 12px;");

        Label brightLabel = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.brightness", "Brightness:"));
        brightLabel.setStyle("-fx-text-fill: #94a3b8; -fx-font-size: 11px;");
        brightnessSlider.setShowTickMarks(false);
        brightnessSlider.valueProperty().addListener((obs, o, n) -> renderVideoFrame());

        Label contrastLabel = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.contrast", "Contrast:"));
        contrastLabel.setStyle("-fx-text-fill: #94a3b8; -fx-font-size: 11px;");
        contrastSlider.setShowTickMarks(false);
        contrastSlider.valueProperty().addListener((obs, o, n) -> renderVideoFrame());

        Label zoomLabel = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.digital_zoom_1x_4x", "Digital Zoom (1x - 4x):"));
        zoomLabel.setStyle("-fx-text-fill: #94a3b8; -fx-font-size: 11px;");
        zoomSlider.setShowTickMarks(false);
        zoomSlider.valueProperty().addListener((obs, o, n) -> renderVideoFrame());

        mirrorCheckBox.setStyle("-fx-text-fill: #cbd5e1; -fx-font-size: 11px;");
        mirrorCheckBox.selectedProperty().addListener((obs, o, n) -> renderVideoFrame());

        gridCheckBox.setStyle("-fx-text-fill: #cbd5e1; -fx-font-size: 11px;");
        gridCheckBox.selectedProperty().addListener((obs, o, n) -> renderVideoFrame());

        Button resetControlsBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.reset_optics", "Reset Optics"));
        resetControlsBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.tooltip.reset_brightness_contrast_zoom_mirror_and", "Reset brightness, contrast, zoom, mirror, and grid to defaults")));
        styleButton(resetControlsBtn, "#334155", "#1e293b");
        resetControlsBtn.setMaxWidth(Double.MAX_VALUE);
        resetControlsBtn.setOnAction(e -> {
            brightnessSlider.setValue(0);
            contrastSlider.setValue(1.0);
            zoomSlider.setValue(1.0);
            mirrorCheckBox.setSelected(false);
            gridCheckBox.setSelected(false);
            renderVideoFrame();
        });

        controlsDrawer.getChildren().addAll(
                drawerTitle,
                brightLabel, brightnessSlider,
                contrastLabel, contrastSlider,
                zoomLabel, zoomSlider,
                mirrorCheckBox, gridCheckBox,
                resetControlsBtn
        );
    }

    /**
     * Builds the floating EMEET Pixy AI tracking, gimbal PTZ D-pad, occupancy counter,
     * and microphone noise-profile drawer anchored to the top-left of the viewport.
     */
    private void buildPixyDrawer() {
        pixyDrawer.setMaxWidth(300);
        pixyDrawer.setPadding(new Insets(14));
        pixyDrawer.setStyle("-fx-background-color: rgba(15, 23, 42, 0.95); -fx-background-radius: 8; -fx-border-color: #8b5cf6; -fx-border-radius: 8;");
        pixyDrawer.setVisible(false);
        StackPane.setAlignment(pixyDrawer, Pos.TOP_LEFT);
        StackPane.setMargin(pixyDrawer, new Insets(15, 12, 12, 12));

        Label drawerTitle = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.emeet_pixy_ai_ptz_controls", "🤖 EMEET Pixy AI & PTZ Controls"));
        drawerTitle.setStyle("-fx-font-weight: bold; -fx-text-fill: #f8fafc; -fx-font-size: 13px;");

        // Occupancy & Tracking Mode
        occupancyBadge.setStyle("-fx-background-color: #064e3b; -fx-text-fill: #34d399; -fx-font-weight: bold; -fx-font-size: 11px; -fx-padding: 4 8; -fx-background-radius: 6;");

        Label trackModeLabel = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.tracking_mode", "Tracking Mode:"));
        trackModeLabel.setStyle("-fx-text-fill: #94a3b8; -fx-font-size: 11px;");
        trackingModeSelector.setValue(EmeetPixyTrackingMode.OFF);
        trackingModeSelector.setStyle("-fx-background-color: #1e293b; -fx-text-fill: white; -fx-background-radius: 6;");
        trackingModeSelector.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(EmeetPixyTrackingMode item, boolean empty) {
                super.updateItem(item, empty);
                setText((empty || item == null) ? null : item.getDescription());
            }
        });
        trackingModeSelector.setButtonCell(new ListCell<>() {
            @Override
            protected void updateItem(EmeetPixyTrackingMode item, boolean empty) {
                super.updateItem(item, empty);
                setText((empty || item == null) ? "Tracking Mode" : item.getDescription());
            }
        });
        trackingModeSelector.setOnAction(e -> {
            if (emeetPixyService != null && trackingModeSelector.getValue() != null) {
                emeetPixyService.setTrackingMode(trackingModeSelector.getValue());
            }
        });

        personTrackingHudCheckBox.setSelected(false);
        personTrackingHudCheckBox.setStyle("-fx-text-fill: #cbd5e1; -fx-font-size: 11px;");

        // PTZ D-Pad
        Label ptzLabel = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.motorized_gimbal_pan_tilt", "Motorized Gimbal Pan/Tilt:"));
        ptzLabel.setStyle("-fx-text-fill: #94a3b8; -fx-font-size: 11px;");

        GridPane dpad = new GridPane();
        dpad.setAlignment(Pos.CENTER);
        dpad.setHgap(6);
        dpad.setVgap(6);

        Button upBtn = new Button("⬆");
        Button downBtn = new Button("⬇");
        Button leftBtn = new Button("⬅");
        Button rightBtn = new Button("➡");
        Button centerBtn = new Button("⏺");

        styleButton(upBtn, "#4c1d95", "#5b21b6");
        styleButton(downBtn, "#4c1d95", "#5b21b6");
        styleButton(leftBtn, "#4c1d95", "#5b21b6");
        styleButton(rightBtn, "#4c1d95", "#5b21b6");
        styleButton(centerBtn, "#2563eb", "#1d4ed8");

        upBtn.setPrefWidth(44);
        downBtn.setPrefWidth(44);
        leftBtn.setPrefWidth(44);
        rightBtn.setPrefWidth(44);
        centerBtn.setPrefWidth(44);

        upBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.tooltip.tilt_camera_up", "Tilt camera up")));
        upBtn.setOnAction(e -> { if (emeetPixyService != null) emeetPixyService.stepTilt(10.0); });
        downBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.tooltip.tilt_camera_down", "Tilt camera down")));
        downBtn.setOnAction(e -> { if (emeetPixyService != null) emeetPixyService.stepTilt(-10.0); });
        leftBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.tooltip.pan_camera_left", "Pan camera left")));
        leftBtn.setOnAction(e -> { if (emeetPixyService != null) emeetPixyService.stepPan(-10.0); });
        rightBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.tooltip.pan_camera_right", "Pan camera right")));
        rightBtn.setOnAction(e -> { if (emeetPixyService != null) emeetPixyService.stepPan(10.0); });
        centerBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.tooltip.center_camera_gimbal", "Center camera gimbal")));
        centerBtn.setOnAction(e -> { if (emeetPixyService != null) emeetPixyService.centerCamera(); });

        dpad.add(upBtn, 1, 0);
        dpad.add(leftBtn, 0, 1);
        dpad.add(centerBtn, 1, 1);
        dpad.add(rightBtn, 2, 1);
        dpad.add(downBtn, 1, 2);

        // Audio Mode
        Label audioLabel = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.mic_noise_profile", "Mic Noise Profile:"));
        audioLabel.setStyle("-fx-text-fill: #94a3b8; -fx-font-size: 11px;");
        audioModeSelector.setValue(EmeetPixyAudioMode.NOISE_CANCELLATION);
        audioModeSelector.setStyle("-fx-background-color: #1e293b; -fx-text-fill: white; -fx-background-radius: 6;");
        audioModeSelector.setOnAction(e -> {
            if (emeetPixyService != null && audioModeSelector.getValue() != null) {
                emeetPixyService.setAudioMode(audioModeSelector.getValue());
            }
        });

        pixyDrawer.getChildren().addAll(
                drawerTitle,
                occupancyBadge,
                trackModeLabel, trackingModeSelector,
                personTrackingHudCheckBox,
                ptzLabel, dpad,
                audioLabel, audioModeSelector
        );
    }

    /**
     * Renders bounding boxes, corner reticle brackets, centroid crosshairs, and confidence
     * badges for people detected by {@link EmeetPixyService}, and updates the occupancy badge.
     *
     * @param gc      graphics context of the video canvas
     * @param targetX left X coordinate of the letterboxed video frame on the canvas
     * @param targetY top Y coordinate of the letterboxed video frame on the canvas
     * @param targetW rendered width of the video frame in pixels
     * @param targetH rendered height of the video frame in pixels
     */
    private void renderPersonTrackingOverlays(GraphicsContext gc, double targetX, double targetY, double targetW, double targetH) {
        if (emeetPixyService == null || !EmeetPixyService.isPixyDevice(activeDevice)) return;
        List<PersonDetection> people = emeetPixyService.getDetectedPeople();
        if (people == null || people.isEmpty()) {
            Platform.runLater(() -> occupancyBadge.setText("👥 Room Occupancy: 0"));
            return;
        }

        Platform.runLater(() -> occupancyBadge.setText("👥 Room Occupancy: " + people.size()));

        gc.save();
        for (PersonDetection p : people) {
            // Denormalize [0, 1] detection coordinates into the letterboxed video viewport bounds
            double bx = targetX + p.getX() * targetW;
            double by = targetY + p.getY() * targetH;
            double bw = p.getWidth() * targetW;
            double bh = p.getHeight() * targetH;

            // 1. Semi-transparent neon tinted fill
            gc.setFill(Color.web("#10b981", 0.12));
            gc.fillRoundRect(bx, by, bw, bh, 6, 6);

            // 2. High-visibility emerald border
            gc.setStroke(Color.web("#10b981", 0.85));
            gc.setLineWidth(1.5);
            gc.strokeRoundRect(bx, by, bw, bh, 6, 6);

            // 3. Corner reticle brackets
            double corner = Math.min(14.0, Math.min(bw, bh) / 4.0);
            gc.setLineWidth(2.5);
            gc.setStroke(Color.web("#34d399"));
            // Top-left
            gc.strokeLine(bx, by, bx + corner, by);
            gc.strokeLine(bx, by, bx, by + corner);
            // Top-right
            gc.strokeLine(bx + bw, by, bx + bw - corner, by);
            gc.strokeLine(bx + bw, by, bx + bw, by + corner);
            // Bottom-left
            gc.strokeLine(bx, by + bh, bx + corner, by + bh);
            gc.strokeLine(bx, by + bh, bx, by + bh - corner);
            // Bottom-right
            gc.strokeLine(bx + bw, by + bh, bx + bw - corner, by + bh);
            gc.strokeLine(bx + bw, by + bh, bx + bw, by + bh - corner);

            // 4. Centroid reticle crosshair
            double cx = bx + bw / 2.0;
            double cy = by + bh / 2.0;
            gc.setStroke(Color.web("#38bdf8", 0.7));
            gc.setLineWidth(1.0);
            gc.strokeLine(cx - 5, cy, cx + 5, cy);
            gc.strokeLine(cx, cy - 5, cx, cy + 5);

            // 5. Header Tag Badge
            String label = "👤 " + p.getId() + " (" + Math.round(p.getConfidence() * 100) + "%)";
            gc.setFill(Color.web("#064e3b", 0.9));
            gc.fillRoundRect(bx, by - 20, Math.max(100, label.length() * 7.5), 18, 4, 4);
            gc.setFill(Color.web("#ecfdf5"));
            gc.setFont(javafx.scene.text.Font.font("Monospaced", javafx.scene.text.FontWeight.BOLD, 10));
            gc.fillText(label, bx + 6, by - 6);
        }
        gc.restore();
    }

    /**
     * Applies consistent flat-pill button styling and hover color transitions.
     *
     * @param btn        button to style
     * @param baseColor  CSS hex color for the default state
     * @param hoverColor CSS hex color when hovered by the pointer
     */
    private void styleButton(Button btn, String baseColor, String hoverColor) {
        btn.setStyle(String.format("-fx-background-color: %s; -fx-text-fill: white; -fx-font-weight: bold; " +
                "-fx-font-size: 11px; -fx-padding: 6 12; -fx-background-radius: 6; -fx-cursor: hand;", baseColor));
        btn.setOnMouseEntered(e -> btn.setStyle(String.format("-fx-background-color: %s; -fx-text-fill: white; -fx-font-weight: bold; " +
                "-fx-font-size: 11px; -fx-padding: 6 12; -fx-background-radius: 6; -fx-cursor: hand;", hoverColor)));
        btn.setOnMouseExited(e -> btn.setStyle(String.format("-fx-background-color: %s; -fx-text-fill: white; -fx-font-weight: bold; " +
                "-fx-font-size: 11px; -fx-padding: 6 12; -fx-background-radius: 6; -fx-cursor: hand;", baseColor)));
    }

    /**
     * Initializes and starts the JavaFX {@link AnimationTimer} that repaints the video canvas each pulse.
     */
    private void initRenderLoop() {
        renderTimer = new AnimationTimer() {
            @Override
            public void handle(long now) {
                renderVideoFrame();
            }
        };
        renderTimer.start();
    }

    /**
     * Decodes an incoming {@link CameraFrame} payload into a JavaFX {@link Image} and publishes
     * its dimensions, timestamp, and frame index to volatile fields for the render loop.
     *
     * @param frame raw frame emitted by {@link CameraService}
     */
    private void onNewFrame(CameraFrame frame) {
        if (frame == null || frame.getData() == null || frame.getData().length == 0) return;
        try {
            ByteArrayInputStream bais = new ByteArrayInputStream(frame.getData());
            Image img = new Image(bais);

            // Publish frame atomically via volatile write only after verifying decode succeeded
            if (!img.isError()) {
                this.currentFrameImage = img;
                this.latestFps = (activeDevice != null) ? activeDevice.getCurrentFps() : 30.0;
                this.latestWidth = frame.getWidth();
                this.latestHeight = frame.getHeight();
                this.latestTimestamp = frame.getTimestamp();
                this.latestFrameIndex = frame.getFrameIndex();
            } else {
                logger.warn("[CameraWindowView] Camera frame decoding error: {}",
                        img.getException() != null ? img.getException().getMessage() : "corrupted frame data");
            }
        } catch (Exception e) {
            logger.warn("[CameraWindowView] Error decoding camera frame: {}", e.getMessage());
        }
    }

    /**
     * Paints the current video frame (with aspect-ratio letterboxing, color adjustments, mirror flip,
     * digital zoom, grid, Pixy person overlays, and HUD banners), or falls back to connecting/error/standby screens.
     * Must be called on the JavaFX Application Thread.
     */
    private void renderVideoFrame() {
        GraphicsContext gc = videoCanvas.getGraphicsContext2D();
        double w = videoCanvas.getWidth();
        double h = videoCanvas.getHeight();
        if (w <= 0 || h <= 0) return;

        // Clear background
        gc.setFill(Color.web("#020617"));
        gc.fillRect(0, 0, w, h);

        Image frame = currentFrameImage;
        CameraDevice currentDev = (activeDevice != null) ? activeDevice : cameraSelector.getSelectionModel().getSelectedItem();
        boolean isStreaming = (currentDev != null && (currentDev.getStatus() == CameraStatus.STREAMING || currentDev.getStatus() == CameraStatus.RECORDING));
        boolean isConnecting = (currentDev != null && currentDev.getStatus() == CameraStatus.CONNECTING);

        if (frame != null && !frame.isError() && frame.getWidth() > 0 && isStreaming) {
            double zoom = zoomSlider.getValue();
            boolean mirror = mirrorCheckBox.isSelected();

            // Aspect-ratio preservation calculation (letterbox/pillarbox)
            double imgW = frame.getWidth();
            double imgH = frame.getHeight();
            double imgAspect = imgW / imgH;
            double canvasAspect = w / h;

            double targetW, targetH, targetX, targetY;
            if (canvasAspect > imgAspect) {
                targetH = h;
                targetW = h * imgAspect;
                targetX = (w - targetW) / 2.0;
                targetY = 0;
            } else {
                targetW = w;
                targetH = w / imgAspect;
                targetX = 0;
                targetY = (h - targetH) / 2.0;
            }

            gc.save();

            // Apply Brightness & Contrast via ColorAdjust
            double brightness = brightnessSlider.getValue() / 100.0;
            double contrast = contrastSlider.getValue() - 1.0;
            if (brightness != 0 || contrast != 0) {
                ColorAdjust ca = new ColorAdjust();
                ca.setBrightness(brightness);
                ca.setContrast(contrast);
                gc.applyEffect(ca);
            }

            if (mirror) {
                // Flip canvas horizontally around viewport width and compensate targetX in mirrored coordinates
                gc.translate(w, 0);
                gc.scale(-1, 1);
                targetX = w - targetX - targetW;
            }

            // Apply center-cropped digital zoom when slider exceeds deadzone above 1.0x
            if (zoom > 1.05) {
                double srcW = imgW / zoom;
                double srcH = imgH / zoom;
                double srcX = (imgW - srcW) / 2.0;
                double srcY = (imgH - srcH) / 2.0;
                gc.drawImage(frame, srcX, srcY, srcW, srcH, targetX, targetY, targetW, targetH);
            } else {
                gc.drawImage(frame, 0, 0, imgW, imgH, targetX, targetY, targetW, targetH);
            }
            gc.restore();

            // 3x3 Composition Grid Overlay
            if (gridCheckBox.isSelected()) {
                gc.setStroke(Color.web("#38bdf8", 0.35));
                gc.setLineWidth(1.0);
                gc.strokeLine(targetX + targetW / 3.0, targetY, targetX + targetW / 3.0, targetY + targetH);
                gc.strokeLine(targetX + 2.0 * targetW / 3.0, targetY, targetX + 2.0 * targetW / 3.0, targetY + targetH);
                gc.strokeLine(targetX, targetY + targetH / 3.0, targetX + targetW, targetY + targetH / 3.0);
                gc.strokeLine(targetX, targetY + 2.0 * targetH / 3.0, targetX + targetW, targetY + 2.0 * targetH / 3.0);
            }

            // Person Tracking Bounding Boxes Overlay (only for EMEET Pixy devices when HUD is toggled on)
            if (personTrackingHudCheckBox.isSelected() && emeetPixyService != null && EmeetPixyService.isPixyDevice(activeDevice)) {
                renderPersonTrackingOverlays(gc, targetX, targetY, targetW, targetH);
            }

            // HUD Top Banner
            renderHudOverlays(gc, w, h);

        } else if (isConnecting || isStreaming || (currentDev != null && currentDev.getStatus() == CameraStatus.ERROR)) {
            // Acquiring / connecting / error screen
            renderConnectingScreen(gc, w, h, currentDev);
        } else {
            // Standby / No Signal Screen
            renderStandbyScreen(gc, w, h);
        }
    }

    /**
     * Draws the four corner HUD telemetry pills (camera name &amp; live/recording LED, FPS &amp; resolution,
     * millisecond timecode, and frame sequence counter) over the live video canvas.
     *
     * @param gc graphics context of the video canvas
     * @param w  canvas width in pixels
     * @param h  canvas height in pixels
     */
    private void renderHudOverlays(GraphicsContext gc, double w, double h) {
        gc.save();

        // Top Left Badge: Camera Name & Live LED
        gc.setFill(Color.web("#0f172a", 0.85));
        gc.fillRoundRect(14, 14, 280, 32, 8, 8);
        gc.setStroke(Color.web("#1e293b"));
        gc.strokeRoundRect(14, 14, 280, 32, 8, 8);

        boolean isRec = (activeDevice != null && activeDevice.isRecording());
        gc.setFill(isRec ? Color.web("#ef4444") : Color.web("#22c55e"));
        gc.fillOval(24, 24, 12, 12);

        gc.setFill(Color.web("#f8fafc"));
        gc.setFont(javafx.scene.text.Font.font("SansSerif", javafx.scene.text.FontWeight.BOLD, 12));
        String camName = (activeDevice != null) ? activeDevice.getName() : "CAMERA";
        if (camName.length() > 28) camName = camName.substring(0, 26) + "...";
        gc.fillText(camName, 44, 33);

        // Top Right Badge: FPS & Resolution
        gc.setFill(Color.web("#0f172a", 0.85));
        gc.fillRoundRect(w - 200, 14, 186, 32, 8, 8);
        gc.setStroke(Color.web("#1e293b"));
        gc.strokeRoundRect(w - 200, 14, 186, 32, 8, 8);

        gc.setFill(Color.web("#38bdf8"));
        gc.setFont(javafx.scene.text.Font.font("Monospaced", javafx.scene.text.FontWeight.BOLD, 12));
        String telem = String.format(Locale.US, "%.1f FPS | %dx%d",
                latestFps > 0 ? latestFps : 30.0,
                latestWidth > 0 ? latestWidth : 1280,
                latestHeight > 0 ? latestHeight : 720);
        gc.fillText(telem, w - 190, 34);

        // Bottom Left Timecode
        gc.setFill(Color.web("#0f172a", 0.85));
        gc.fillRoundRect(14, h - 42, 220, 28, 6, 6);
        gc.setFill(Color.web("#94a3b8"));
        gc.setFont(javafx.scene.text.Font.font("Monospaced", 11));
        long t = (latestTimestamp > 0) ? latestTimestamp : System.currentTimeMillis();
        String timeStr = new SimpleDateFormat("HH:mm:ss.SSS").format(new Date(t));
        gc.fillText("TIME: " + timeStr, 22, h - 24);

        // Bottom Right Frame Count
        gc.setFill(Color.web("#0f172a", 0.85));
        gc.fillRoundRect(w - 150, h - 42, 136, 28, 6, 6);
        gc.setFill(Color.web("#94a3b8"));
        gc.setFont(javafx.scene.text.Font.font("Monospaced", 11));
        gc.fillText("FRAME #" + latestFrameIndex, w - 140, h - 24);

        gc.restore();
    }

    /**
     * Renders the centered disconnected/standby message when no active camera stream is running.
     *
     * @param gc graphics context of the video canvas
     * @param w  canvas width in pixels
     * @param h  canvas height in pixels
     */
    private void renderStandbyScreen(GraphicsContext gc, double w, double h) {
        // Clean dark canvas without radar artifacts. Real video or clean standby state.
        gc.save();
        double cx = w / 2.0;
        double cy = h / 2.0;

        gc.setFont(javafx.scene.text.Font.font("SansSerif", javafx.scene.text.FontWeight.BOLD, 14));
        gc.setFill(Color.web("#475569"));
        gc.fillText("CAMERA DISCONNECTED", cx - 85, cy - 5);

        gc.setFont(javafx.scene.text.Font.font("Monospaced", 11));
        gc.setFill(Color.web("#334155"));
        gc.fillText("Select a camera and click [🔌 Connect]", cx - 120, cy + 18);

        gc.restore();
    }

    /**
     * Renders either a hardware error diagnostics screen (when {@link CameraStatus#ERROR})
     * or a connecting/acquiring status screen while waiting for the first video frame.
     *
     * @param gc     graphics context of the video canvas
     * @param w      canvas width in pixels
     * @param h      canvas height in pixels
     * @param device camera device whose status is being displayed, may be {@code null}
     */
    private void renderConnectingScreen(GraphicsContext gc, double w, double h, CameraDevice device) {
        // Clean dark screen without radar animations. Real video or clean acquisition status.
        gc.save();
        double cx = w / 2.0;
        double cy = h / 2.0;

        if (device != null && device.getStatus() == CameraStatus.ERROR) {
            gc.setFont(javafx.scene.text.Font.font("SansSerif", javafx.scene.text.FontWeight.BOLD, 15));
            gc.setFill(Color.web("#ef4444"));
            gc.fillText("CAMERA HARDWARE ERROR", cx - 110, cy - 25);

            gc.setFont(javafx.scene.text.Font.font("Monospaced", 11));
            gc.setFill(Color.web("#cbd5e1"));
            String err = device.getLastErrorMessage() != null ? device.getLastErrorMessage() : "Video feed unavailable";
            List<String> wrapped = wrapText(err, 68);
            double lineY = cy + 2;
            for (String line : wrapped) {
                double textW = line.length() * 6.6;
                gc.fillText(line, Math.max(20, cx - (textW / 2.0)), lineY);
                lineY += 18;
            }
        } else {
            gc.setFont(javafx.scene.text.Font.font("SansSerif", javafx.scene.text.FontWeight.BOLD, 14));
            gc.setFill(Color.web("#64748b"));
            String title = (device != null && device.getStatus() == CameraStatus.CONNECTING)
                    ? "CONNECTING TO CAMERA..."
                    : "ACQUIRING REAL VIDEO STREAM...";
            gc.fillText(title, cx - 105, cy - 5);

            gc.setFont(javafx.scene.text.Font.font("Monospaced", 11));
            gc.setFill(Color.web("#475569"));
            String devName = (device != null) ? device.getName() : "Camera Device";
            if (devName.length() > 50) devName = devName.substring(0, 47) + "...";
            gc.fillText(devName + " | Initializing hardware sensor...", cx - 130, cy + 18);
        }

        gc.restore();
    }

    /**
     * Splits a long text into lines wrapped around a maximum character width.
     *
     * @param text the input string to wrap
     * @param maxLineLength maximum number of characters per line
     * @return list of wrapped lines
     */
    private static List<String> wrapText(String text, int maxLineLength) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        List<String> lines = new ArrayList<>();
        String[] words = text.split("\\s+");
        StringBuilder currentLine = new StringBuilder();
        for (String word : words) {
            if (currentLine.length() + word.length() + 1 > maxLineLength) {
                if (!currentLine.isEmpty()) {
                    lines.add(currentLine.toString());
                    currentLine.setLength(0);
                }
            }
            if (!currentLine.isEmpty()) {
                currentLine.append(" ");
            }
            currentLine.append(word);
        }
        if (!currentLine.isEmpty()) {
            lines.add(currentLine.toString());
        }
        return lines;
    }

    /**
     * Refreshes the camera device dropdown list from the backend service.
     */
    public void refreshCameraList() {
        Platform.runLater(() -> {
            List<CameraDevice> cameras = cameraService.getAllCameras();
            CameraDevice selected = cameraSelector.getSelectionModel().getSelectedItem();
            cameraList.setAll(cameras);

            if (!cameraList.isEmpty()) {
                if (selected != null && cameraList.contains(selected)
                        && (hasAutoConnected || selected.getType() != CameraType.BAMBU_3D_PRINTER)) {
                    cameraSelector.getSelectionModel().select(selected);
                } else {
                    // Prefer local/non-printer cameras on initial load to avoid blocking on offline 3D printers
                    CameraDevice preferred = cameraList.stream()
                            .filter(c -> c.getType() != CameraType.BAMBU_3D_PRINTER)
                            .findFirst()
                            .orElse(cameraList.get(0));
                    cameraSelector.getSelectionModel().select(preferred);
                }
                handleCameraSelectionChanged();

                // Auto-connect to first local/non-printer camera on initial load so real video displays immediately
                // without spinning on an offline 3D printer camera at startup
                CameraDevice current = cameraSelector.getSelectionModel().getSelectedItem();
                if (current != null && current.getStatus() == CameraStatus.DISCONNECTED
                        && !hasAutoConnected && current.getType() != CameraType.BAMBU_3D_PRINTER) {
                    hasAutoConnected = true;
                    cameraService.connectCamera(current.getId());
                }
            }
        });
    }

    /**
     * Switches the active frame listener, contextual Bambu/Pixy controls, and optional
     * live stream transfer when the user selects a different camera in {@link #cameraSelector}.
     */
    private void handleCameraSelectionChanged() {
        CameraDevice selected = cameraSelector.getSelectionModel().getSelectedItem();
        if (selected == null) return;

        boolean wasStreaming = (activeDevice != null &&
                (activeDevice.getStatus() == CameraStatus.STREAMING || activeDevice.getStatus() == CameraStatus.RECORDING));

        // Detach frame listener and stop previous stream only when actually switching devices
        if (activeDevice != null && !activeDevice.getId().equals(selected.getId())) {
            cameraService.removeFrameListener(activeDevice.getId(), frameListener);
            if (wasStreaming) {
                cameraService.disconnectCamera(activeDevice.getId());
            }
            currentFrameImage = null;
        }

        this.activeDevice = selected;
        cameraService.addFrameListener(selected.getId(), frameListener);

        boolean isBambu = selected.getType() == CameraType.BAMBU_3D_PRINTER;
        bambuLightBtn.setVisible(isBambu);
        bambuLightBtn.setManaged(isBambu);

        if (emeetPixyService != null) {
            boolean isPixy = EmeetPixyService.isPixyDevice(selected);
            pixyToggleBtn.setVisible(isPixy);
            pixyToggleBtn.setManaged(isPixy);
            if (isPixy) {
                emeetPixyService.bindToCamera(selected.getId());
            } else {
                emeetPixyService.unbindCamera();
                pixyDrawer.setVisible(false);
            }
        }

        // Preserve live viewing continuity if a stream was already active before switching
        if (wasStreaming) {
            cameraService.connectCamera(selected.getId());
        }

        updateStatusUI();
    }

    /**
     * Toggles the chamber LED light on the selected Bambu 3D printer asynchronously via a virtual thread.
     */
    private void handleToggleBambuChamberLight() {
        CameraDevice selected = cameraSelector.getSelectionModel().getSelectedItem();
        if (selected == null || selected.getType() != CameraType.BAMBU_3D_PRINTER) {
            return;
        }
        bambuLightOn = !bambuLightOn;
        bambuLightBtn.setText(bambuLightOn ? "💡 Light: ON" : "💡 Light: OFF");
        Thread.ofVirtual().name("bambu-cam-light-" + selected.getId()).start(() ->
                cameraService.setBambuChamberLight(selected.getId(), bambuLightOn));
    }

    /**
     * Connects or disconnects the currently selected camera device and updates status indicators
     * upon asynchronous completion.
     */
    private void handleToggleConnect() {
        CameraDevice selected = cameraSelector.getSelectionModel().getSelectedItem();
        if (selected == null) return;

        if (selected.getStatus() == CameraStatus.STREAMING || selected.getStatus() == CameraStatus.RECORDING) {
            cameraService.disconnectCamera(selected.getId());
            currentFrameImage = null;
            updateStatusUI();
        } else {
            this.activeDevice = selected;
            cameraService.addFrameListener(selected.getId(), frameListener);

            statusLedLabel.setStyle("-fx-text-fill: #f59e0b;");
            statusTextLabel.setText("Connecting...");
            connectToggleBtn.setText("⏳ Connecting");

            cameraService.connectCamera(selected.getId()).thenAccept(success -> {
                Platform.runLater(() -> {
                    if (!success) {
                        Alert alert = new Alert(Alert.AlertType.ERROR,
                                "Could not connect to camera: " + (selected.getLastErrorMessage() != null ? selected.getLastErrorMessage() : "Pipeline initialization failed"),
                                ButtonType.OK);
                        alert.showAndWait();
                    }
                    updateStatusUI();
                });
            });
        }
    }

    /**
     * Triggers a shutter flash animation, captures a snapshot via {@link CameraService},
     * and refreshes the captures gallery strip.
     */
    private void handleTakePhoto() {
        CameraDevice selected = cameraSelector.getSelectionModel().getSelectedItem();
        if (selected == null) return;

        try {
            // Trigger visual shutter flash
            flashOverlay.setOpacity(0.85);
            Timeline flashAnim = new Timeline(
                    new KeyFrame(Duration.millis(120), e -> flashOverlay.setOpacity(0.0))
            );
            flashAnim.play();

            String savedPath = cameraService.capturePhoto(selected.getId(), null);
            refreshGalleryStrip();
            logger.info("[CameraWindowView] Captured photo: {}", savedPath);
        } catch (Exception e) {
            logger.error("[CameraWindowView] Photo capture failed", e);
            Alert alert = new Alert(Alert.AlertType.ERROR, "Failed to capture photo: " + e.getMessage(), ButtonType.OK);
            alert.showAndWait();
        }
    }

    /**
     * Starts or stops video recording on the selected camera and manages the recording timer badge.
     */
    private void handleToggleRecord() {
        CameraDevice selected = cameraSelector.getSelectionModel().getSelectedItem();
        if (selected == null) return;

        if (selected.isRecording()) {
            cameraService.stopVideoRecording(selected.getId());
            if (recordingTimeline != null) {
                recordingTimeline.stop();
            }
            recordingTimerLabel.setText("");
        } else {
            try {
                cameraService.startVideoRecording(selected.getId(), null);
                startRecordingTimer(selected);
            } catch (Exception e) {
                logger.error("[CameraWindowView] Failed to start recording", e);
                Alert alert = new Alert(Alert.AlertType.ERROR, "Failed to start recording: " + e.getMessage(), ButtonType.OK);
                alert.showAndWait();
            }
        }
        updateStatusUI();
        refreshGalleryStrip();
    }

    /**
     * Starts or restarts the 500 ms {@link Timeline} updating {@link #recordingTimerLabel}
     * with the elapsed {@code HH:mm:ss} recording duration.
     *
     * @param device camera device currently recording
     */
    private void startRecordingTimer(CameraDevice device) {
        if (recordingTimeline != null) {
            recordingTimeline.stop();
        }
        recordingTimeline = new Timeline(new KeyFrame(Duration.millis(500), e -> {
            if (device.isRecording()) {
                long elapsed = System.currentTimeMillis() - device.getRecordingStartTime();
                long sec = (elapsed / 1000) % 60;
                long min = (elapsed / (1000 * 60)) % 60;
                long hrs = (elapsed / (1000 * 60 * 60));
                recordingTimerLabel.setText(String.format("REC ● %02d:%02d:%02d", hrs, min, sec));
            } else {
                recordingTimerLabel.setText("");
            }
        }));
        recordingTimeline.setCycleCount(Timeline.INDEFINITE);
        recordingTimeline.play();
    }

    /**
     * Triggers an asynchronous camera re-discovery scan and refreshes the device selector upon completion.
     */
    private void handleRescan() {
        scanBtn.setDisable(true);
        scanBtn.setText("⏳ Scanning...");
        cameraService.discoverCamerasAsync().thenAccept(cams -> {
            Platform.runLater(() -> {
                scanBtn.setDisable(false);
                scanBtn.setText("🔄 Rescan");
                refreshCameraList();
            });
        });
    }

    /**
     * Updates the status bar LEDs, action button text, and recording indicators based on the active camera state.
     */
    public void updateStatusUI() {
        CameraDevice selected = cameraSelector.getSelectionModel().getSelectedItem();
        if (selected == null) {
            statusLedLabel.setStyle("-fx-text-fill: #64748b;");
            statusTextLabel.setText("No Device");
            connectToggleBtn.setText("🔌 Connect");
            recordBtn.setText("⏺ Record");
            recordBtn.setDisable(true);
            photoBtn.setDisable(true);
            return;
        }

        switch (selected.getStatus()) {
            case STREAMING -> {
                statusLedLabel.setStyle("-fx-text-fill: #22c55e;");
                statusTextLabel.setText("Streaming (Live)");
                connectToggleBtn.setText("🔌 Disconnect");
                recordBtn.setText("⏺ Record");
                recordBtn.setDisable(false);
                photoBtn.setDisable(false);
            }
            case RECORDING -> {
                statusLedLabel.setStyle("-fx-text-fill: #ef4444;");
                statusTextLabel.setText("Recording (REC)");
                connectToggleBtn.setText("🔌 Disconnect");
                recordBtn.setText("⏹ Stop Rec");
                recordBtn.setDisable(false);
                photoBtn.setDisable(false);
            }
            case CONNECTING -> {
                statusLedLabel.setStyle("-fx-text-fill: #f59e0b;");
                statusTextLabel.setText("Connecting...");
                connectToggleBtn.setText("⏳ Connecting");
                recordBtn.setDisable(true);
                photoBtn.setDisable(true);
            }
            case ERROR -> {
                statusLedLabel.setStyle("-fx-text-fill: #ef4444;");
                statusTextLabel.setText("Error");
                connectToggleBtn.setText("🔌 Retry");
                recordBtn.setDisable(true);
                photoBtn.setDisable(true);
            }
            default -> {
                statusLedLabel.setStyle("-fx-text-fill: #64748b;");
                statusTextLabel.setText("Disconnected");
                connectToggleBtn.setText("🔌 Connect");
                recordBtn.setText("⏺ Record");
                recordBtn.setDisable(true);
                photoBtn.setDisable(true);
            }
        }
    }

    /**
     * Scans the photos directory for the up to 8 most recent {@code .jpg}/{@code .png} captures
     * and populates {@link #galleryStrip} with interactive thumbnails (double-click or context menu).
     */
    private void refreshGalleryStrip() {
        Platform.runLater(() -> {
            galleryStrip.getChildren().clear();

            File photoDir = new java.io.File(System.getProperty("user.home"), ".nadia/session/photos");
            File[] files = photoDir.listFiles((dir, name) -> name.endsWith(".jpg") || name.endsWith(".png"));
            if (files != null) {
                // Sort descending by modified date so newest captures appear first
                java.util.Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
                int limit = Math.min(8, files.length);

                for (int i = 0; i < limit; i++) {
                    File f = files[i];
                    try {
                        Image thumb = new Image(f.toURI().toString(), 80, 60, true, true);
                        ImageView iv = new ImageView(thumb);
                        iv.setFitWidth(80);
                        iv.setFitHeight(55);
                        iv.setStyle("-fx-background-radius: 4; -fx-cursor: hand; -fx-effect: dropshadow(three-pass-box, rgba(0,0,0,0.5), 4, 0, 0, 0);");

                        ContextMenu cm = new ContextMenu();
                        MenuItem openItem = new MenuItem(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.open_image", "🖼 Open Image"));
                        openItem.setOnAction(e -> {
                            try { if (java.awt.Desktop.isDesktopSupported()) java.awt.Desktop.getDesktop().open(f); } catch (Exception ignored) {}
                        });

                        MenuItem copyItem = new MenuItem(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.copy_to_clipboard", "📋 Copy to Clipboard"));
                        copyItem.setOnAction(e -> {
                            ClipboardContent cc = new ClipboardContent();
                            cc.putImage(new Image(f.toURI().toString()));
                            Clipboard.getSystemClipboard().setContent(cc);
                        });

                        cm.getItems().addAll(openItem, copyItem);
                        iv.setOnContextMenuRequested(e -> cm.show(iv, e.getScreenX(), e.getScreenY()));
                        iv.setOnMouseClicked(e -> {
                            if (e.getClickCount() == 2) { try { if (java.awt.Desktop.isDesktopSupported()) java.awt.Desktop.getDesktop().open(f); } catch (Exception ignored) {} }
                        });

                        galleryStrip.getChildren().add(iv);
                    } catch (Exception ignored) {}
                }
            }

            if (galleryStrip.getChildren().isEmpty()) {
                Label emptyLabel = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.recent_photo_video_captures_will_appear", "📸 Recent Photo & Video Captures will appear here"));
                emptyLabel.setStyle("-fx-text-fill: #64748b; -fx-font-size: 11px;");
                galleryStrip.getChildren().add(emptyLabel);
            }
        });
    }

    /**
     * Opens a modal dialog allowing the user to manually register and connect to a remote
     * RTSP, MJPEG, HTTP snapshot, or ONVIF IP camera.
     */
    private void showAddRemoteCameraDialog() {
        Stage dialog = new Stage();
        dialog.initModality(Modality.APPLICATION_MODAL);
        dialog.setTitle(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.add_remote_ip_camera", "Add Remote / IP Camera"));
        

        VBox root = new VBox(12);
        root.setPadding(new Insets(20));
        root.setStyle("-fx-background-color: #0f172a;");

        Label heading = new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.register_remote_ip_camera", "🌐 Register Remote IP Camera"));
        heading.setStyle("-fx-text-fill: #38bdf8; -fx-font-size: 16px; -fx-font-weight: bold;");

        TextField nameField = new TextField();
        nameField.setPromptText(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.camera_display_name_e_g_front", "Camera Display Name (e.g. Front Gate Tapo)"));

        TextField hostField = new TextField();
        hostField.setPromptText(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.ip_address_or_hostname_e_g", "IP Address or Hostname (e.g. 192.168.1.105 or cam.mywan.org)"));

        TextField portField = new TextField("554");
        portField.setPromptText(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.port_554_for_rtsp_8080_for", "Port (554 for RTSP, 8080 for MJPEG/HTTP)"));

        ComboBox<CameraType> protoCombo = new ComboBox<>(FXCollections.observableArrayList(
                CameraType.IP_CAMERA_RTSP,
                CameraType.IP_CAMERA_MJPEG,
                CameraType.IP_CAMERA_SNAPSHOT_HTTP,
                CameraType.ONVIF
        ));
        protoCombo.getSelectionModel().select(CameraType.IP_CAMERA_RTSP);

        TextField pathField = new TextField("/live");
        pathField.setPromptText(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.stream_path_e_g_live_video", "Stream Path (e.g. /live, /video.mjpg, /shot.jpg)"));

        TextField userField = new TextField();
        userField.setPromptText(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.username_optional", "Username (optional)"));

        PasswordField passField = new PasswordField();
        passField.setPromptText(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.password_optional", "Password (optional)"));

        String fieldStyle = "-fx-background-color: #1e293b; -fx-text-fill: #f8fafc; -fx-padding: 8; -fx-background-radius: 6;";
        nameField.setStyle(fieldStyle);
        hostField.setStyle(fieldStyle);
        portField.setStyle(fieldStyle);
        protoCombo.setStyle(fieldStyle);
        pathField.setStyle(fieldStyle);
        userField.setStyle(fieldStyle);
        passField.setStyle(fieldStyle);

        HBox btnBox = new HBox(10);
        btnBox.setAlignment(Pos.CENTER_RIGHT);

        Button cancelBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.cancel", "Cancel"));
        cancelBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.tooltip.cancel_and_close_this_dialog", "Cancel and close this dialog")));
        styleButton(cancelBtn, "#475569", "#334155");
        cancelBtn.setOnAction(e -> dialog.close());

        Button addBtn = new Button(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.add_connect", "Add & Connect"));
        addBtn.setTooltip(new Tooltip(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.tooltip.register_and_connect_to_this_remote", "Register and connect to this remote IP camera")));
        styleButton(addBtn, "#2563eb", "#1d4ed8");
        addBtn.setOnAction(e -> {
            String name = nameField.getText();
            String host = hostField.getText();
            if (host == null || host.trim().isEmpty()) {
                return;
            }
            // Default to RTSP port 554 if the user entered a non-numeric port
            int port = 554;
            try {
                port = Integer.parseInt(portField.getText().trim());
            } catch (Exception ignored) {}

            CameraType proto = protoCombo.getSelectionModel().getSelectedItem();
            String path = pathField.getText();
            String user = userField.getText();
            String pass = passField.getText();

            CameraDevice added = cameraService.registerRemoteCamera(name, host, port, proto, path, user, pass);
            cameraService.connectCamera(added.getId());
            dialog.close();
            refreshCameraList();
        });

        btnBox.getChildren().addAll(cancelBtn, addBtn);

        root.getChildren().addAll(
                heading,
                new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.camera_name", "Camera Name:")) {{ setStyle("-fx-text-fill: #94a3b8;"); }}, nameField,
                new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.host_ip_address", "Host / IP Address:")) {{ setStyle("-fx-text-fill: #94a3b8;"); }}, hostField,
                new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.port_protocol", "Port & Protocol:")) {{ setStyle("-fx-text-fill: #94a3b8;"); }},
                new HBox(8, portField, protoCombo),
                new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.stream_path", "Stream Path:")) {{ setStyle("-fx-text-fill: #94a3b8;"); }}, pathField,
                new Label(com.nadia.app.plugin.api.PluginI18n.t("plugin.camera.ui.credentials_optional", "Credentials (Optional):")) {{ setStyle("-fx-text-fill: #94a3b8;"); }},
                new HBox(8, userField, passField),
                btnBox
        );

        Scene scene = new Scene(root, 440, 480);
        dialog.setScene(scene);
        dialog.show();
    }

    /**
     * Handles {@link CameraEvent} notifications from {@link CameraService} on the JavaFX Application Thread,
     * updating status badges or refreshing the camera list on discovery changes.
     *
     * @param event camera lifecycle or discovery event
     */
    private void handleCameraEvent(CameraEvent event) {
        Platform.runLater(() -> {
            if (event.getActionType() == CameraEvent.ActionType.STATUS_CHANGED) {
                updateStatusUI();
            } else if (event.getActionType() == CameraEvent.ActionType.DISCOVERY_UPDATED) {
                refreshCameraList();
            }
        });
    }

    /**
     * Registers {@link #cameraEventListener} with {@link #cameraService} if not already attached.
     */
    private void attachListeners() {
        if (!listenersAttached) {
            cameraService.addCameraEventListener(cameraEventListener);
            listenersAttached = true;
        }
    }

    /**
     * Unregisters {@link #cameraEventListener} from {@link #cameraService} if currently attached.
     */
    private void detachListeners() {
        if (listenersAttached) {
            cameraService.removeCameraEventListener(cameraEventListener);
            listenersAttached = false;
        }
    }

    /**
     * Pauses the render loop and unregisters frame/service listeners when this view is detached
     * from a JavaFX {@link Scene} (e.g., tab switch or undock) without permanently disposing it.
     */
    private void pauseRendering() {
        if (renderTimer != null) {
            renderTimer.stop();
        }
        if (activeDevice != null) {
            cameraService.removeFrameListener(activeDevice.getId(), frameListener);
        }
        detachListeners();
    }

    /**
     * Re-attaches listeners, restarts the render loop, and refreshes status indicators when
     * this view is re-attached to a JavaFX {@link Scene} prior to disposal.
     */
    private void resumeRendering() {
        attachListeners();
        if (activeDevice != null) {
            cameraService.addFrameListener(activeDevice.getId(), frameListener);
        }
        if (renderTimer != null) {
            renderTimer.start();
        }
        updateStatusUI();
    }

    /**
     * Idempotently disposes resources, unhooks all frame and camera event listeners,
     * and stops active render and recording animation timers.
     */
    public void dispose() {
        // Ensure cleanup runs once even if invoked from both scene detach and explicit close
        if (disposed.compareAndSet(false, true)) {
            if (renderTimer != null) {
                renderTimer.stop();
            }
            if (recordingTimeline != null) {
                recordingTimeline.stop();
            }
            if (activeDevice != null) {
                cameraService.removeFrameListener(activeDevice.getId(), frameListener);
            }
            detachListeners();
        }
    }
}
