package com.nadia.plugin.network.model;

import java.time.LocalDateTime;

/**
 * Plugin-local model representing an IEEE OUI MAC prefix to vendor mapping.
 */
public class MacVendorEntity {

    private String prefix;
    private String vendor;
    private LocalDateTime lastUpdated;

    public MacVendorEntity() {}

    public MacVendorEntity(String prefix, String vendor) {
        this.prefix = prefix != null ? prefix.trim().toUpperCase() : "";
        this.vendor = vendor != null ? vendor.trim() : "";
        this.lastUpdated = LocalDateTime.now();
    }

    public MacVendorEntity(String prefix, String vendor, LocalDateTime lastUpdated) {
        this(prefix, vendor);
        if (lastUpdated != null) this.lastUpdated = lastUpdated;
    }

    public String getPrefix() { return prefix; }
    public void setPrefix(String prefix) { this.prefix = prefix != null ? prefix.trim().toUpperCase() : ""; }
    public String getVendor() { return vendor; }
    public void setVendor(String vendor) { this.vendor = vendor != null ? vendor.trim() : ""; }
    public LocalDateTime getLastUpdated() { return lastUpdated != null ? lastUpdated : LocalDateTime.now(); }
    public void setLastUpdated(LocalDateTime lastUpdated) { this.lastUpdated = lastUpdated; }

    @Override
    public String toString() { return prefix + " -> " + vendor; }
}
