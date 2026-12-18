package com.nadia.plugin.camera.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nadia.plugin.camera.CameraEvent;
import com.nadia.plugin.camera.model.*;
import org.bytedeco.javacv.Frame;
import org.bytedeco.javacv.Java2DFrameConverter;
import org.bytedeco.javacv.OpenCVFrameGrabber;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Core camera management service responsible for device discovery, stream lifecycle,
 * video recording, photo capture, and remote IP camera persistence.
 * <p>
 * Supports local USB/integrated webcams on Windows, Linux, and macOS via modern JavaCV / OpenCV native capture,
 * ONVIF discovery on local networks, Real-Time Streaming Protocol (RTSP), Motion JPEG (MJPEG) streams,
 * and HTTP snapshot polling cameras. Fully thread-safe with dynamic connect and disconnect while running.
 * </p>
 */
public interface CameraService {

    /**
     * Determines whether a Bambu Lab 3D printer model includes a built-in chamber/bed camera.
     * <p>
     * All supported Bambu Lab series (X1, X1C, X1E, P1S, P1P, A1, A1 mini, H2D) include a
     * TLS-accessible camera on port 6000 unless explicitly marked headless/no-camera.
     * </p>
     *
     * @param model the printer model string (may be null or blank)
     * @return {@code true} if the printer supports a camera feed
     */
    static boolean hasBambuCameraSupport(String model) {
        return CameraServiceImpl.hasBambuCameraSupport(model);
    }

    /**
     * Extracts the zero-based device index for local hardware capture devices.
     *
     * @param device the camera device model
     * @return the integer device index for native grabbers (e.g. 0 for default)
     */
    static int parseCameraDeviceIndex(CameraDevice device) {
        return CameraServiceImpl.parseCameraDeviceIndex(device);
    }

    /**
     * Injects the {@link BambuService} to synchronize Bambu 3D printer chamber cameras
     * with the unified camera registry and respond to printer configuration changes.
     *
     * @param bambuService the Bambu 3D printer service
     */
    /**
     * Returns the associated {@link BambuService}, if configured.
     *
     * @return the Bambu 3D printer service, or {@code null}
     */
    /**
     * Checks whether the current network environment is approved for camera discovery and streaming.
     *
     * @param target the target camera IP address or hostname, or null to check current network approval
     * @return true if permitted under Zero-Trust policy, false if unapproved
     */
    boolean isNetworkApprovedFor(String target);

    /**
     * Extracts the target hostname or IP address from a camera device if it connects over the network.
     *
     * @param device the camera device model
     * @return target host IP/domain or null if local hardware
     */
    String extractTargetHost(CameraDevice device);

    /**
     * Returns the canonical photo captures directory path ({@code ~/.nadia/captures/photos}).
     *
     * @return {@link Path} pointing to the photo captures directory
     */
    Path getPhotosDir();

    /**
     * Returns the canonical video captures directory path ({@code ~/.nadia/captures/videos}).
     *
     * @return {@link Path} pointing to the video captures directory
     */
    Path getVideosDir();

    /**
     * Triggers asynchronous discovery of local attached cameras, network/ONVIF cameras,
     * and Bambu 3D printer chamber cameras.
     *
     * @return CompletableFuture completing with the list of all available cameras
     */
    CompletableFuture<List<CameraDevice>> discoverCamerasAsync();

    /**
     * Synchronously returns all registered camera devices, synchronizing configured
     * Bambu 3D printer chamber cameras first.
     *
     * @return list of registered camera devices
     */
    List<CameraDevice> getAllCameras();

    /**
     * Retrieves a camera device by unique identifier.
     *
     * @param cameraId camera identifier
     * @return Optional containing the camera device if found
     */
    Optional<CameraDevice> getCamera(String cameraId);

    /**
     * Discovers local cameras attached to the operating system (Windows, Linux, macOS).
     * Enumerate devices via OS PnP and device filesystem mappings.
     */
    void discoverLocalCameras();

    /**
     * Discovers ONVIF IP Cameras across the local network subnet via WS-Discovery UDP multicast.
     */
    void discoverOnvifCameras();

