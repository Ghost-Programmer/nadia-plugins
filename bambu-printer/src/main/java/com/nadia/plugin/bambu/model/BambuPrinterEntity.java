package com.nadia.plugin.bambu.model;

/**
 * JPA entity representing a Bambu Lab 3D printer configuration and status entry.
 *
 * <p>Stores network address, credentials (access code, serial), hardware model,
 * and user notes for automated discovery and telemetry polling.</p>
 */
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
     * Sets the custom display name for this printer.
     *
     * @param name the printer display name
     */
    public void setName(String name) {
        this.name = name;
    }

    /**
     * Returns the network hostname or IP address of the printer.
     *
     * @return the network address
     */
    public String getHostname() {
        return hostname;
    }

    /**
     * Sets the network hostname or IP address of the printer.
     *
     * @param hostname the network address
     */
    public void setHostname(String hostname) {
        this.hostname = hostname;
    }

    /**
     * Returns the serial number of the printer.
     *
     * @return the device serial number
     */
    public String getSerial() {
        return serial;
    }

    /**
     * Sets the serial number of the printer.
     *
     * @param serial the device serial number
     */
    public void setSerial(String serial) {
        this.serial = serial;
    }

    /**
     * Returns the local MQTT access code used to authenticate with the printer.
     *
     * @return the access code
     */
    public String getAccessCode() {
        return accessCode;
    }

    /**
     * Sets the local MQTT access code used to authenticate with the printer.
     *
     * @param accessCode the access code
     */
    public void setAccessCode(String accessCode) {
        this.accessCode = accessCode;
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
     * Sets the printer model string.
     *
     * @param model the model name
     */
    public void setModel(String model) {
        this.model = model;
    }

    /**
     * Returns user-defined notes for this printer.
     *
     * @return the note content
     */
    public String getNote() {
        return note;
    }

    /**
     * Sets user-defined notes for this printer.
     *
     * @param note the note content
     */
    public void setNote(String note) {
        this.note = note;
    }

    /**
     * Checks if this printer is ignored from automated discovery and monitoring loops.
     *
     * @return {@code true} if ignored; {@code false} otherwise
     */
    public boolean isIgnored() {
        return ignored;
    }

    /**
     * Getter for boolean ignored flag for bean convention compatibility.
     *
     * @return {@code true} if ignored; {@code false} otherwise
     */
    public boolean getIgnored() {
        return ignored;
    }

    /**
     * Sets whether this printer is ignored from automated discovery and monitoring.
     *
     * @param ignored {@code true} to ignore, {@code false} to monitor
     */
    public void setIgnored(boolean ignored) {
        this.ignored = ignored;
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
