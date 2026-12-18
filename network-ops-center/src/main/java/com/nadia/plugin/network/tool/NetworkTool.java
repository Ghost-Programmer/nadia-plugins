package com.nadia.plugin.network.tool;

import com.nadia.app.annotation.NadiaTool;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaToolExtension;

import com.nadia.plugin.network.NetworkOpsRuntime;
import com.nadia.plugin.network.service.NetworkScannerService;
import org.pf4j.Extension;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.xbill.DNS.*;
import org.xbill.DNS.Record;

import java.util.*;

/**
 * Comprehensive network diagnostics and scanning tool providing DNS queries, network topology discovery,
 * port scanning, banner grabbing, traceroute, WHOIS, IP geolocation, MAC address vendor lookups,
 * and 2D/3D printer discovery.
 *
 * <p><b>Lifecycle &amp; Invariants:</b> Registered as a Spring singleton {@code @Extension}. Active
 * probing operations (custom DNS servers, reverse lookups, traceroute, port scans, banner grabs,
 * and printer discovery) enforce zero-trust target/network approval checks via
 * {@link NetworkScannerService} before issuing network traffic.</p>
 *
 * <p><b>Threading Model:</b> Thread-safe; uses an ISO-8601 configured {@link ObjectMapper} and
 * delegates network I/O to {@link NetworkScannerService}.</p>
 */
@Extension
public class NetworkTool implements NadiaToolExtension {

    /** SLF4J logger for network tool operations and security policy rejections. */
    private static final Logger logger = LoggerFactory.getLogger(NetworkTool.class);

    /** Backing service implementing network scans, printer telemetry, WHOIS, and zero-trust checks. */
    private final NetworkScannerService scannerService;

    /** Optional Spring application event publisher for diagnostics updates and Staff Array alerts. */
    private final NadiaPluginContext pluginContext;

