package com.nadia.plugin.camera.model;

/**
 * Enumeration of camera operational and connection states.
 */
public enum CameraStatus {
    /** Camera is registered or discovered but stream is not active. */
    DISCONNECTED,

    /** Connection handshake or stream initialization in progress. */
    CONNECTING,

    /** Active live video stream delivering frames. */
    STREAMING,

    /** Active live video stream currently recording to disk. */
    RECORDING,

    /** Stream connection error, timeout, or device hardware fault. */
    ERROR
}