    /**
     * Synchronizes configured and/or LAN-discovered Bambu 3D printers that have cameras
     * into the unified camera registry as {@link CameraType#BAMBU_3D_PRINTER} devices.
     *
     * @param includeLanDiscovery {@code true} to also execute a fast UDP SSDP LAN probe via {@link BambuService#discoverPrinters()}
     */
    void discoverBambuPrinterCameras(boolean includeLanDiscovery);

    /**
     * Toggles the internal chamber LED light on a Bambu 3D printer associated with the specified camera ID.
     *
     * @param cameraId the camera identifier (e.g., {@code "cam-bambu-192-168-1-50"})
     * @param on       {@code true} to turn the chamber light on, {@code false} to turn it off
     * @return {@code true} if the MQTT command was dispatched to the printer
     */
    boolean setBambuChamberLight(String cameraId, boolean on);

    /**
     * Resolves the registered {@link CameraDevice} corresponding to a Bambu 3D printer IP address,
     * refreshing configured Bambu printer cameras if necessary.
     *
     * @param printerIp the IPv4 address or hostname of the Bambu 3D printer
     * @return {@link Optional} containing the printer's {@link CameraDevice}, if found
     */
    Optional<CameraDevice> getBambuCameraForPrinter(String printerIp);

    /**
     * Registers a remote or custom IP camera (MJPEG, RTSP, Snapshot HTTP, or ONVIF) and persists it.
     *
     * @param name      friendly display name
     * @param hostOrIp  hostname or IP address (e.g. "192.168.1.105" or "camera.myoffice.com")
     * @param port      port number (e.g. 554, 8080, 80)
     * @param protocol  protocol type (MJPEG, RTSP, SNAPSHOT_HTTP, ONVIF)
     * @param path      stream path (e.g. "/video.mjpg", "/live", "/shot.jpg")
     * @param username  optional authentication username
     * @param password  optional authentication password
     * @return the newly registered {@link CameraDevice}
     */
    CameraDevice registerRemoteCamera(String name, String hostOrIp, int port, CameraType protocol, String path, String username, String password);

    /**
     * Removes a camera from the registry.
     *
     * @param cameraId unique camera identifier
     * @return {@code true} if camera was removed, {@code false} if not found
     */
    boolean removeCamera(String cameraId);

    /**
     * Connects to a camera and starts continuous background frame acquisition.
     *
     * @param cameraId unique camera identifier
     * @return CompletableFuture completing with connection success boolean
     */
    CompletableFuture<Boolean> connectCamera(String cameraId);

    /**
     * Disconnects from a camera, stopping stream decoding and halting active video recording.
     *
     * @param cameraId unique camera identifier
     */
    void disconnectCamera(String cameraId);

    /**
     * Captures a high-resolution still photo snapshot from the camera and saves it to disk.
     *
     * @param cameraId unique camera identifier
     * @param customPath optional custom destination file path (null for default `./captures/photos/`)
     * @return file path of saved photo
     * @throws IOException if capture or file write fails
     */
    String capturePhoto(String cameraId, String customPath) throws IOException;

    /**
     * Starts recording the live camera video stream to disk.
     *
     * @param cameraId unique camera identifier
     * @param customPath optional custom destination file path
     * @return target recording file path
     * @throws IOException if video file cannot be opened
     */
    String startVideoRecording(String cameraId, String customPath) throws IOException;

    /**
     * Stops video recording for the specified camera and finalizes the video file.
     *
     * @param cameraId unique camera identifier
     * @return recording summary details JSON or string
     */
    String stopVideoRecording(String cameraId);

    /**
     * Registers a listener callback invoked when new video frames arrive from a camera.
     *
     * @param cameraId unique camera identifier
     * @param listener frame consumer callback
     */
    void addFrameListener(String cameraId, Consumer<CameraFrame> listener);

    /**
     * Removes a frame listener callback.
     *
     * @param cameraId unique camera identifier
     * @param listener frame consumer callback
     */
    void removeFrameListener(String cameraId, Consumer<CameraFrame> listener);

    /**
     * Registers a listener callback invoked when camera lifecycle events occur.
     *
     * @param listener camera event consumer callback
     */
    void addCameraEventListener(Consumer<CameraEvent> listener);

    /**
     * Unregisters a camera lifecycle event listener.
     *
     * @param listener camera event consumer callback
     */
    void removeCameraEventListener(Consumer<CameraEvent> listener);
}
