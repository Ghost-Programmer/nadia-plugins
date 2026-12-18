package com.nadia.plugin.network.model;

import java.time.LocalDateTime;

/**
 * Plugin-local model representing a Zero-Trust approved network subnet/gateway record.
 */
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

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getNetworkName() { return networkName; }
    public void setNetworkName(String networkName) { this.networkName = networkName; }
    public String getSubnet() { return subnet; }
    public void setSubnet(String subnet) { this.subnet = subnet; }
    public String getGatewayIp() { return gatewayIp; }
    public void setGatewayIp(String gatewayIp) { this.gatewayIp = gatewayIp; }
    public String getGatewayMac() { return gatewayMac; }
    public void setGatewayMac(String gatewayMac) { this.gatewayMac = gatewayMac; }
    public String getInterfaceName() { return interfaceName; }
    public void setInterfaceName(String interfaceName) { this.interfaceName = interfaceName; }
    public boolean isApproved() { return approved; }
    public void setApproved(boolean approved) { this.approved = approved; }
    public String getApprovedBy() { return approvedBy; }
    public void setApprovedBy(String approvedBy) { this.approvedBy = approvedBy; }
    public LocalDateTime getApprovedAt() { return approvedAt; }
    public void setApprovedAt(LocalDateTime approvedAt) { this.approvedAt = approvedAt; }
    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }
    public boolean isHasHueBridge() { return hasHueBridge; }
    public boolean hasHueBridge() { return hasHueBridge; }
    public void setHasHueBridge(boolean hasHueBridge) { this.hasHueBridge = hasHueBridge; }
    public String getHueBridgeIp() { return hueBridgeIp; }
    public void setHueBridgeIp(String hueBridgeIp) { this.hueBridgeIp = hueBridgeIp; }
    public String getHueBridgeId() { return hueBridgeId; }
    public void setHueBridgeId(String hueBridgeId) { this.hueBridgeId = hueBridgeId; }
}
