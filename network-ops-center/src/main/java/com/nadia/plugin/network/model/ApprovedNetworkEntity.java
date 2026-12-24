package com.nadia.plugin.network.model;


import lombok.Getter;
import lombok.Setter;
import java.time.LocalDateTime;

/**
 * Plugin-local model representing a Zero-Trust approved network subnet/gateway record.
 */
@Getter
@Setter
public class ApprovedNetworkEntity {

    private Long id;
    private String networkName;
    private String subnet;
    private String gatewayIp;
    private String gatewayMac;
    private String interfaceName;
    private boolean approved = true;
    private String approvedBy;
    private LocalDateTime approvedAt;
    private String notes;
    private boolean hasHueBridge;
    private String hueBridgeIp;
    private String hueBridgeId;

    public ApprovedNetworkEntity() {}

    public ApprovedNetworkEntity(String networkName, String subnet, String gatewayIp, String gatewayMac,
                                 String interfaceName, boolean approved, String approvedBy,
                                 LocalDateTime approvedAt, String notes) {
        this.networkName = networkName;
        this.subnet = subnet;
        this.gatewayIp = gatewayIp;
        this.gatewayMac = gatewayMac;
        this.interfaceName = interfaceName;
        this.approved = approved;
        this.approvedBy = approvedBy;
        this.approvedAt = approvedAt;
        this.notes = notes;
    }

    public ApprovedNetworkEntity(String networkName, String subnet, String gatewayIp, String gatewayMac,
                                 String interfaceName, boolean approved, String approvedBy,
                                 LocalDateTime approvedAt, String notes,
                                 boolean hasHueBridge, String hueBridgeIp, String hueBridgeId) {
        this(networkName, subnet, gatewayIp, gatewayMac, interfaceName, approved, approvedBy, approvedAt, notes);
        this.hasHueBridge = hasHueBridge;
        this.hueBridgeIp = hueBridgeIp;
        this.hueBridgeId = hueBridgeId;
    }

    public boolean hasHueBridge() { return hasHueBridge; }
}
