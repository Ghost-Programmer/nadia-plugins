package com.nadia.plugin.network.service;

import com.nadia.plugin.network.model.ApprovedNetworkEntity;
import com.nadia.plugin.network.model.MacVendorEntity;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.apache.commons.net.whois.WhoisClient;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.SocketException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Service providing network scanning, hardware MAC resolution, vendor lookups,
 * port probing, WHOIS lookups, trace routing, and 2D/3D printer discovery.
 */
public interface NetworkScannerService {

    /**
     * Represents a network device discovered during scanning.
     *
     * @param ip     the IP address of the device
     * @param mac    the normalized MAC address
     * @param name   the resolved hostname or friendly device name
     * @param type   the inferred device category/type
     * @param vendor the hardware manufacturer vendor name
     */
    public record Device(String ip, String mac, String name, String type, String vendor) {
        /**
         * Secondary constructor defaulting the vendor to "Unknown".
         *
         * @param ip   the IP address
         * @param mac  the MAC address
         * @param name the device name
         * @param type the device type
         */
        public Device(String ip, String mac, String name, String type) {
            this(ip, mac, name, type, "Unknown");
        }
    }

    /**
     * Live metrics and state snapshot of a network or 3D printer.
     *
     * @param isPrinting        true if actively printing
     * @param printState        the high-level print state (e.g., PRINTING, IDLE, ERROR)
     * @param stateMessage      the descriptive human-readable state message
     * @param queuedJobs        number of queued print jobs
     * @param progressPercent   print completion percentage
     * @param remainingTime     estimated remaining print duration
     * @param currentJobOrFile  name of the active print job or gcode file
     * @param nozzleTemp        current 3D printer nozzle temperature in degrees Celsius
     * @param bedTemp           current 3D printer heated bed temperature in degrees Celsius
     * @param inkOrTonerLevels  map of supply marker names to remaining percentage levels
     * @param warningsOrAlerts  list of active alert or warning messages
     */
    public record PrinterStats(
            boolean isPrinting,
            String printState,            // "PRINTING", "IDLE", "PAUSED", "STOPPED", "ERROR", "OFFLINE"
            String stateMessage,          // "Printing document", "Ready", "Out of Paper", etc.
            Integer queuedJobs,           // Queued print jobs count
            Integer progressPercent,      // e.g. 75% for 3D printer
            String remainingTime,         // e.g. "35 mins" for 3D printer
            String currentJobOrFile,      // e.g. "Document.pdf" or "benchy.gcode"
            Double nozzleTemp,            // 3D printer nozzle temp
            Double bedTemp,               // 3D printer bed temp
            Map<String, Integer> inkOrTonerLevels, // {"Black Toner": 85, "Cyan": 60, ...}
            List<String> warningsOrAlerts // ["Low Toner", "Door Open", "Paper Jam"]
    ) {}

    /**
     * Discovered printer service attributes, capabilities, and telemetry.
     *
     * @param ip             the IP address
     * @param mac            the MAC address
     * @param name           the friendly printer name
     * @param printerType    the category ("2D Network Printer" or "3D Printer")
     * @param vendor         the manufacturer vendor name
     * @param openPorts      list of open printer-related TCP ports
     * @param protocols      supported protocols detected (IPP, RAW, LPD, MQTT)
     * @param modelOrDetails detailed make and model string
     * @param stats          real-time operational statistics
     */
    public record PrinterServiceInfo(
            String ip,
            String mac,
            String name,
            String printerType,         // "2D Network Printer" or "3D Printer"
            String vendor,
            List<Integer> openPorts,     // [631, 9100, 515] or [8883]
            List<String> protocols,     // ["IPP (Port 631)", "JetDirect/RAW (Port 9100)", "LPD (Port 515)", "mDNS", "Bambu MQTT"]
            String modelOrDetails,
            PrinterStats stats
    ) {}

    /**
     * Overall local network configuration and discovered node topology.
     *
     * @param gatewayIp  default gateway IP address
     * @param dnsServers list of configured DNS server IP addresses
     * @param localIp    local IP address of the host machine
     * @param devices    list of all active devices discovered on the subnet
     */
    public record NetworkTopology(String gatewayIp, List<String> dnsServers, String localIp, List<Device> devices) {
    }

