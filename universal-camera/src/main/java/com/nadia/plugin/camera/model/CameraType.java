package com.nadia.plugin.camera.model;

/**
 * Enumeration of camera hardware and streaming protocol types.
 */
public enum CameraType {
    /** Local USB webcam attached via USB interface. */
    LOCAL_USB,

    /** Integrated system webcam (e.g. laptop built-in camera or IR sensor). */
    LOCAL_INTEGRATED,

    /** Network IP camera streaming Motion JPEG over HTTP. */
    IP_CAMERA_MJPEG,

    /** Network IP camera streaming Real Time Streaming Protocol (RTSP / RTP). */
    IP_CAMERA_RTSP,

    /** Network IP camera providing periodic HTTP/HTTPS JPEG snapshots. */
    IP_CAMERA_SNAPSHOT_HTTP,

    /** Network IP camera discovered via ONVIF (WS-Discovery) profile. */
    ONVIF,

    /** Bambu Lab 3D printer chamber camera streaming over TLS (port 6000) via JBambuAPI. */
    BAMBU_3D_PRINTER
}
