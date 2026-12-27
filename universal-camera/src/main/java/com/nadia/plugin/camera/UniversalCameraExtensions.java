package com.nadia.plugin.camera;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaUiExtension;
import com.nadia.app.plugin.api.PluginDeviceCardDescriptor;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import com.nadia.app.plugin.api.PluginDockableDescriptor;
import com.nadia.plugin.camera.model.CameraDevice;
import com.nadia.plugin.camera.model.CameraFrame;
import com.nadia.plugin.camera.model.CameraStatus;
import com.nadia.plugin.camera.service.CameraService;
import com.nadia.plugin.camera.service.EmeetPixyService;
import com.nadia.plugin.camera.ui.CameraWindowView;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TitledPane;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.pf4j.Extension;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * PF4J UI &amp; Diagnostic extensions for {@code universal-camera}, contributing the dockable
 * monitor, the Left Side Panel {@code 📷 Cameras} section, and live per-camera device cards
 * (live video preview, expand-to-large-view, connect/disconnect, PTZ turning controls, snapshot)
 * to Nadia's unified {@code 🏠 Smart Home & Devices} hub.
 */
@Extension
public class UniversalCameraExtensions implements NadiaUiExtension, NadiaDiagnosticExtension {

    /**
     * Resolves a localized string via {@link NadiaPluginContext#translate(String, Object...)},
     * falling back to {@code fallback} when no context is bound or the key is undefined.
     *
     * @param ctx      optional host plugin context
     * @param key      i18n message key
     * @param fallback default English label when translation is unavailable
     * @return localized string or fallback
     */
    private static String tr(NadiaPluginContext ctx, String key, String fallback) {
        if (ctx == null) return fallback;
        String resolved = ctx.translate(key);
        return (resolved == null || resolved.equals(key)) ? fallback : resolved;
    }

    @Override
    public Optional<PluginDockableDescriptor> createDockableWindow(NadiaPluginContext context) {
        UniversalCameraRuntime rt = UniversalCameraRuntime.getOrCreate(context);
        return Optional.of(new PluginDockableDescriptor(
                UniversalCameraRuntime.DOCKABLE_ID,
                tr(context, "plugin.camera.title", "📷 Universal Camera"),
                "center-right",
                () -> new CameraWindowView(rt.getCameraService(), rt.getEmeetPixyService())));
    }

    /**
     * Contributes the collapsible {@code 📷 Cameras} section to Nadia's Left Side Panel.
     *
     * @param context host {@link NadiaPluginContext}
     * @return optional {@link TitledPane}
     */
    @Override
    public Optional<Node> createSidePanelSection(NadiaPluginContext context) {
        UniversalCameraRuntime rt = UniversalCameraRuntime.getOrCreate(context);

        TitledPane camerasPane = new TitledPane();
        camerasPane.setText(tr(context, "panel.cameras", "📷 Cameras"));
        camerasPane.setExpanded(false);

        ObservableList<String> camerasList = FXCollections.observableArrayList();
        ListView<String> camerasListView = new ListView<>(camerasList);
        camerasListView.getStyleClass().add("sidebar-list-view");
        VBox.setVgrow(camerasListView, Priority.ALWAYS);
        camerasListView.setMaxHeight(Double.MAX_VALUE);

        Runnable reloadCameras = () -> {
            camerasList.clear();
            var cams = rt.getCameraService().getAllCameras();
            if (cams != null) {
                cams.forEach(c -> camerasList.add("📷 " + c.getName()));
            }
        };

        camerasListView.setOnMouseClicked(event -> {
            if (camerasListView.getSelectionModel().getSelectedItem() != null && context != null) {
                context.openDockable(UniversalCameraRuntime.DOCKABLE_ID);
            }
        });

        Button openCameraBtn = new Button(tr(context, "panel.cameras.open", "Open Camera Monitor"));
        openCameraBtn.getStyleClass().add("btn-primary");
        openCameraBtn.setMaxWidth(Double.MAX_VALUE);
        openCameraBtn.setTooltip(new Tooltip(tr(context, "tooltip.open_the_camera_monitor_dockable",
                "Open the Universal Camera monitor dockable")));
        openCameraBtn.setOnAction(e -> {
            if (context != null) {
                context.openDockable(UniversalCameraRuntime.DOCKABLE_ID);
            }
        });

        VBox camerasBox = new VBox(8, camerasListView, openCameraBtn);
        camerasBox.setPadding(new Insets(8, 4, 8, 4));
        VBox.setVgrow(camerasBox, Priority.ALWAYS);
        camerasPane.setContent(camerasBox);

        camerasPane.expandedProperty().addListener((obs, wasExpanded, isExpanded) -> {
            if (isExpanded) {
                reloadCameras.run();
            }
        });

        return Optional.of(camerasPane);
    }