    /**
     * Detailed diagnostic information for a specific host node.
     *
     * @param ip        target IP address
     * @param hostname  resolved reverse DNS hostname
     * @param pingTime  round-trip ping latency or reachability status
     * @param extraInfo supplemental diagnostic details
     */
    public record NodeDetails(String ip, String hostname, String pingTime, String extraInfo) {
    }

    /**
     * Result of a TCP port connectivity check.
     *
     * @param port   the probed port number
     * @param isOpen true if the port accepted TCP connection
     */
    public record PortResult(int port, boolean isOpen) {
    }

    /**
     * Geographical coordinates and location information for an IP address.
     *
     * @param lat     latitude coordinate
     * @param lon     longitude coordinate
     * @param city    city name
     * @param country country name
     */
    public record GeoLocation(double lat, double lon, String city, String country) {
    }

    /**
     * Diagnostic summary of the local network interface and gateway environment.
     *
     * @param localIp       the host IP address
     * @param gatewayIp     the default gateway IP address
     * @param gatewayMac    the hardware MAC address of the default gateway
     * @param subnetPrefix  the CIDR subnet prefix (e.g. 192.168.1.0/24)
     * @param dnsServers    list of configured DNS nameservers
     * @param interfaceName the network interface name
     * @param isApproved    whether this network is approved for scanning
     * @param hasHueBridge  whether a Philips Hue Bridge is detected on this network
     * @param hueBridgeIp   the IP address of the Philips Hue Bridge
     * @param hueBridgeId   the unique hardware ID of the Philips Hue Bridge
     */
    public record CurrentNetwork(
            String localIp,
            String gatewayIp,
            String gatewayMac,
            String subnetPrefix,
            List<String> dnsServers,
            String interfaceName,
            boolean isApproved,
            boolean hasHueBridge,
            String hueBridgeIp,
            String hueBridgeId
    ) {
        /**
         * Indicates whether an active local network connection is present.
         *
         * @return {@code true} if a valid local IP, gateway, and subnet prefix are detected
         */
        public boolean isConnected() {
            return localIp != null && !localIp.equalsIgnoreCase("Unknown")
                    && !localIp.startsWith("127.")
                    && gatewayIp != null && !gatewayIp.equalsIgnoreCase("Unknown")
                    && subnetPrefix != null && !subnetPrefix.equalsIgnoreCase("Unknown");
        }

        /**
         * Backward-compatible constructor defaulting Philips Hue Bridge attributes.
         *
         * @param localIp       the host IP address
         * @param gatewayIp     the default gateway IP address
         * @param gatewayMac    the gateway MAC address
         * @param subnetPrefix  the CIDR subnet prefix
         * @param dnsServers    the DNS servers
         * @param interfaceName the interface name
         * @param isApproved    approval state
         */
        public CurrentNetwork(String localIp, String gatewayIp, String gatewayMac,
                              String subnetPrefix, List<String> dnsServers,
                              String interfaceName, boolean isApproved) {
            this(localIp, gatewayIp, gatewayMac, subnetPrefix, dnsServers, interfaceName, isApproved, false, null, null);
        }
    }

    /**
     * Normalizes a raw MAC address string into uppercase hyphen-separated 6-byte hex format (e.g. 00-11-22-33-44-55).
     *
     * @param rawMac the raw MAC address string
     * @return the normalized MAC address or "Unknown"
     */
    static String normalizeMacAddress(String rawMac) {
        return NetworkScannerServiceImpl.normalizeMacAddress(rawMac);
    }

    /**
     * Builds binary payload for an IPP Get-Printer-Attributes request (RFC 8011).
     *
     * @param printerUri the IPP printer URI (e.g. ipp://192.168.1.50:631/ipp/print)
     * @return binary byte array representing the serialized IPP request
     */
    static byte[] buildIppGetAttributesRequest(String printerUri) {
        return NetworkScannerServiceImpl.buildIppGetAttributesRequest(printerUri);
    }

    /**
     * Parses binary response data returned from an IPP Get-Printer-Attributes call.
     *
     * @param data binary response payload
     * @return map of attribute names to parsed object value lists
     */
    static Map<String, List<Object>> parseIppResponse(byte[] data) {
        return NetworkScannerServiceImpl.parseIppResponse(data);
    }

