package com.nadia.plugin.camera;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.plugin.camera.service.CameraService;
import com.nadia.plugin.camera.service.CameraServiceImpl;
import com.nadia.plugin.camera.service.EmeetPixyService;
import com.nadia.plugin.camera.service.EmeetPixyServiceImpl;

/**
 * Shared singleton runtime holder for {@code universal-camera}.
 */
public final class UniversalCameraRuntime {

    public static final String DOCKABLE_ID = "camera";

    private static volatile UniversalCameraRuntime instance;

    private final NadiaPluginContext context;
    private final CameraService cameraService;
    private final EmeetPixyService emeetPixyService;

    private UniversalCameraRuntime(NadiaPluginContext context) {
        this.context = context;
        this.cameraService = new CameraServiceImpl(context);
        this.emeetPixyService = new EmeetPixyServiceImpl(cameraService, context);
        // Kick off OS + ONVIF camera discovery immediately and push updated cards to the Hub
        this.cameraService.discoverCamerasAsync().thenRun(() -> {
            if (context != null) {
                context.requestDeviceHubRefresh();
            }
        });
    }

    public static synchronized UniversalCameraRuntime getOrCreate(NadiaPluginContext context) {
        if (instance == null) {
            instance = new UniversalCameraRuntime(context);
        }
        return instance;
    }

    public static synchronized void shutdownCurrent() {
        if (instance != null) {
            try {
                for (var cam : instance.cameraService.getAllCameras()) {
                    instance.cameraService.disconnectCamera(cam.getId());
                }
            } catch (Exception _) {}
            instance = null;
        }
    }

    public NadiaPluginContext getContext() {
        return context;
    }

    public CameraService getCameraService() {
        return cameraService;
    }

    public EmeetPixyService getEmeetPixyService() {
        return emeetPixyService;
    }
}
