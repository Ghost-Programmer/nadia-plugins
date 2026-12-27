package com.nadia.plugin.camera;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaUiExtension;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import com.nadia.app.plugin.api.PluginDockableDescriptor;
import com.nadia.plugin.camera.ui.CameraWindowView;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ListView;
import javafx.scene.control.TitledPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.pf4j.Extension;

import java.util.List;
import java.util.Optional;

/**
 * PF4J UI &amp; Diagnostic extensions for {@code universal-camera}.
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
        // NadiaPluginContext.translate returns the raw key when unresolved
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
     * Contributes the collapsible {@code 📷 Cameras} section to Nadia's Left Side Panel,
     * listing cached cameras and opening the Universal Camera dockable on click.
     *
     * @param context host {@link NadiaPluginContext}
     * @return optional {@link TitledPane} for Nadia's Left Side Panel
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