    /**
     * Setter injection for {@link PhilipsHueService} with lazy resolution to prevent circular dependencies.
     *
     * @param hueService the Philips Hue service instance
     */
    /**
     * Retrieves the configured Philips Hue smart lighting service if available.
     *
     * @return the Philips Hue service instance, or {@code null}
     */
    /**
     * Inspects local network interfaces and routing configuration to detect current network attributes
     * without initiating active subnet ping sweeps or port audits. Uses cached status within a 10-second TTL.
     *
     * @return the resolved {@link CurrentNetwork} summary and permission status
     */
    CurrentNetwork detectCurrentNetwork();

    /**
     * Inspects local network interfaces and routing configuration to detect current network attributes,
     * optionally forcing a live re-probe bypassing the cache.
     *
     * @param forceRefresh whether to bypass the in-memory cache
     * @return the resolved {@link CurrentNetwork} summary and permission status
     */
    CurrentNetwork detectCurrentNetwork(boolean forceRefresh);

    /**
     * Checks if the active local network has permission to be scanned.
     *
     * @return {@code true} if authorized, {@code false} otherwise
     */
    boolean isCurrentNetworkApproved();

    /**
     * Verifies if a given subnet prefix or gateway MAC address is approved for scanning.
     *
     * @param subnet     the CIDR subnet prefix (e.g. "192.168.1.0/24")
     * @param gatewayMac the hardware MAC address of the default gateway router
     * @return {@code true} if authorized, {@code false} otherwise
     */
    boolean isNetworkPermitted(String subnet, String gatewayMac);

    /**
     * Checks if a target host IP or subnet is permitted for active scanning and probes under Zero-Trust policy.
     *
     * @param target the target host IP or subnet
     * @return {@code true} if authorized, {@code false} if unapproved
     */
    boolean isTargetPermitted(String target);

    /**
     * Authorizes and persists an approved network record into the database and active memory cache.
     * Auto-detects whether a Philips Hue Bridge is present on the subnet from the lighting service.
     *
     * @param subnet        the CIDR subnet prefix
     * @param gatewayIp     the default gateway IP address
     * @param gatewayMac    the hardware MAC address of the gateway
     * @param networkName   a friendly display name for the network
     * @param approvedBy    identity of the user or staff granting approval
     * @param notes         audit notes or description
     * @return the saved {@link ApprovedNetworkEntity}
     * @throws IllegalArgumentException if no active network subnet or gateway is detected
     */
    ApprovedNetworkEntity approveNetwork(String subnet, String gatewayIp, String gatewayMac, String networkName, String approvedBy, String notes);

    /**
     * Authorizes and persists an approved network record with explicit Philips Hue Bridge metadata.
     *
     * @param subnet        the CIDR subnet prefix
     * @param gatewayIp     the default gateway IP address
     * @param gatewayMac    the hardware MAC address of the gateway
     * @param networkName   a friendly display name for the network
     * @param approvedBy    identity of the user or staff granting approval
     * @param notes         audit notes or description
     * @param hasHueBridge  whether a Philips Hue Bridge is present
     * @param hueBridgeIp   the IP address of the Philips Hue Bridge
     * @param hueBridgeId   the unique ID of the Philips Hue Bridge
     * @return the saved {@link ApprovedNetworkEntity}
     * @throws IllegalArgumentException if no active network subnet or gateway is detected
     */
    ApprovedNetworkEntity approveNetwork(String subnet, String gatewayIp, String gatewayMac, String networkName, String approvedBy, String notes, boolean hasHueBridge, String hueBridgeIp, String hueBridgeId);

    /**
     * Revokes scanning permission for a previously approved network.
     *
     * @param id the entity ID of the approved network
     * @return {@code true} if successfully revoked, {@code false} otherwise
     */
    boolean revokeNetworkApproval(Long id);

    /**
     * Retrieves all approved networks recorded in the database or active memory.
     *
     * @return list of {@link ApprovedNetworkEntity} records
     */
    List<ApprovedNetworkEntity> getApprovedNetworks();

    /**
     * Scans local network interfaces, gateway, DNS servers, and discovers active subnet devices.
     * If the current network is not permitted for scanning, skips the subnet sweep and returns a safe baseline.
     *
     * @return the assembled {@link NetworkTopology}
     */
    NetworkTopology scanInfo();

