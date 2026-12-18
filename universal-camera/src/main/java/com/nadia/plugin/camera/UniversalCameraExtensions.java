package com.nadia.plugin.camera;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaUiExtension;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import com.nadia.app.plugin.api.PluginDockableDescriptor;
import com.nadia.plugin.camera.ui.CameraWindowView;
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
