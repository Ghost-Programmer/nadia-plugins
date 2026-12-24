package com.nadia.plugin.bambu.model;


import lombok.Getter;
import lombok.Setter;
/**
 * JPA entity representing a Bambu Lab 3D printer configuration and status entry.
 *
 * <p>Stores network address, credentials (access code, serial), hardware model,
 * and user notes for automated discovery and telemetry polling.</p>
 */
@Getter
@Setter
public class BambuPrinterEntity {

    /** Friendly user-assigned display name for the printer. */
    private String name;

    /** Printer IPv4 address or network hostname serving as the natural primary key. */
            private String hostname;

    /** Unique Bambu Lab device serial number used for MQTT topic routing. */
    private String serial;

    /** Local LAN-mode MQTT authentication access code configured on the printer. */
    private String accessCode;

    /** Hardware model identifier (e.g., X1C, P1S, A1). */
    private String model;

    /** Optional user notes describing printer location, nozzle setup, or maintenance state. */
        private String note;

    /** Flag indicating whether discovery and telemetry polling should skip this printer. */
        private boolean ignored = false;

    /**
     * Default no-args constructor for JPA hydration.
     */
    public BambuPrinterEntity() {
    }

    /**
     * Constructs a printer entity with standard credentials and active polling status.
     *
     * @param name       the friendly display name for the printer
     * @param hostname   the IP address or network hostname (primary key)
     * @param serial     the serial number of the Bambu Lab printer
     * @param accessCode the local MQTT access code
     * @param model      the hardware model string (e.g., X1C, P1S, A1)
     * @param note       arbitrary user notes or physical location description
     */
    public BambuPrinterEntity(String name, String hostname, String serial, String accessCode, String model, String note) {
        this(name, hostname, serial, accessCode, model, note, false);
    }

    /**
     * Constructs a printer entity with explicit ignore status.
     *
     * @param name       the friendly display name for the printer
     * @param hostname   the IP address or network hostname (primary key)
     * @param serial     the serial number of the Bambu Lab printer
     * @param accessCode the local MQTT access code
     * @param model      the hardware model string (e.g., X1C, P1S, A1)
     * @param note       arbitrary user notes or physical location description
     * @param ignored    whether discovery/telemetry polling should bypass this printer
     */
    public BambuPrinterEntity(String name, String hostname, String serial, String accessCode, String model, String note, boolean ignored) {
        this.name = name;
        this.hostname = hostname;
        this.serial = serial;
        this.accessCode = accessCode;
        this.model = model;
        this.note = note;
        this.ignored = ignored;
    }

    /**
     * Returns the printer display name, falling back to model or hostname if unset.
     *
     * @return the friendly name, model name, or hostname
     */
    public String getName() {
        // Fall back through model then hostname when no custom display name is configured.
        return name != null && !name.isBlank() ? name : (model != null && !model.isBlank() ? model : hostname);
    }

    /**
     * Returns the printer model string, defaulting to generic model text if unset.
     *
     * @return the model name
     */
    public String getModel() {
        // Default to generic label when hardware model metadata has not been discovered yet.
        return model != null && !model.isBlank() ? model : "Bambu Lab Printer";
    }

    /**
     * Getter for boolean ignored flag for bean convention compatibility.
     *
     * @return {@code true} if ignored; {@code false} otherwise
     */
    public boolean isIgnored() {
        return ignored;
    }

    public boolean getIgnored() {
        return ignored;
    }

    /**
     * Returns a string representation of this printer including name, host, and ignore status.
     *
     * @return human-readable description
     */
    @Override
    public String toString() {
        // Surface host and ignore state alongside resolved display name for logs and UI pickers.
        return getName() + " (" + (hostname != null ? hostname : "No Host") + ")" + (ignored ? " [IGNORED]" : "");
    }
}