    /**
     * Looks up the local machine's MAC Address for a given IP or active network adapter.
     *
     * @param localIp target local IP address or "Unknown"
     * @return normalized MAC address string, or "Unknown"
     */
    String getLocalMacAddress(String localIp);

    /**
     * Looks up the MAC address for a target IP address (local host or ARP cache).
     *
     * @param ip the IP address to resolve
     * @return the resolved MAC address or "Unknown"
     */
    String getMacAddress(String ip);

    /**
     * Looks up the hardware manufacturer / vendor for a given MAC address.
     * Uses in-memory cache, PostgreSQL mac_vendor table, and fallback REST APIs.
     *
     * @param mac the MAC address string
     * @return the vendor name or "Unknown"
     */
    String lookupMacVendor(String mac);

    /**
     * Downloads the latest Nmap MAC prefixes database and synchronizes the PostgreSQL mac_vendor table.
     *
     * @return map containing sync status, counts, and elapsed duration
     */
    Map<String, Object> syncMacPrefixesDatabase();

    /**
     * Executes a traceroute to the specified target IP address and returns hop IP addresses.
     *
     * @param targetIp the destination IP address
     * @return list of intermediate hop IP addresses
     */
    List<String> traceRoute(String targetIp);

    /**
     * Scans and returns all active devices on the local network.
     *
     * @return list of active {@link Device} instances
     */
    List<Device> scanDevices();

    /**
     * Resolves node diagnostic details including hostname, ping latency, and status.
     *
     * @param ip the host IP address
     * @return {@link NodeDetails} diagnostic summary
     */
    NodeDetails getNodeDetails(String ip);

    /**
     * Concurrently scans a range of TCP ports for an IP address.
     *
     * @param ip        target host IP address
     * @param startPort starting port number
     * @param endPort   ending port number
     * @param threads   concurrency thread pool size
     * @return list of {@link PortResult} instances
     */
    List<PortResult> scanPorts(String ip, int startPort, int endPort, int threads);

    /**
     * Connects to a TCP port and reads the initial service banner string.
     *
     * @param ip   target host IP address
     * @param port target TCP port
     * @return the banner string, or error description
     */
    String grabBanner(String ip, int port);

    /**
     * Resolves the geographical location of an external IP address.
     *
     * @param ip target IP address
     * @return {@link GeoLocation} coordinates and locality, or null if unresolvable
     */
    GeoLocation getGeoLocation(String ip);

    /**
     * Performs a WHOIS domain query, following referral servers if indicated.
     *
     * @param domain target domain name (e.g. google.com)
     * @return raw WHOIS registration record text
     */
    String getWhoIsInfo(String domain);

    /**
     * Queries an IPP printer endpoint for live printer status, queue, and supply levels.
     *
     * @param ip   printer IP address
     * @param port IPP port (usually 631)
     * @return parsed {@link PrinterStats}
     */
    PrinterStats queryIppPrinterStats(String ip, int port);

    /**
     * Queries a Bambu Lab 3D printer for status, temperature, and progress telemetry.
     *
     * @param ip printer IP address
     * @return {@link PrinterStats} instance
     */
    PrinterStats queryBambuPrinterStats(String ip);

    /**
     * Probes an IP address across common printer ports and protocol endpoints.
     *
     * @param ip       target IP address
     * @param mac      target MAC address
     * @param hostname target hostname
     * @param vendor   target vendor name
     * @return resolved {@link PrinterServiceInfo} or null if not a printer
     */
    PrinterServiceInfo probePrinter(String ip, String mac, String hostname, String vendor);

    /**
     * Broadcasts multicast DNS (mDNS) discovery packets on UDP 5353 to locate network printers.
     *
     * @return list of discovered {@link PrinterServiceInfo} instances
     */
    List<PrinterServiceInfo> discoverPrintersViaMdns();

    /**
     * Discovers all available 2D and 3D network printers via mDNS, ARP subnet scan, and Bambu discovery.
     *
     * @return list of detected {@link PrinterServiceInfo} instances
     */
    List<PrinterServiceInfo> scanForPrinters();

    /**
     * Probes an individual printer IP address to retrieve live status and metric data.
     *
     * @param ip printer IP address
     * @return {@link PrinterServiceInfo} live details or null if unreachable
     */
    PrinterServiceInfo getPrinterLiveStats(String ip);
}