    /** Jackson mapper configured with Java 8 time support and ISO-8601 timestamps. */
    private final ObjectMapper objectMapper = new ObjectMapper()
            .registerModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule())
            .disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    /**
     * Constructs a new {@code NetworkTool} with the specified scanner service and optional event publisher.
     *
     * @param scannerService the network scanner service
     * @param eventPublisher the Spring application event publisher, or {@code null} when running standalone
     */
    public NetworkTool() { this((NadiaPluginContext) null); }
    public NetworkTool(NadiaPluginContext context) { this.scannerService = NetworkOpsRuntime.getOrCreate(context).getNetworkScannerService(); this.pluginContext = context; }
    public NetworkTool(NetworkScannerService scannerService, NadiaPluginContext context) { this.scannerService = scannerService; this.pluginContext = context; }

    /**
     * Constructs a standalone {@code NetworkTool} with the given scanner service.
     *
     * @param scannerService the network scanner service
     */
    public NetworkTool(NetworkScannerService scannerService) {
        this(scannerService, (NadiaPluginContext) null);
    }

    // --- DNS Tools ---

    /**
     * Queries DNS records for a domain (A, AAAA, MX, TXT, CNAME, NS, SOA, or ALL).
     *
     * @param domain the domain name to query
     * @param recordType DNS record type string (default 'ALL')
     * @param dnsServer optional custom DNS server IP (e.g., '8.8.8.8')
     * @return JSON string containing resolved DNS records
     */
    @NadiaTool(name = "dnsLookup", description = "Query DNS records for a domain. Supported types: A, AAAA, MX, TXT, CNAME, NS, SOA, ALL. Optionally specify recordType (default 'ALL') and dnsServer (e.g. '8.8.8.8').")
    public String dnsLookup(String domain, String recordType, String dnsServer) {
        logger.info("[NetworkTool] dnsLookup called for domain: {}, recordType: {}, dnsServer: {}", domain, recordType, dnsServer);
        // Enforce zero-trust policy when a custom resolver IP is specified
        if (dnsServer != null && !dnsServer.trim().isEmpty() && scannerService != null && !scannerService.isTargetPermitted(dnsServer.trim())) {
            return "{\"error\": \"Zero-trust network security: Custom DNS server " + dnsServer + " is on an unapproved network. Network approval required.\"}";
        }
        try {
            if (recordType == null || recordType.trim().isEmpty() || recordType.equalsIgnoreCase("ALL")) {
                // Fan out across common DNS record types and omit empty record groups
                int[] types = {Type.A, Type.AAAA, Type.CNAME, Type.MX, Type.TXT, Type.NS, Type.SOA};
                Map<String, List<Map<String, Object>>> allResults = new LinkedHashMap<>();
                for (int type : types) {
                    String typeName = Type.string(type);
                    List<Map<String, Object>> list = queryType(domain, type, dnsServer);
                    if (!list.isEmpty()) {
                        allResults.put(typeName, list);
                    }
                }
                return objectMapper.writeValueAsString(allResults);
            } else {
                // Resolve symbolic record type name (Type.value returns -1 for unknown types)
                int typeInt = Type.value(recordType.trim().toUpperCase());
                if (typeInt == -1) {
                    return "{\"error\": \"Invalid record type: " + recordType + "\"}";
                }
                List<Map<String, Object>> list = queryType(domain, typeInt, dnsServer);
                return objectMapper.writeValueAsString(list);
            }
        } catch (Exception e) {
            logger.error("[NetworkTool] Error during dnsLookup", e);
            return "{\"error\": \"Lookup failed: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Resolves a domain name or hostname to its IPv4 and IPv6 addresses.
     *
     * @param host the host or domain name to resolve
     * @param dnsServer optional custom DNS server IP address
     * @return JSON string containing the list of resolved IP addresses
     */
    @NadiaTool(name = "dnsResolve", description = "Resolve a domain name to its IP addresses (A and AAAA records). Optionally specify dnsServer.")
    public String dnsResolve(String host, String dnsServer) {
        logger.info("[NetworkTool] dnsResolve called for host: {}, dnsServer: {}", host, dnsServer);
        // Enforce zero-trust policy when a custom resolver IP is specified
        if (dnsServer != null && !dnsServer.trim().isEmpty() && scannerService != null && !scannerService.isTargetPermitted(dnsServer.trim())) {
            return "{\"error\": \"Zero-trust network security: Custom DNS server " + dnsServer + " is on an unapproved network. Network approval required.\"}";
        }
        try {
            // Collect both IPv4 (A) and IPv6 (AAAA) addresses into a single list
            List<String> ips = new ArrayList<>();
            List<Map<String, Object>> aRecords = queryType(host, Type.A, dnsServer);
            for (Map<String, Object> rec : aRecords) {
                if (rec.containsKey("address")) {
                    ips.add((String) rec.get("address"));
                }
            }
            List<Map<String, Object>> aaaaRecords = queryType(host, Type.AAAA, dnsServer);
            for (Map<String, Object> rec : aaaaRecords) {
                if (rec.containsKey("address")) {
                    ips.add((String) rec.get("address"));
                }
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("host", host);
            result.put("ips", ips);
            return objectMapper.writeValueAsString(result);
        } catch (Exception e) {
            logger.error("[NetworkTool] Error during dnsResolve", e);
            return "{\"error\": \"Resolution failed: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Performs a reverse DNS lookup (PTR) for an IPv4 or IPv6 address.
     *
     * @param ipAddress the IP address to reverse lookup
     * @param dnsServer optional custom DNS server IP
     * @return JSON string containing the resolved hostname or error details
     */
    @NadiaTool(name = "dnsReverseLookup", description = "Perform a reverse DNS lookup (PTR) for an IPv4 or IPv6 address. Optionally specify dnsServer.")
    public String dnsReverseLookup(String ipAddress, String dnsServer) {
        logger.info("[NetworkTool] dnsReverseLookup called for ip: {}, dnsServer: {}", ipAddress, dnsServer);
        // Enforce zero-trust policy on both the optional resolver and the target IP
        if (dnsServer != null && !dnsServer.trim().isEmpty() && scannerService != null && !scannerService.isTargetPermitted(dnsServer.trim())) {
            return "{\"error\": \"Zero-trust network security: Custom DNS server " + dnsServer + " is on an unapproved network. Network approval required.\"}";
        }
        if (ipAddress != null && !ipAddress.trim().isEmpty() && scannerService != null && !scannerService.isTargetPermitted(ipAddress.trim())) {
            return "{\"error\": \"Zero-trust network security: Target IP " + ipAddress + " is on an unapproved network. Network approval required.\"}";
        }
        try {
            // Convert IPv4/IPv6 literal into in-addr.arpa / ip6.arpa PTR name
            Name name = ReverseMap.fromAddress(ipAddress);
            Lookup lookup = new Lookup(name, Type.PTR);
            if (dnsServer != null && !dnsServer.trim().isEmpty()) {
                lookup.setResolver(new SimpleResolver(dnsServer));
            }
            Record[] records = lookup.run();
            if (lookup.getResult() == Lookup.SUCCESSFUL && records != null && records.length > 0) {
                PTRRecord ptr = (PTRRecord) records[0];
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("ip", ipAddress);
                result.put("hostname", ptr.getTarget().toString(true));
                return objectMapper.writeValueAsString(result);
            } else {
                return String.format("{\"error\": \"Reverse lookup failed: %s\"}", lookup.getErrorString());
            }
        } catch (Exception e) {
            logger.error("[NetworkTool] Error during dnsReverseLookup", e);
            return "{\"error\": \"Reverse lookup failed: " + e.getMessage() + "\"}";
        }
    }

    // --- Network Scanning Tools ---

    /**
     * Scans local network interface configuration and ARP table to discover subnet topology,
     * gateway, local IP, DNS servers, and active devices.
     *
     * @return JSON string of the discovered network topology
     */
    @NadiaTool(name = "getNetworkTopology", description = "Scan the local network interface configuration and ARP table to build the current network topology mapping, including gateway, local IP, DNS servers, and other discovered devices on the subnet.")
    public String getNetworkTopology() {
        logger.info("[NetworkTool] getNetworkTopology called");
        try {
            NetworkScannerService.NetworkTopology topology = scannerService.scanInfo();
            if (pluginContext != null) {
                // Broadcast topology sweep updates to UI listeners and the Staff Array telemetry feed
                
                int devCount = topology.devices() != null ? topology.devices().size() : 0;
                if (pluginContext != null) { String[] _e = new String[]{"network", "subnet_scan_complete", topology.localIp() != null ? topology.localIp() : "LAN", devCount + " devices discovered"}; pluginContext.publishEvent(_e[0], _e[1], _e[2], _e[3]); }
            }
            return objectMapper.writeValueAsString(topology);
        } catch (Exception e) {
            logger.error("[NetworkTool] Error getting topology", e);
            return "{\"error\": \"Failed to retrieve topology: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Executes a traceroute to the specified target IP or hostname to map router hops.
     *
     * @param targetIp the destination IP address or hostname
     * @return JSON string containing the sequence of router hops
     */
    @NadiaTool(name = "traceRoute", description = "Perform a traceroute to the specified destination IP to map all routing hops (path of routers) taken to reach it.")
    public String traceRoute(String targetIp) {
        logger.info("[NetworkTool] traceRoute called for IP: {}", targetIp);
        if (!scannerService.isTargetPermitted(targetIp)) {
            return "{\"error\": \"Zero-trust network security: Host " + targetIp + " is on an unapproved network. Network approval required.\"}";
        }
        try {
            List<String> hops = scannerService.traceRoute(targetIp);
            return objectMapper.writeValueAsString(Map.of("target", targetIp, "hops", hops));
        } catch (Exception e) {
            logger.error("[NetworkTool] Error running traceroute", e);
            return "{\"error\": \"Traceroute failed: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Retrieves hostname, ping latency, and connectivity status for a specific host IP address.
     *
     * @param ip the host IP address to check
     * @return JSON string containing node status and ping metrics
     */
    @NadiaTool(name = "getNodeDetails", description = "Retrieve hostname, latency (ping), and connectivity status for a single host IP address.")
    public String getNodeDetails(String ip) {
        logger.info("[NetworkTool] getNodeDetails called for IP: {}", ip);
        if (!scannerService.isTargetPermitted(ip)) {
            return "{\"error\": \"Zero-trust network security: Host " + ip + " is on an unapproved network. Network approval required.\"}";
        }
        try {
            NetworkScannerService.NodeDetails details = scannerService.getNodeDetails(ip);
            if (pluginContext != null && details != null && (details.pingTime() == null || details.pingTime().equalsIgnoreCase("Timeout") || details.pingTime().equalsIgnoreCase("N/A"))) {
                // Emit an offline host telemetry event when ping probes fail or time out
                if (pluginContext != null) { String[] _e = new String[]{"network", "host_offline", ip, "Host unreachable / ping failed"}; pluginContext.publishEvent(_e[0], _e[1], _e[2], _e[3]); }
            }
            return objectMapper.writeValueAsString(details);
        } catch (Exception e) {
            logger.error("[NetworkTool] Error getting node details", e);
            return "{\"error\": \"Failed to get node details: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Scans a range of TCP ports on a target host to identify open listening ports.
     *
     * @param ip the target host IP address
     * @param startPort the starting port number (e.g. 1)
     * @param endPort the ending port number (e.g. 1024)
     * @param threads the number of concurrent scanning threads (defaults to 20)
     * @return JSON string containing port scan results
     */
    @NadiaTool(name = "scanPorts", description = "Scan a range of TCP ports (startPort to endPort inclusive) on a target host to check which ones are open. Uses specified thread count (defaults to 20).")
    public String scanPorts(String ip, int startPort, int endPort, Integer threads) {
        // Default to 20 worker threads when no positive concurrency value is provided
        int threadCount = (threads != null && threads > 0) ? threads : 20;
        logger.info("[NetworkTool] scanPorts called for IP: {}, range: {}-{}, threads: {}", ip, startPort, endPort, threadCount);
        if (!scannerService.isTargetPermitted(ip)) {
            return "{\"error\": \"Zero-trust network security: Host " + ip + " is on an unapproved network. Network approval required.\"}";
        }
        try {
            List<NetworkScannerService.PortResult> results = scannerService.scanPorts(ip, startPort, endPort, threadCount);
            if (pluginContext != null && results != null) {
                // Report open port summary to the Staff Array monitoring feed
                long openCount = results.stream().filter(r -> r != null && r.isOpen()).count();
                if (pluginContext != null) { String[] _e = new String[]{"network", "port_anomaly", ip, "Scan found " + openCount + " open ports (" + startPort + "-" + endPort + ")"}; pluginContext.publishEvent(_e[0], _e[1], _e[2], _e[3]); }
            }
            return objectMapper.writeValueAsString(Map.of("ip", ip, "results", results));
        } catch (Exception e) {
            logger.error("[NetworkTool] Error scanning ports", e);
            return "{\"error\": \"Port scan failed: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Connects to an open TCP port on a target IP and reads the service banner string.
     *
     * @param ip the target host IP address
     * @param port the target TCP port number
     * @return JSON string containing the captured banner
     */
    @NadiaTool(name = "grabBanner", description = "Connect to an open TCP port on a target IP address and read the initial banner string returned by the service.")
    public String grabBanner(String ip, int port) {
        logger.info("[NetworkTool] grabBanner called for IP: {}, port: {}", ip, port);
        if (!scannerService.isTargetPermitted(ip)) {
            return "{\"error\": \"Zero-trust network security: Host " + ip + " is on an unapproved network. Network approval required.\"}";
        }
        try {
            String banner = scannerService.grabBanner(ip, port);
            return objectMapper.writeValueAsString(Map.of("ip", ip, "port", port, "banner", banner));
        } catch (Exception e) {
            logger.error("[NetworkTool] Error grabbing banner", e);
            return "{\"error\": \"Banner grab failed: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Retrieves geographical location details (latitude, longitude, city, country) for an IP.
     *
     * @param ip the public IP address (or empty string for local machine public IP)
     * @return JSON string containing geolocation coordinates and ISP info
     */
    @NadiaTool(name = "getGeoLocation", description = "Retrieve geographical location details (latitude, longitude, city, country) for a public IP address using the ip-api.com lookup service (or local public IP if empty).")
    public String getGeoLocation(String ip) {
        String target = ip != null ? ip.trim() : "";
        logger.info("[NetworkTool] getGeoLocation called for IP: {}", target.isEmpty() ? "local" : target);
        try {
            // Query remote ip-api.com lookup; empty target instructs service to resolve local public IP
            NetworkScannerService.GeoLocation location = scannerService.getGeoLocation(target);
            if (location == null) {
                return "{\"error\": \"Unable to retrieve geolocation for " + (target.isEmpty() ? "current IP" : target) + "\"}";
            }
            return objectMapper.writeValueAsString(location);
        } catch (Exception e) {
            logger.error("[NetworkTool] Error getting geolocation", e);
            return "{\"error\": \"Failed to retrieve geolocation: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Query IP location details (snake_case tool alias).
     *
     * @param ip optional target IP address
     * @return JSON string containing location info
     */
    @NadiaTool(name = "get_ip_location", description = "Query the current geographical location and public IP address details (latitude, longitude, city, country, isp) for the current machine or an optional target IP address.")
    public String getIpLocationSnake(String ip) {
        return getGeoLocation(ip);
    }

    /**
     * Query IP location details (camelCase tool alias).
     *
     * @param ip optional target IP address
     * @return JSON string containing location info
     */
    @NadiaTool(name = "getIpLocation", description = "Query the current geographical location and public IP address details (latitude, longitude, city, country, isp) for the current machine or an optional target IP address.")
    public String getIpLocationCamel(String ip) {
        return getGeoLocation(ip);
    }

    /**
     * Queries registration and registrar details for a domain via WHOIS protocol.
     *
     * @param domain the domain name to query
     * @return JSON string containing WHOIS response
     */
    @NadiaTool(name = "whoisLookup", description = "Query registration, domain ownership, and registrar details for a domain using WHOIS servers.")
    public String whoisLookup(String domain) {
        logger.info("[NetworkTool] whoisLookup called for domain: {}", domain);
        try {
            String whoisInfo = scannerService.getWhoIsInfo(domain);
            return objectMapper.writeValueAsString(Map.of("domain", domain, "whois", whoisInfo));
        } catch (Exception e) {
            logger.error("[NetworkTool] Error performing WHOIS lookup", e);
            return "{\"error\": \"WHOIS lookup failed: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Resolves the hardware MAC address and manufacturer vendor for a target IP address.
     *
     * @param ip the host IP address
     * @return JSON string with MAC address and manufacturer vendor
     */
    @NadiaTool(name = "getMacAddress", description = "Look up the MAC address (Physical Hardware Address) and manufacturer vendor for a target IP address on the local network or host.")
    public String getMacAddress(String ip) {
        logger.info("[NetworkTool] getMacAddress called for IP: {}", ip);
        try {
            String mac = scannerService.getMacAddress(ip);
            String vendor = scannerService.lookupMacVendor(mac);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("ip", ip);
            result.put("mac", mac);
            result.put("vendor", vendor);
            return objectMapper.writeValueAsString(result);
        } catch (Exception e) {
            logger.error("[NetworkTool] Error getting MAC address", e);
            return "{\"error\": \"Failed to resolve MAC address: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Looks up the hardware manufacturer vendor name for a specific MAC address string.
     *
     * @param mac the MAC address string (formats: '00:11:22:33:44:55', '00-11-22...', '001122')
     * @return JSON string with normalized MAC and manufacturer vendor name
     */
    @NadiaTool(name = "getMacVendor", description = "Look up the hardware manufacturer / vendor for a given MAC address (e.g. '00-11-22-33-44-55', '00:11:22' or '001122').")
    public String getMacVendor(String mac) {
        logger.info("[NetworkTool] getMacVendor called for MAC: {}", mac);
        try {
            String normalizedMac = NetworkScannerService.normalizeMacAddress(mac);
            String vendor = scannerService.lookupMacVendor(mac);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("mac", normalizedMac);
            result.put("vendor", vendor);
            return objectMapper.writeValueAsString(result);
        } catch (Exception e) {
            logger.error("[NetworkTool] Error looking up MAC vendor", e);
            return "{\"error\": \"Failed to lookup MAC vendor: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Synchronizes the local database with the latest Nmap MAC manufacturer prefix database.
     *
     * @return JSON string detailing synchronization counts and status
     */
    @NadiaTool(name = "syncMacVendors", description = "Downloads the latest Nmap MAC prefixes database from GitHub and synchronizes the local database table with any new or updated hardware manufacturer vendor records.")
    public String syncMacVendors() {
        logger.info("[NetworkTool] syncMacVendors called");
        try {
            Map<String, Object> result = scannerService.syncMacPrefixesDatabase();
            if (pluginContext != null) {
                
            }
            return objectMapper.writeValueAsString(result);
        } catch (Exception e) {
            logger.error("[NetworkTool] Error syncing MAC vendors", e);
            return "{\"error\": \"Failed to sync MAC vendor prefixes: " + e.getMessage() + "\"}";
        }
    }

    // --- Helper Methods ---

    /**
     * Executes a DNS query for a specific record type against the target domain.
     *
     * @param domain the domain name
     * @param type the DNS type integer constant
     * @param dnsServer optional DNS server IP
     * @return list of parsed DNS record maps
     */
    private List<Map<String, Object>> queryType(String domain, int type, String dnsServer) {
        List<Map<String, Object>> list = new ArrayList<>();
        // Guard against querying unapproved custom DNS servers under zero-trust policy
        if (dnsServer != null && !dnsServer.trim().isEmpty() && scannerService != null && !scannerService.isTargetPermitted(dnsServer.trim())) {
            logger.warn("[NetworkTool] Query blocked: Custom DNS server {} is on an unapproved network under Zero-Trust policy.", dnsServer);
            return list;
        }
        try {
            Lookup lookup = new Lookup(domain, type);
            if (dnsServer != null && !dnsServer.trim().isEmpty()) {
                lookup.setResolver(new SimpleResolver(dnsServer));
            }
            Record[] records = lookup.run();
            if (lookup.getResult() == Lookup.SUCCESSFUL && records != null) {
                for (Record rec : records) {
                    list.add(recordToMap(rec));
                }
            }
        } catch (Exception e) {
            // Individual record type failures (e.g. NXRRSET or timeout) return empty results in ALL fan-out mode
            logger.warn("[NetworkTool] Failed query for type {} on domain {}: {}", Type.string(type), domain, e.getMessage());
        }
        return list;
    }

    /**
     * Converts a DNS record into a key-value map.
     *
     * @param record the DNS Java record instance
     * @return structured map of record attributes
     */
    private Map<String, Object> recordToMap(Record record) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("name", record.getName().toString(true));
        map.put("type", Type.string(record.getType()));
        map.put("ttl", record.getTTL());
        map.put("class", DClass.string(record.getDClass()));

        // Extract record-type-specific rdata fields, falling back to raw rdata string for unhandled types
        if (record instanceof ARecord aRecord) {
            map.put("address", aRecord.getAddress().getHostAddress());
        } else if (record instanceof AAAARecord aaaaRecord) {
            map.put("address", aaaaRecord.getAddress().getHostAddress());
        } else if (record instanceof CNAMERecord cnameRecord) {
            map.put("target", cnameRecord.getTarget().toString(true));
        } else if (record instanceof NSRecord nsRecord) {
            map.put("target", nsRecord.getTarget().toString(true));
        } else if (record instanceof PTRRecord ptrRecord) {
            map.put("target", ptrRecord.getTarget().toString(true));
        } else if (record instanceof MXRecord mxRecord) {
            map.put("target", mxRecord.getTarget().toString(true));
            map.put("priority", mxRecord.getPriority());
        } else if (record instanceof TXTRecord txtRecord) {
            map.put("strings", txtRecord.getStrings());
        } else if (record instanceof SOARecord soaRecord) {
            map.put("host", soaRecord.getHost().toString(true));
            map.put("admin", soaRecord.getAdmin().toString(true));
            map.put("serial", soaRecord.getSerial());
            map.put("refresh", soaRecord.getRefresh());
            map.put("retry", soaRecord.getRetry());
            map.put("expire", soaRecord.getExpire());
            map.put("minimum", soaRecord.getMinimum());
        } else {
            map.put("rdata", record.rdataToString());
        }
        return map;
    }

    // --- Printer Discovery & Live Telemetry Tools ---

    /**
     * Scans the local network for connected 2D network printers and 3D printers.
     *
     * @return JSON list of discovered printer profiles and telemetry
     */
    @NadiaTool(name = "scanForPrinters", description = "Scans the local network for connected 2D network printers (IPP port 631, JetDirect/RAW port 9100, LPD port 515, mDNS) and 3D printers (Bambu MQTT port 8883, SSDP). Returns full printer profiles including live printing state (isPrinting: true/false, state: PRINTING/IDLE), active print job/file, queued jobs count, ink/toner supply levels, 3D printer nozzle/bed temperatures, alerts (paper jam, out of paper, low toner), and model details.")
    public String scanForPrinters() {
        logger.info("[NetworkTool] scanForPrinters called");
        // Printer discovery probes multiple ports/protocols across the subnet and requires an approved LAN
        if (!scannerService.isCurrentNetworkApproved()) {
            return "{\"error\": \"Zero-trust network security: Current network is unapproved. Printer discovery requires an approved network.\"}";
        }
        try {
            List<NetworkScannerService.PrinterServiceInfo> printers = scannerService.scanForPrinters();
            return objectMapper.writeValueAsString(printers);
        } catch (Exception e) {
            logger.error("[NetworkTool] Error scanning for printers", e);
            return "{\"error\": \"Failed to scan for printers: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Queries real-time status and live telemetry for a specific printer by IP address.
     *
     * @param ip the printer IP address
     * @return JSON string of live printer state, temperatures, and supply levels
     */
    @NadiaTool(name = "getPrinterLiveStats", description = "Query live real-time status and telemetry for a specific printer by IP address. Returns current print status (isPrinting), job progress, queued jobs, toner/ink supply levels, temperatures (for 3D printers), active warnings, and error state.")
    public String getPrinterLiveStats(String ip) {
        logger.info("[NetworkTool] getPrinterLiveStats called for IP: {}", ip);
        if (ip == null || ip.trim().isEmpty()) {
            return "{\"error\": \"IP address parameter 'ip' is required.\"}";
        }
        if (!scannerService.isTargetPermitted(ip.trim())) {
            return "{\"error\": \"Zero-trust network security: Host " + ip + " is on an unapproved network. Network approval required.\"}";
        }
        try {
            NetworkScannerService.PrinterServiceInfo info = scannerService.getPrinterLiveStats(ip.trim());
            if (info == null) {
                return "{\"error\": \"No printer response or open printing ports found at IP " + ip + "\"}";
            }
            return objectMapper.writeValueAsString(info);
        } catch (Exception e) {
            logger.error("[NetworkTool] Error fetching live stats for printer at {}", ip, e);
            return "{\"error\": \"Failed to fetch live stats for printer: " + e.getMessage() + "\"}";
        }
    }

    // --- Network Permission & Authorization Tools ---

    /**
     * Checks if the active local network is known and approved for scanning.
     *
     * @return JSON string containing current network interface details and authorization status
     */
    @NadiaTool(name = "checkNetworkApproval", description = "Check if the current local network is known and approved for scanning, returning subnet prefix, gateway IP, gateway MAC, and authorization status.")
    public String checkNetworkApproval() {
        logger.info("[NetworkTool] checkNetworkApproval called");
        try {
            NetworkScannerService.CurrentNetwork net = scannerService.detectCurrentNetwork();
            return objectMapper.writeValueAsString(net);
        } catch (Exception e) {
            logger.error("[NetworkTool] Error checking network approval", e);
            return "{\"error\": \"Failed to check network approval: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Approves the current local network for discovery sweeps and persists the authorization in the database.
     *
     * @param networkName friendly display name for the network
     * @param approvedBy  identifier of authorizer (defaults to 'User')
     * @param notes       optional authorization justification or notes
     * @return JSON string confirming authorization
     */
    @NadiaTool(name = "approveCurrentNetwork", description = "Approve the current local network for discovery sweeps and store the authorization in the database.")
    public String approveCurrentNetwork(String networkName, String approvedBy, String notes) {
        logger.info("[NetworkTool] approveCurrentNetwork called: name={}, approvedBy={}", networkName, approvedBy);
        try {
            // Detect active LAN interface & gateway before persisting the network approval record
            NetworkScannerService.CurrentNetwork net = scannerService.detectCurrentNetwork();
            if (net == null || !net.isConnected()) {
                return "{\"error\": \"Cannot approve network: No active network connection detected.\"}";
            }
            // Supply default display name, approver, and audit notes when omitted by caller
            var entity = scannerService.approveNetwork(
                    net.subnetPrefix(),
                    net.gatewayIp(),
                    net.gatewayMac(),
                    networkName != null ? networkName : "Network " + net.subnetPrefix(),
                    approvedBy != null ? approvedBy : "User",
                    notes != null ? notes : "Approved via NetworkTool",
                    net.hasHueBridge(),
                    net.hueBridgeIp(),
                    net.hueBridgeId()
            );
            if (pluginContext != null) {
                if (pluginContext != null) { String[] _e = new String[]{"network", "network_approved", net.subnetPrefix(), "Approved by " + approvedBy}; pluginContext.publishEvent(_e[0], _e[1], _e[2], _e[3]); }
            }
            return objectMapper.writeValueAsString(entity);
        } catch (Exception e) {
            logger.error("[NetworkTool] Error approving network", e);
            return "{\"error\": \"Failed to approve network: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Retrieves all approved networks recorded in the database.
     *
     * @return JSON list of approved network records
     */
    @NadiaTool(name = "listApprovedNetworks", description = "List all known and approved networks stored in the database.")
    public String listApprovedNetworks() {
        logger.info("[NetworkTool] listApprovedNetworks called");
        try {
            var networks = scannerService.getApprovedNetworks();
            return objectMapper.writeValueAsString(networks);
        } catch (Exception e) {
            logger.error("[NetworkTool] Error listing approved networks", e);
            return "{\"error\": \"Failed to list approved networks: " + e.getMessage() + "\"}";
        }
    }
}

