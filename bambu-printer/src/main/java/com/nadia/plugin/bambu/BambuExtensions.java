package com.nadia.plugin.bambu;

import com.nadia.app.plugin.api.NadiaBackgroundServiceExtension;
import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaUiExtension;
import com.nadia.app.plugin.api.PluginDeviceCardDescriptor;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import com.nadia.app.plugin.api.PluginDockableDescriptor;
import com.nadia.app.plugin.api.PluginScheduledTask;
import com.nadia.app.plugin.api.ui.FxUi;
import com.nadia.plugin.bambu.model.BambuPrinterEntity;
import com.nadia.plugin.bambu.service.BambuService;
import com.nadia.plugin.bambu.ui.BambuMonitorWindowView;
import eu.hansolo.tilesfx.Tile;
import eu.hansolo.tilesfx.TileBuilder;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.pf4j.Extension;
import pl.grzeslowski.jbambuapi.camera.TlsCamera;

import java.io.ByteArrayInputStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * PF4J UI, Background Inspection, and Diagnostic extensions for {@code bambu-printer},
 * contributing live per-printer 3D printer cards with full controls (Resume, Pause, Stop,
 * Chamber Light, temps, progress, refresh) directly onto Nadia's Smart Home &amp; Devices Hub.
 */
@Extension
public class BambuExtensions implements NadiaUiExtension, NadiaDiagnosticExtension, NadiaBackgroundServiceExtension {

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
        BambuRuntime rt = BambuRuntime.getOrCreate(context);
        return Optional.of(new PluginDockableDescriptor(
                BambuRuntime.DOCKABLE_ID,
                tr(context, "plugin.bambu.title", "⚙ Bambu 3D Printer Hub"),
                "center-right",
                () -> {
                    var printers = rt.getPrinterStore().findByIgnoredFalse();
                    String ip = printers.isEmpty() ? "" : printers.get(0).getHostname();
                    return new BambuMonitorWindowView(rt.getBambuService(), ip);
                }));
    }

    /**
     * Pushes one full-control device card per configured Bambu Lab 3D printer directly onto
     * Nadia's Smart Home &amp; Devices Hub.
     *
     * @param context host {@link NadiaPluginContext}
     * @return list of per-printer {@link PluginDeviceCardDescriptor} instances
     */
    @Override
    public List<PluginDeviceCardDescriptor> createDeviceCards(NadiaPluginContext context) {
        BambuRuntime rt = BambuRuntime.getOrCreate(context);
        List<BambuPrinterEntity> printers = rt.getPrinterStore().findByIgnoredFalse();

        List<PluginDeviceCardDescriptor> cards = new ArrayList<>();
        if (printers != null) {
            for (BambuPrinterEntity printer : printers) {
                String ip = printer.getHostname();
                String model = printer.getModel() != null && !printer.getModel().isBlank() ? printer.getModel() : "Bambu Lab";
                cards.add(new PluginDeviceCardDescriptor(
                        "bambu-3d-" + ip,
                        "⚙",
                        printer.getName(),
                        model + " • " + ip,
                        "3D Printers",
                        () -> build3dPrinterCardBody(context, rt.getBambuService(), printer)
                ));
            }
        }

        // Contribute the "+ Add 3D Printer" button directly to the Hub's top toolbar (not as a card)
        cards.add(new PluginDeviceCardDescriptor(
                "bambu-3d-add",
                "➕",
                "Add 3D Printer",
                "Connect a new Bambu Lab printer",
                "__HUB_ACTION__",
                () -> buildAdd3dPrinterToolbarButton(context, rt.getBambuService())
        ));
        return cards;
    }

    /**
     * Builds the {@code ➕ Add 3D Printer} toolbar button rendered in the Smart Home &amp; Devices
     * Hub header bar to launch the themed printer onboarding dialog.
     *
     * @param context      host {@link NadiaPluginContext} used to refresh the Hub after saving
     * @param bambuService Bambu printer service
     * @return styled JavaFX {@link Button}
     */
    private static Button buildAdd3dPrinterToolbarButton(NadiaPluginContext context, BambuService bambuService) {
        Button addBtn = new Button("➕ Add 3D Printer");
        addBtn.getStyleClass().add("settings-btn");
        addBtn.setTooltip(new Tooltip("Add a new Bambu Lab 3D printer (LAN Mode)"));
        addBtn.setStyle("-fx-background-color: -accent-color; -fx-text-fill: #ffffff; -fx-font-weight: bold; "
                + "-fx-background-radius: 6px; -fx-font-size: 11.5px; -fx-padding: 6 12; -fx-cursor: hand;");
        addBtn.setOnAction(e -> {
            Window owner = addBtn.getScene() != null ? addBtn.getScene().getWindow() : null;
            showPrinterConfigDialog(owner, addBtn.getScene(), context, bambuService, null);
        });
        return addBtn;
    }

    /**
     * Displays a themed modal dialog for adding or editing a Bambu Lab 3D printer configuration,
     * including LAN auto-discovery and live TLS MQTT connection testing.
     * On save, persists the printer via {@link BambuService#savePrinter(BambuPrinterEntity)} and
     * refreshes the Smart Home &amp; Devices Hub.
     *
     * @param owner           optional owner window
     * @param parentScene     parent scene for theme stylesheet inheritance
     * @param context         optional host plugin context for triggering a Hub refresh
     * @param bambuService    Bambu printer service
     * @param existingPrinter existing printer to pre-populate for editing, or {@code null} to add a new printer
     */
    private static void showPrinterConfigDialog(
            Window owner,
            javafx.scene.Scene parentScene,
            NadiaPluginContext context,
            BambuService bambuService,
            BambuPrinterEntity existingPrinter) {
        boolean isEdit = existingPrinter != null;
        String originalHost = isEdit ? existingPrinter.getHostname() : null;

        Dialog<BambuPrinterEntity> dialog = new Dialog<>();
        dialog.setTitle(isEdit ? "Edit 3D Printer" : "Add 3D Printer");
        dialog.setHeaderText(isEdit
                ? "Edit connection settings for " + existingPrinter.getName()
                : "Configure a new Bambu Lab 3D Printer (LAN Mode)");

        FxUi.configureDialog(dialog, owner, parentScene, "bambu-add-printer-dialog", null);

        ButtonType saveType = new ButtonType("Save Printer", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().setAll(saveType, ButtonType.CANCEL);

        TextField nameField = new TextField(isEdit && existingPrinter.getName() != null ? existingPrinter.getName() : "");
        nameField.getStyleClass().add("settings-input");
        nameField.setPromptText("e.g. Workshop X1C");

        TextField ipField = new TextField(isEdit && existingPrinter.getHostname() != null ? existingPrinter.getHostname() : "");
        ipField.getStyleClass().add("settings-input");
        ipField.setPromptText("e.g. 192.168.1.120");
        HBox.setHgrow(ipField, Priority.ALWAYS);

        TextField serialField = new TextField(isEdit && existingPrinter.getSerial() != null ? existingPrinter.getSerial() : "");
        serialField.getStyleClass().add("settings-input");
        serialField.setPromptText("Printer serial number (from screen)");

        PasswordField accessCodeField = new PasswordField();
        accessCodeField.getStyleClass().add("settings-input");
        if (isEdit && existingPrinter.getAccessCode() != null) {
            accessCodeField.setText(existingPrinter.getAccessCode());
        }
        accessCodeField.setPromptText("8-digit LAN access code");

        ComboBox<String> modelBox = new ComboBox<>();
        modelBox.getStyleClass().add("settings-choice-box");
        modelBox.setEditable(true);
        modelBox.getEditor().getStyleClass().add("settings-input");
        modelBox.getItems().addAll("X1C", "X1E", "P1S", "P1P", "A1", "A1 Mini", "H2D");
        modelBox.setValue(isEdit && existingPrinter.getModel() != null && !existingPrinter.getModel().isBlank()
                ? existingPrinter.getModel() : "X1C");
        modelBox.setMaxWidth(Double.MAX_VALUE);

        TextField noteField = new TextField(isEdit && existingPrinter.getNote() != null ? existingPrinter.getNote() : "");
        noteField.getStyleClass().add("settings-input");
        noteField.setPromptText("Optional notes (location, nozzle size)");

        Label statusLbl = new Label();
        statusLbl.setWrapText(true);
        statusLbl.setStyle("-fx-font-size: 11px; -fx-text-fill: -text-muted;");

        Button discoverBtn = new Button("🔍 Discover");
        discoverBtn.setStyle("-fx-background-color: #38bdf833; -fx-text-fill: #f8fafc; -fx-border-color: #38bdf888; "
                + "-fx-border-radius: 6px; -fx-background-radius: 6px; -fx-font-size: 11px; -fx-font-weight: bold; "
                + "-fx-padding: 6 10; -fx-cursor: hand;");
        discoverBtn.setOnAction(ev -> {
            discoverBtn.setDisable(true);
            statusLbl.setStyle("-fx-font-size: 11px; -fx-text-fill: #38bdf8;");
            statusLbl.setText("🔍 Scanning LAN for Bambu Lab 3D printers...");
            Thread.ofVirtual().name("bambu-hub-discover").start(() -> {
                List<Map<String, Object>> found = bambuService.discoverPrinters();
                Platform.runLater(() -> {
                    discoverBtn.setDisable(false);
                    if (found != null && !found.isEmpty()) {
                        Map<String, Object> first = found.get(0);
                        String ip = String.valueOf(first.getOrDefault("ip", first.getOrDefault("hostname", "")));
                        String serial = String.valueOf(first.getOrDefault("serial", ""));
                        String model = String.valueOf(first.getOrDefault("model", ""));
                        String name = String.valueOf(first.getOrDefault("name", ""));
                        if (!ip.isBlank()) ipField.setText(ip);
                        if (!serial.isBlank()) serialField.setText(serial);
                        if (!model.isBlank()) modelBox.setValue(model);
                        if (!name.isBlank() && nameField.getText().isBlank()) nameField.setText(name);
                        statusLbl.setStyle("-fx-font-size: 11px; -fx-text-fill: #6ee7b7;");
                        statusLbl.setText("✅ Found " + found.size() + " printer(s). Verify Access Code and click Save Printer.");
                    } else {
                        statusLbl.setStyle("-fx-font-size: 11px; -fx-text-fill: #fbbf24;");
                        statusLbl.setText("⚠ No printers auto-discovered. Enter IP, Serial, and Access Code manually.");
                    }
                });
            });
        });

        HBox ipRow = new HBox(8, ipField, discoverBtn);
        ipRow.setAlignment(Pos.CENTER_LEFT);

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(10);
        grid.add(dlgLabel("Printer Name:"), 0, 0);
        grid.add(nameField, 1, 0);
        grid.add(dlgLabel("IP / Hostname:*"), 0, 1);
        grid.add(ipRow, 1, 1);
        grid.add(dlgLabel("Serial Number:"), 0, 2);
        grid.add(serialField, 1, 2);
        grid.add(dlgLabel("LAN Access Code:"), 0, 3);
        grid.add(accessCodeField, 1, 3);
        grid.add(dlgLabel("Model:"), 0, 4);
        grid.add(modelBox, 1, 4);
        grid.add(dlgLabel("Notes:"), 0, 5);
        grid.add(noteField, 1, 5);
        GridPane.setHgrow(nameField, Priority.ALWAYS);
        GridPane.setHgrow(ipRow, Priority.ALWAYS);
        GridPane.setHgrow(serialField, Priority.ALWAYS);
        GridPane.setHgrow(accessCodeField, Priority.ALWAYS);
        GridPane.setHgrow(modelBox, Priority.ALWAYS);
        GridPane.setHgrow(noteField, Priority.ALWAYS);

        Button testConnBtn = new Button("📡 Test Connection");
        testConnBtn.setStyle("-fx-background-color: rgba(16, 185, 129, 0.22); -fx-text-fill: #6ee7b7; "
                + "-fx-border-color: rgba(16, 185, 129, 0.55); -fx-border-radius: 6px; -fx-background-radius: 6px; "
                + "-fx-font-size: 11.5px; -fx-font-weight: bold; -fx-padding: 6 12; -fx-cursor: hand;");
        testConnBtn.setOnAction(ev -> {
            String ip = ipField.getText().trim();
            if (ip.isEmpty()) {
                statusLbl.setStyle("-fx-font-size: 11px; -fx-text-fill: #fbbf24;");
                statusLbl.setText("⚠ Enter an IP address / hostname first.");
                return;
            }
            testConnBtn.setDisable(true);
            statusLbl.setStyle("-fx-font-size: 11px; -fx-text-fill: #38bdf8;");
            statusLbl.setText("⏳ Testing TLS MQTT connection to " + ip + "...");
            String serial = serialField.getText().trim();
            String code = accessCodeField.getText().trim();
            Thread.ofVirtual().name("bambu-test-conn").start(() -> {
                Map<String, Object> result = bambuService.testConnection(ip, serial, code);
                Platform.runLater(() -> {
                    testConnBtn.setDisable(false);
                    boolean ok = result != null && Boolean.TRUE.equals(result.get("success"));
                    String msg = result != null && result.get("message") != null
                            ? String.valueOf(result.get("message"))
                            : (ok ? "Connected successfully!" : "Connection failed.");
                    statusLbl.setStyle("-fx-font-size: 11px; -fx-font-weight: bold; -fx-text-fill: " + (ok ? "#6ee7b7;" : "#f87171;"));
                    statusLbl.setText((ok ? "✅ " : "❌ ") + msg);
                });
            });
        });

        HBox testRow = new HBox(10, testConnBtn, statusLbl);
        testRow.setAlignment(Pos.CENTER_LEFT);

        VBox content = new VBox(12, grid, testRow);
        content.setPadding(new Insets(14, 16, 10, 16));
        content.setPrefWidth(500);
        content.setStyle("-fx-background-color: -window-bg;");
        dialog.getDialogPane().setContent(content);

        // Disable Save until IP/hostname is entered
        javafx.scene.Node saveButtonNode = dialog.getDialogPane().lookupButton(saveType);
        if (saveButtonNode != null) {
            saveButtonNode.setDisable(ipField.getText() == null || ipField.getText().trim().isEmpty());
            ipField.textProperty().addListener((obs, o, n) ->
                    saveButtonNode.setDisable(n == null || n.trim().isEmpty()));
        }

        dialog.setResultConverter(btn -> {
            if (btn == saveType) {
                String ip = ipField.getText().trim();
                String model = modelBox.getEditor().getText() != null && !modelBox.getEditor().getText().isBlank()
                        ? modelBox.getEditor().getText().trim()
                        : (modelBox.getValue() != null ? modelBox.getValue().trim() : "Bambu Lab");
                String name = nameField.getText().trim().isEmpty() ? (model + " (" + ip + ")") : nameField.getText().trim();
                return new BambuPrinterEntity(
                        name,
                        ip,
                        serialField.getText().trim(),
                        accessCodeField.getText().trim(),
                        model,
                        noteField.getText().trim(),
                        false
                );
            }
            return null;
        });

        dialog.showAndWait().ifPresent(entity -> {
            // If hostname/IP changed during edit, remove the stale entry before saving the updated record
            if (isEdit && originalHost != null && !originalHost.equalsIgnoreCase(entity.getHostname())) {
                bambuService.deletePrinter(originalHost);
            }
            bambuService.savePrinter(entity);
            if (context != null) {
                context.requestDeviceHubRefresh();
            }
        });
    }

    /**
     * Creates a bold theme-aware label for the Add 3D Printer modal form.
     *
     * @param text label caption
     * @return styled {@link Label}
     */
    private static Label dlgLabel(String text) {
        Label lbl = new Label(text);
        lbl.setStyle("-fx-text-fill: -text-color; -fx-font-size: 12px; -fx-font-weight: bold;");
        return lbl;
    }

    /**
     * Builds an interactive 3D printer control card combining the 3D Printer Hub's TilesFX
     * telemetry dashboard ({@link BambuMonitorWindowView} tiles), live TLS chamber camera preview
     * with expandable viewer, and direct print controls (Resume, Pause, Stop, Chamber Light, Refresh).
     *
     * @param bambuService Bambu MQTT/control service
     * @param ip           target printer IP/hostname
     * @return JavaFX {@link VBox} card body
     */
    private static VBox build3dPrinterCardBody(
            NadiaPluginContext context, BambuService bambuService, BambuPrinterEntity printer) {
        String ip = printer.getHostname();
        // 1. Live Chamber Camera Feed (TLS port 6000) with Connect/Disconnect & Expand
        ImageView camPreview = new ImageView();
        camPreview.setFitWidth(295);
        camPreview.setFitHeight(156);
        camPreview.setPreserveRatio(true);

        Label camPlaceholder = new Label("📷 Chamber camera disconnected");
        camPlaceholder.setStyle("-fx-text-fill: #64748b; -fx-font-size: 11px;");

        StackPane camFrame = new StackPane(camPlaceholder, camPreview);
        camFrame.setPrefSize(295, 156);
        camFrame.setStyle("-fx-background-color: #0b1120; -fx-background-radius: 8; "
                + "-fx-border-color: #334155; -fx-border-radius: 8; -fx-cursor: hand;");

        AtomicReference<ImageView> expandedCamRef = new AtomicReference<>();
        AtomicBoolean camStreaming = new AtomicBoolean(false);
        AtomicReference<TlsCamera> activeCamRef = new AtomicReference<>();

        Runnable openExpandedCam = () -> {
            Stage stage = new Stage();
            stage.setTitle("📷 Bambu Chamber Camera — " + ip);
            ImageView largeView = new ImageView(camPreview.getImage());
            largeView.setPreserveRatio(true);
            largeView.fitWidthProperty().bind(stage.widthProperty().subtract(24));
            largeView.fitHeightProperty().bind(stage.heightProperty().subtract(48));
            expandedCamRef.set(largeView);

            BorderPane root = new BorderPane(new StackPane(largeView));
            root.setStyle("-fx-background-color: #020617;");
            stage.setScene(new Scene(root, 960, 600));
            stage.setOnCloseRequest(ev -> expandedCamRef.set(null));
            stage.show();
        };

        camFrame.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2) {
                openExpandedCam.run();
            }
        });

        Runnable stopCameraStream = () -> {
            camStreaming.set(false);
            TlsCamera oldCam = activeCamRef.getAndSet(null);
            if (oldCam != null) {
                Thread.ofVirtual().name("bambu-card-cam-close").start(() -> {
                    try {
                        oldCam.close();
                    } catch (Throwable _) {}
                });
            }
        };

        ToggleButton camBtn = new ToggleButton("📷 Camera");
        camBtn.setTooltip(new Tooltip("Connect / Disconnect live chamber camera stream"));
        camBtn.setStyle("-fx-background-color: #10b98133; -fx-text-fill: #f8fafc; -fx-border-color: #10b98188; "
                + "-fx-border-radius: 6; -fx-background-radius: 6; -fx-font-size: 11px; -fx-font-weight: bold; "
                + "-fx-padding: 3 8; -fx-cursor: hand;");

        camBtn.setOnAction(e -> {
            if (camBtn.isSelected()) {
                camBtn.setText("⏹ Camera");
                camBtn.setStyle("-fx-background-color: #ef444433; -fx-text-fill: #f8fafc; -fx-border-color: #ef444488; "
                        + "-fx-border-radius: 6; -fx-background-radius: 6; -fx-font-size: 11px; -fx-font-weight: bold; "
                        + "-fx-padding: 3 8; -fx-cursor: hand;");
                camPlaceholder.setText("⏳ Connecting to chamber camera...");
                camPlaceholder.setVisible(true);
                camStreaming.set(true);
                Thread.ofVirtual().name("bambu-card-cam-" + ip.replace(".", "_")).start(() -> {
                    TlsCamera cam = null;
                    try {
                        cam = bambuService.createCamera(ip, BambuService.DEFAULT_CAMERA_PORT);
                        if (cam == null) {
                            throw new IllegalStateException("Camera configuration unavailable (check serial/access code).");
                        }
                        activeCamRef.set(cam);
                        cam.connect();
                        for (byte[] jpeg : cam) {
                            if (!camStreaming.get()) break;
                            if (jpeg != null && jpeg.length > 0) {
                                Image img = new Image(new ByteArrayInputStream(jpeg));
                                Platform.runLater(() -> {
                                    camPlaceholder.setVisible(false);
                                    camPreview.setImage(img);
                                    ImageView large = expandedCamRef.get();
                                    if (large != null) {
                                        large.setImage(img);
                                    }
                                });
                            }
                        }
                    } catch (Throwable ex) {
                        if (camStreaming.get()) {
                            Platform.runLater(() -> {
                                camPlaceholder.setText("⚠ Camera unavailable: " + ex.getMessage());
                                camPlaceholder.setVisible(true);
                                camBtn.setSelected(false);
                                camBtn.setText("📷 Camera");
                                camBtn.setStyle("-fx-background-color: #10b98133; -fx-text-fill: #f8fafc; -fx-border-color: #10b98188; "
                                        + "-fx-border-radius: 6; -fx-background-radius: 6; -fx-font-size: 11px; -fx-font-weight: bold; "
                                        + "-fx-padding: 3 8; -fx-cursor: hand;");
                            });
                        }
                    } finally {
                        camStreaming.set(false);
                        if (cam != null) {
                            activeCamRef.compareAndSet(cam, null);
                            try {
                                cam.close();
                            } catch (Throwable _) {}
                        }
                    }
                });
            } else {
                stopCameraStream.run();
                camPreview.setImage(null);
                camPlaceholder.setText("📷 Chamber camera disconnected");
                camPlaceholder.setVisible(true);
                camBtn.setText("📷 Camera");
                camBtn.setStyle("-fx-background-color: #10b98133; -fx-text-fill: #f8fafc; -fx-border-color: #10b98188; "
                        + "-fx-border-radius: 6; -fx-background-radius: 6; -fx-font-size: 11px; -fx-font-weight: bold; "
                        + "-fx-padding: 3 8; -fx-cursor: hand;");
            }
        });

        Button expandCamBtn = printerBtn("🔍 Expand", "Expand Chamber Camera", "#38bdf8", openExpandedCam);
        HBox camBar = new HBox(6, camBtn, expandCamBtn);
        camBar.setAlignment(Pos.CENTER_LEFT);

        // 2. Compact TilesFX Telemetry Dashboard (same UI & metrics as BambuMonitorWindowView)
        Tile progressTile = TileBuilder.create()
                .skinType(Tile.SkinType.GAUGE)
                .prefSize(142, 134)
                .title("Print Progress")
                .unit("%")
                .minValue(0)
                .maxValue(100)
                .value(0)
                .valueColor(Color.web("#10b981"))
                .titleColor(Color.web("#94a3b8"))
                .build();

        Tile stateTile = TileBuilder.create()
                .skinType(Tile.SkinType.TEXT)
                .prefSize(145, 64)
                .title("CURRENT STATE")
                .text("Offline")
                .titleColor(Color.web("#fbbf24"))
                .build();

        Tile speedTile = TileBuilder.create()
                .skinType(Tile.SkinType.TEXT)
                .prefSize(145, 64)
                .title("SPEED MODE")
                .text("Standard")
                .titleColor(Color.web("#3b82f6"))
                .build();

        Tile nozzleTile = TileBuilder.create()
                .skinType(Tile.SkinType.NUMBER)
                .prefSize(142, 68)
                .title("NOZZLE TEMP")
                .unit("°C")
                .value(0)
                .text("Target: 0°C")
                .valueColor(Color.web("#f87171"))
                .titleColor(Color.web("#94a3b8"))
                .build();

        Tile bedTile = TileBuilder.create()
                .skinType(Tile.SkinType.NUMBER)
                .prefSize(145, 68)
                .title("BED TEMP")
                .unit("°C")
                .value(0)
                .text("Target: 0°C")
                .valueColor(Color.web("#f87171"))
                .titleColor(Color.web("#94a3b8"))
                .build();

        Tile etaTile = TileBuilder.create()
                .skinType(Tile.SkinType.TEXT)
                .prefSize(142, 58)
                .title("ESTIMATED ETA")
                .text("0m")
                .titleColor(Color.web("#10b981"))
                .build();

        Tile totalTimeTile = TileBuilder.create()
                .skinType(Tile.SkinType.TEXT)
                .prefSize(145, 58)
                .title("TOTAL TIME")
                .text("0m")
                .titleColor(Color.web("#cbd5e1"))
                .build();

        GridPane tilesGrid = new GridPane();
        tilesGrid.setHgap(8);
        tilesGrid.setVgap(8);
        tilesGrid.add(progressTile, 0, 0, 1, 2);
        tilesGrid.add(stateTile, 1, 0);
        tilesGrid.add(speedTile, 1, 1);
        tilesGrid.add(nozzleTile, 0, 2);
        tilesGrid.add(bedTile, 1, 2);
        tilesGrid.add(etaTile, 0, 3);
        tilesGrid.add(totalTimeTile, 1, 3);

        Label feedbackLbl = new Label("");
        feedbackLbl.setStyle("-fx-text-fill: #7dd3fc; -fx-font-size: 10.5px;");

        AtomicBoolean polling = new AtomicBoolean(false);
        Runnable refreshStats = () -> {
            if (!polling.compareAndSet(false, true)) return;
            Thread.ofVirtual().name("bambu-card-stats-" + ip.replace(".", "_")).start(() -> {
                try {
                    Map<String, Object> stats = bambuService.getPrinterStats(ip);
                    Platform.runLater(() -> {
                        if (stats == null || stats.isEmpty() || stats.containsKey("error")
                                || "error".equalsIgnoreCase(String.valueOf(stats.get("status")))) {
                            stateTile.setText("Offline");
                            return;
                        }
                        progressTile.setValue(toDouble(stats.getOrDefault("progress", stats.get("mc_percent"))));
                        stateTile.setText(String.valueOf(stats.getOrDefault("current_state",
                                stats.getOrDefault("gcode_state", "IDLE"))));
                        speedTile.setText(String.valueOf(stats.getOrDefault("speed_mode", "Standard")));
                        nozzleTile.setValue(toDouble(stats.getOrDefault("nozzle_temp", stats.get("nozzle_temper"))));
                        nozzleTile.setText("Target: " + (int) Math.round(toDouble(stats.get("nozzle_target_temp"))) + "°C");
                        bedTile.setValue(toDouble(stats.getOrDefault("bed_temp", stats.get("bed_temper"))));
                        bedTile.setText("Target: " + (int) Math.round(toDouble(stats.get("bed_target_temp"))) + "°C");
                        etaTile.setText(formatMinutes((int) Math.round(toDouble(stats.get("eta_minutes")))));
                        totalTimeTile.setText(formatMinutes((int) Math.round(toDouble(stats.get("total_time_minutes")))));
                    });
                } catch (Exception ex) {
                    Platform.runLater(() -> stateTile.setText("Offline"));
                } finally {
                    polling.set(false);
                }
            });
        };

        // 3. Direct Printer Controls
        Button resumeBtn = printerBtn("▶", "Resume Print", "#10b981", () -> {
            bambuService.resumePrintJob(ip);
            Platform.runLater(() -> feedbackLbl.setText("▶ Resume sent"));
        });
        Button pauseBtn = printerBtn("⏸", "Pause Print", "#f59e0b", () -> {
            bambuService.pausePrintJob(ip);
            Platform.runLater(() -> feedbackLbl.setText("⏸ Pause sent"));
        });
        Button stopBtn = printerBtn("⏹", "Stop Print", "#ef4444", () -> {
            bambuService.stopPrintJob(ip);
            Platform.runLater(() -> feedbackLbl.setText("⏹ Stop sent"));
        });

        ToggleButton lightBtn = new ToggleButton("💡 Light");
        lightBtn.setTooltip(new Tooltip("Toggle Chamber Light"));
        lightBtn.setStyle("-fx-background-color: #334155; -fx-text-fill: #f8fafc; -fx-font-size: 11px; "
                + "-fx-font-weight: bold; -fx-background-radius: 6; -fx-padding: 4 8; -fx-cursor: hand;");
        lightBtn.setOnAction(e -> {
            boolean on = lightBtn.isSelected();
            Thread.ofVirtual().name("bambu-card-light").start(() -> {
                bambuService.setChamberLight(ip, on);
                Platform.runLater(() -> feedbackLbl.setText(on ? "💡 Light ON" : "💡 Light OFF"));
            });
        });

        Button editBtn = new Button("✏ Edit");
        editBtn.setTooltip(new Tooltip("Edit printer connection settings"));
        editBtn.setStyle("-fx-background-color: #6366f133; -fx-text-fill: #f8fafc; "
                + "-fx-border-color: #6366f188; -fx-border-radius: 6; -fx-background-radius: 6; "
                + "-fx-font-size: 11px; -fx-font-weight: bold; -fx-padding: 4 9; -fx-cursor: hand;");
        editBtn.setOnAction(e -> {
            Window owner = editBtn.getScene() != null ? editBtn.getScene().getWindow() : null;
            showPrinterConfigDialog(owner, editBtn.getScene(), context, bambuService, printer);
        });

        Button refreshBtn = printerBtn("↻", "Refresh Telemetry", "#38bdf8", refreshStats);

        HBox controlsRow = new HBox(6, resumeBtn, pauseBtn, stopBtn, lightBtn, editBtn, refreshBtn);
        controlsRow.setAlignment(Pos.CENTER_LEFT);

        refreshStats.run();

        Timeline pollTimeline = new Timeline(new KeyFrame(javafx.util.Duration.seconds(30), ev -> refreshStats.run()));
        pollTimeline.setCycleCount(Timeline.INDEFINITE);
        pollTimeline.play();

        VBox cardBody = new VBox(8, camFrame, camBar, tilesGrid, controlsRow, feedbackLbl);
        cardBody.sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene == null) {
                pollTimeline.stop();
                stopCameraStream.run();
            }
        });
        return cardBody;
    }

    /**
     * Safely parses a numeric telemetry value to {@code double}, defaulting to {@code 0.0}.
     *
     * @param val raw map value
     * @return parsed double
     */
    private static double toDouble(Object val) {
        if (val instanceof Number n) return n.doubleValue();
        if (val == null) return 0.0;
        try {
            return Double.parseDouble(String.valueOf(val));
        } catch (Exception ignored) {
            return 0.0;
        }
    }

    /**
     * Formats a duration in minutes into a compact {@code Xh Ym} or {@code Ym} display string.
     *
     * @param minutes total minutes
     * @return formatted duration string
     */
    private static String formatMinutes(int minutes) {
        if (minutes <= 0) return "0m";
        int h = minutes / 60;
        int m = minutes % 60;
        return h > 0 ? (h + "h " + m + "m") : (m + "m");
    }

    /**
     * Creates an async printer control button.
     *
     * @param text     button label
     * @param tooltip  hover tooltip
     * @param hexColor accent hex color
     * @param action   background action
     * @return styled {@link Button}
     */
    private static Button printerBtn(String text, String tooltip, String hexColor, Runnable action) {
        Button b = new Button(text);
        b.setTooltip(new Tooltip(tooltip));
        b.setStyle("-fx-background-color: " + hexColor + "33; -fx-text-fill: #f8fafc; "
                + "-fx-border-color: " + hexColor + "88; -fx-border-radius: 6; -fx-background-radius: 6; "
                + "-fx-font-size: 11px; -fx-font-weight: bold; -fx-padding: 4 9; -fx-cursor: hand;");
        b.setOnAction(e -> Thread.ofVirtual().name("bambu-card-cmd").start(action));
        return b;
    }

    @Override
    public String getServiceName() {
        return "Bambu Lab 3D Print Inspection Watcher";
    }

    @Override
    public List<PluginScheduledTask> getScheduledTasks(NadiaPluginContext context) {
        return List.of(
                new PluginScheduledTask(
                        "bambu-print-inspection",
                        "Inspect active Bambu 3D prints via chamber camera",
                        Duration.ofMinutes(1),
                        () -> BambuRuntime.getOrCreate(context).getInspectionService().inspectActivePrints()
                )
        );
    }

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(
                PluginDiagnosticProbe.of(
                        "bambu_fleet",
                        "Bambu Lab: Configured 3D Printers",
                        PluginDiagnosticCategory.EXTERNAL,
                        "Verifies plugin-local Bambu Lab printer fleet configuration and error store",
                        ctx -> {
                            BambuRuntime rt = BambuRuntime.getOrCreate(ctx);
                            int count = rt.getPrinterStore().findByIgnoredFalse().size();
                            return PluginDiagnosticResult.passed("Bambu Lab runtime initialized (" + count + " active printer(s))");
                        }
                )
        );
    }
}