    /**
     * Pushes one interactive device card per discovered camera onto Nadia's Smart Home &amp; Devices
     * Hub with live preview image, click/button expand-to-large-view, connect/disconnect toggle,
     * PTZ turning controls (for PTZ/Pixy cameras), and snapshot capture.
     *
     * @param context host {@link NadiaPluginContext}
     * @return list of per-camera {@link PluginDeviceCardDescriptor} instances
     */
    @Override
    public List<PluginDeviceCardDescriptor> createDeviceCards(NadiaPluginContext context) {
        UniversalCameraRuntime rt = UniversalCameraRuntime.getOrCreate(context);
        CameraService cameraService = rt.getCameraService();
        EmeetPixyService pixyService = rt.getEmeetPixyService();

        // Ensure real OS cameras are scanned (replaces synthetic "cam-local-default" and picks up hot-plugged cameras)
        cameraService.discoverLocalCameras();
        List<CameraDevice> cameras = cameraService.getAllCameras();
        if (cameras == null || cameras.isEmpty()) {
            return List.of();
        }

        List<PluginDeviceCardDescriptor> cards = new ArrayList<>();
        for (CameraDevice cam : cameras) {
            boolean isPtz = EmeetPixyService.isPixyDevice(cam);
            String sub = (cam.getType() != null ? cam.getType().name() : "Camera")
                    + (isPtz ? " • PTZ" : "");
            cards.add(new PluginDeviceCardDescriptor(
                    "camera-" + cam.getId(),
                    "📷",
                    cam.getName(),
                    sub,
                    "Cameras",
                    () -> buildCameraCardBody(cameraService, pixyService, cam, isPtz)
            ));
        }
        return cards;
    }

