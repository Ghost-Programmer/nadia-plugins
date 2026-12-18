package com.nadia.plugin.camera;

import java.util.EventObject;

import com.nadia.plugin.camera.model.CameraDevice;

/**
 * Spring application event published during camera system lifecycle transitions.
 * <p>
 * Signals camera discovery completion, device connection/disconnection state changes,
 * photo snapshot saves, video recording milestones, and UI camera window open requests.
 * </p>
 */
public class CameraEvent extends EventObject {

    /**
     * Enumeration of camera event action types.
     */
    public enum ActionType {
        /** Camera device list discovered or refreshed. */
        DISCOVERY_UPDATED,

        /** Camera connected or disconnected. */
        STATUS_CHANGED,

        /** A still photo snapshot was captured and written to disk. */
        PHOTO_CAPTURED,

        /** Video recording started. */
        RECORDING_STARTED,

        /** Video recording stopped and finalized. */
        RECORDING_STOPPED,

        /** Request to open or focus the Camera Window in the desktop UI. */
        OPEN_VIEWER
    }

    /** Specific lifecycle action represented by this event. */
    private final ActionType actionType;

    /** Associated camera device metadata, or {@code null} if not bound to a single device. */
    private final CameraDevice camera;

    /** Output file path for captured photos or recordings, or {@code null} when inapplicable. */
    private final String filePath;

    /** Optional descriptive status or diagnostic message accompanying the event. */
    private final String message;

    /**
     * Constructs a basic camera event.
     *
     * @param source     event publisher
     * @param actionType event action type
     * @param camera     associated camera device (may be null)
     */
    public CameraEvent(Object source, ActionType actionType, CameraDevice camera) {
        this(source, actionType, camera, null, null);
    }

    /**
     * Constructs a camera event with file path and descriptive message.
     *
     * @param source     event publisher
     * @param actionType event action type
     * @param camera     associated camera device
     * @param filePath   output photo or video file path (if applicable)
     * @param message    status or informational message
     */
    public CameraEvent(Object source, ActionType actionType, CameraDevice camera, String filePath, String message) {
        super(source);
        this.actionType = actionType;
        this.camera = camera;
        this.filePath = filePath;
        this.message = message;
    }

    /**
     * Returns the event action type.
     *
     * @return action type
     */
    public ActionType getActionType() {
        return actionType;
    }

    /**
     * Returns the associated camera device.
     *
     * @return camera device or null
     */
    public CameraDevice getCamera() {
        return camera;
    }

    /**
     * Returns the generated file path (photo or video).
     *
     * @return file path or null
     */
    public String getFilePath() {
        return filePath;
    }

    /**
     * Returns the informational message.
     *
     * @return message or null
     */
    public String getMessage() {
        return message;
    }
}