    /**
     * Builds an individual interactive camera card with live feed preview, expandable large viewer,
     * connect/disconnect controls, and PTZ pan/tilt/zoom turning buttons.
     *
     * @param cameraService camera service
     * @param pixyService   optional PTZ service
     * @param cam           camera device descriptor
     * @param isPtz         whether this camera supports PTZ turning controls
     * @return configured JavaFX {@link VBox}
     */
    private static VBox buildCameraCardBody(
            CameraService cameraService,
            EmeetPixyService pixyService,
            CameraDevice cam,
            boolean isPtz) {
        ImageView preview = new ImageView();
        preview.setFitWidth(295);
        preview.setFitHeight(166);
        preview.setPreserveRatio(true);

        Label placeholder = new Label("Camera disconnected");
        placeholder.setStyle("-fx-text-fill: #64748b; -fx-font-size: 11px;");

        StackPane videoFrame = new StackPane(placeholder, preview);
        videoFrame.setPrefSize(295, 166);
        videoFrame.setStyle("-fx-background-color: #0b1120; -fx-background-radius: 8; -fx-border-color: #334155; -fx-border-radius: 8; -fx-cursor: hand;");

        AtomicReference<ImageView> expandedImageRef = new AtomicReference<>();

        Runnable openExpandedViewer = () -> {
            Stage stage = new Stage();
            stage.setTitle("📷 " + cam.getName());
            ImageView largeView = new ImageView(preview.getImage());
            largeView.setPreserveRatio(true);
            largeView.fitWidthProperty().bind(stage.widthProperty().subtract(24));
            largeView.fitHeightProperty().bind(stage.heightProperty().subtract(48));
            expandedImageRef.set(largeView);

            BorderPane root = new BorderPane(new StackPane(largeView));
            root.setStyle("-fx-background-color: #020617;");
            stage.setScene(new Scene(root, 960, 600));
            stage.setOnCloseRequest(ev -> expandedImageRef.set(null));
            stage.show();
        };

        videoFrame.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2) {
                openExpandedViewer.run();
            }
        });

        Consumer<CameraFrame> frameListener = frame -> {
            if (frame == null || frame.getData() == null || frame.getData().length == 0) {
                return;
            }
            Image fxImg = new Image(new ByteArrayInputStream(frame.getData()));
            Platform.runLater(() -> {
                placeholder.setVisible(false);
                preview.setImage(fxImg);
                ImageView large = expandedImageRef.get();
                if (large != null) {
                    large.setImage(fxImg);
                }
            });
        };

        boolean initiallyConnected = cam.getStatus() == CameraStatus.STREAMING || cam.getStatus() == CameraStatus.RECORDING;
        if (initiallyConnected) {
            cameraService.addFrameListener(cam.getId(), frameListener);
        }

        Label statusLbl = new Label(initiallyConnected ? "🟢 Connected" : "⚪ Disconnected");
        statusLbl.setStyle("-fx-text-fill: " + (initiallyConnected ? "#6ee7b7" : "#94a3b8") + "; -fx-font-size: 11px; -fx-font-weight: bold;");

        Button connectBtn = new Button(initiallyConnected ? "Disconnect" : "Connect");
        styleCamBtn(connectBtn, initiallyConnected ? "#ef4444" : "#10b981");

        // Keep card status synchronized if background stream initialization fails or disconnects
        Consumer<CameraEvent> eventListener = ev -> {
            if (ev == null || ev.getCamera() == null || !cam.getId().equals(ev.getCamera().getId())) {
                return;
            }
            if (ev.getActionType() == CameraEvent.ActionType.STATUS_CHANGED) {
                CameraStatus st = ev.getCamera().getStatus();
                Platform.runLater(() -> {
                    if (st == CameraStatus.ERROR) {
                        cameraService.removeFrameListener(cam.getId(), frameListener);
                        preview.setImage(null);
                        placeholder.setText(ev.getCamera().getLastErrorMessage() != null
                                ? "⚠️ " + ev.getCamera().getLastErrorMessage()
                                : "⚠️ Camera stream error");
                        placeholder.setWrapText(true);
                        placeholder.setStyle("-fx-text-fill: #f87171; -fx-font-size: 10.5px; -fx-padding: 8;");
                        placeholder.setVisible(true);
                        statusLbl.setText("⚠️ Error");
                        statusLbl.setStyle("-fx-text-fill: #f87171; -fx-font-size: 11px; -fx-font-weight: bold;");
                        connectBtn.setText("Connect");
                        connectBtn.setDisable(false);
                        styleCamBtn(connectBtn, "#10b981");
                    } else if (st == CameraStatus.DISCONNECTED) {
                        preview.setImage(null);
                        placeholder.setText("Camera disconnected");
                        placeholder.setStyle("-fx-text-fill: #64748b; -fx-font-size: 11px;");
                        placeholder.setVisible(true);
                        statusLbl.setText("⚪ Disconnected");
                        statusLbl.setStyle("-fx-text-fill: #94a3b8; -fx-font-size: 11px; -fx-font-weight: bold;");
                        connectBtn.setText("Connect");
                        connectBtn.setDisable(false);
                        styleCamBtn(connectBtn, "#10b981");
                    }
                });
            }
        };
        cameraService.addCameraEventListener(eventListener);

        connectBtn.setOnAction(e -> {
            boolean connected = cam.getStatus() == CameraStatus.STREAMING || cam.getStatus() == CameraStatus.RECORDING;
            if (connected) {
                cameraService.removeFrameListener(cam.getId(), frameListener);
                cameraService.disconnectCamera(cam.getId());
                placeholder.setText("Camera disconnected");
                placeholder.setStyle("-fx-text-fill: #64748b; -fx-font-size: 11px;");
                placeholder.setVisible(true);
                preview.setImage(null);
                statusLbl.setText("⚪ Disconnected");
                statusLbl.setStyle("-fx-text-fill: #94a3b8; -fx-font-size: 11px; -fx-font-weight: bold;");
                connectBtn.setText("Connect");
                styleCamBtn(connectBtn, "#10b981");
            } else {
                placeholder.setText("⏳ Starting video stream...");
                placeholder.setStyle("-fx-text-fill: #94a3b8; -fx-font-size: 11px;");
                placeholder.setVisible(true);
                statusLbl.setText("⏳ Connecting...");
                connectBtn.setDisable(true);
                cameraService.addFrameListener(cam.getId(), frameListener);
                cameraService.connectCamera(cam.getId()).whenComplete((ok, err) -> Platform.runLater(() -> {
                    connectBtn.setDisable(false);
                    if (Boolean.TRUE.equals(ok) && cam.getStatus() != CameraStatus.ERROR) {
                        if (isPtz && pixyService != null) {
                            Thread.ofVirtual().name("pixy-bind-card").start(() -> pixyService.bindToCamera(cam.getId()));
                        }
                        statusLbl.setText("🟢 Connected");
                        statusLbl.setStyle("-fx-text-fill: #6ee7b7; -fx-font-size: 11px; -fx-font-weight: bold;");
                        connectBtn.setText("Disconnect");
                        styleCamBtn(connectBtn, "#ef4444");
                    } else {
                        cameraService.removeFrameListener(cam.getId(), frameListener);
                        statusLbl.setText("⚠️ Connection failed");
                        statusLbl.setStyle("-fx-text-fill: #f87171; -fx-font-size: 11px; -fx-font-weight: bold;");
                    }
                }));
            }
        });

        Button expandBtn = new Button("🔍 Expand");
        styleCamBtn(expandBtn, "#38bdf8");
        expandBtn.setOnAction(e -> openExpandedViewer.run());

        Button snapBtn = new Button("📸");
        snapBtn.setTooltip(new Tooltip("Capture Snapshot"));
        styleCamBtn(snapBtn, "#6366f1");
        snapBtn.setOnAction(e -> Thread.ofVirtual().name("cam-card-snap").start(() -> {
            try {
                String path = cameraService.capturePhoto(cam.getId(), null);
                Platform.runLater(() -> statusLbl.setText(path != null ? "📸 Saved photo" : "Snapshot failed"));
            } catch (Exception ex) {
                Platform.runLater(() -> statusLbl.setText("Snapshot error"));
            }
        }));

        HBox actionRow = new HBox(6, connectBtn, expandBtn, snapBtn, statusLbl);
        actionRow.setAlignment(Pos.CENTER_LEFT);

        VBox body = new VBox(8, videoFrame, actionRow);

        // PTZ turning controls for cameras supporting gimbal movement
        if (isPtz && pixyService != null) {
            Button leftBtn = ptzBtn("◀", "Pan Left", () -> pixyService.stepPan(-10.0));
            Button upBtn = ptzBtn("▲", "Tilt Up", () -> pixyService.stepTilt(10.0));
            Button centerBtn = ptzBtn("🎯", "Center Camera", pixyService::centerCamera);
            Button downBtn = ptzBtn("▼", "Tilt Down", () -> pixyService.stepTilt(-10.0));
            Button rightBtn = ptzBtn("▶", "Pan Right", () -> pixyService.stepPan(10.0));
            HBox ptzRow = new HBox(6, new Label("PTZ:"), leftBtn, upBtn, centerBtn, downBtn, rightBtn);
            ptzRow.setAlignment(Pos.CENTER_LEFT);
            ((Label) ptzRow.getChildren().get(0)).setStyle("-fx-text-fill: #94a3b8; -fx-font-size: 11px; -fx-font-weight: bold;");
            body.getChildren().add(ptzRow);
        }

        return body;
    }

    /**
     * Creates a compact PTZ directional control button running asynchronously on a virtual thread.
     *
     * @param symbol  directional glyph
     * @param tooltip hover tooltip
     * @param action  PTZ command runnable
     * @return styled {@link Button}
     */
    private static Button ptzBtn(String symbol, String tooltip, Runnable action) {
        Button b = new Button(symbol);
        b.setTooltip(new Tooltip(tooltip));
        styleCamBtn(b, "#a78bfa");
        b.setOnAction(e -> Thread.ofVirtual().name("cam-card-ptz").start(action));
        return b;
    }

    /**
     * Applies compact accent button styling for camera device cards.
     *
     * @param btn      target button
     * @param hexColor accent hex color
     */
    private static void styleCamBtn(Button btn, String hexColor) {
        btn.setStyle("-fx-background-color: " + hexColor + "33; -fx-text-fill: #f8fafc; "
                + "-fx-border-color: " + hexColor + "88; -fx-border-radius: 6; -fx-background-radius: 6; "
                + "-fx-font-size: 11px; -fx-font-weight: bold; -fx-padding: 3 8; -fx-cursor: hand;");
    }

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(
                PluginDiagnosticProbe.of(
                        "camera_runtime",
                        "Universal Camera: Camera & Emeet Pixy Runtime",
                        PluginDiagnosticCategory.EXTERNAL,
                        "Verifies Universal Camera and Emeet Pixy PTZ services are initialized",
                        ctx -> {
                            UniversalCameraRuntime rt = UniversalCameraRuntime.getOrCreate(ctx);
                            int count = rt.getCameraService().getAllCameras().size();
                            return PluginDiagnosticResult.passed(
                                    "Universal Camera & Emeet Pixy services ready (" + count + " camera(s) cached)");
                        }
                )
        );
    }
}
