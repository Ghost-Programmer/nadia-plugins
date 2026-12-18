package com.nadia.plugin.network.service;

import com.nadia.app.plugin.api.NadiaPluginContext;

import com.nadia.plugin.network.model.ApprovedNetworkEntity;
import com.nadia.plugin.network.model.MacVendorEntity;
import com.nadia.plugin.network.store.ApprovedNetworkStore;
import com.nadia.plugin.network.store.MacVendorStore;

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
 * Default {@link NetworkScannerService} implementation providing local network detection,
 * Zero-Trust subnet authorization, hardware MAC resolution, vendor OUI lookups,
 * TCP port probing, WHOIS queries, traceroute diagnostics, and 2D/3D printer discovery.
 *
 * <p>Thread-safety: Uses {@link ConcurrentHashMap}-backed caches for OUI vendor lookups and
 * approved subnets/gateway MACs, plus a {@code volatile} cached {@link CurrentNetwork} snapshot
 * with a short TTL ({@value #NETWORK_CACHE_TTL_MS} ms).</p>
 */
public class NetworkScannerServiceImpl implements NetworkScannerService {

    /** SLF4J logger scoped to the {@link NetworkScannerService} interface. */
    private static final Logger logger = LoggerFactory.getLogger(NetworkScannerService.class);

    /** Regex matching an IPv4 dotted-quad address in CLI or ARP output. */
    private static final Pattern IP_PATTERN = Pattern.compile("(\\d{1,3}\\.){3}\\d{1,3}");
    /** Regex matching a 6-byte MAC address separated by colons or hyphens. */
    private static final Pattern MAC_PATTERN = Pattern.compile("(([0-9a-fA-F]{1,2}[:-]){5}[0-9a-fA-F]{1,2})");
    /** Regex extracting the {@code "company"} field from maclookup.app JSON responses. */
    private static final Pattern COMPANY_PATTERN = Pattern.compile("\"company\":\"([^\"]+)\"");
    /** Regex extracting the {@code "lat"} coordinate from ip-api.com JSON responses. */
    private static final Pattern LAT_PATTERN = Pattern.compile("\"lat\":([\\d.-]+)");
    /** Regex extracting the {@code "lon"} coordinate from ip-api.com JSON responses. */
    private static final Pattern LON_PATTERN = Pattern.compile("\"lon\":([\\d.-]+)");
    /** Regex extracting the {@code "city"} field from ip-api.com JSON responses. */
    private static final Pattern CITY_PATTERN = Pattern.compile("\"city\":\"([^\"]+)\"");
    /** Regex extracting the {@code "country"} field from ip-api.com JSON responses. */
    private static final Pattern COUNTRY_PATTERN = Pattern.compile("\"country\":\"([^\"]+)\"");
    /** Regex extracting the {@code refer:} WHOIS referral server hostname (case-insensitive). */
    private static final Pattern REFER_PATTERN = Pattern.compile("refer:\\s*([^\\s]+)", Pattern.CASE_INSENSITIVE);

    /** Time-to-live in milliseconds for caching detected {@link CurrentNetwork} state. */
    private static final long NETWORK_CACHE_TTL_MS = 10_000L;
    /** Most recently detected local network snapshot, shared across threads via {@code volatile}. */
    private volatile CurrentNetwork cachedCurrentNetwork;
    /** Epoch millisecond timestamp when {@link #cachedCurrentNetwork} was last populated. */
    private volatile long lastNetworkDetectionTime = 0L;

    /** Shared in-memory cache mapping 6-character raw or colon-delimited OUI prefixes to vendor names. */
    private static final Map<String, String> MAC_VENDOR_CACHE = new ConcurrentHashMap<>();

    /** In-memory fast-path set of CIDR subnets authorized for active scanning. */
    private final Set<String> inMemoryApprovedSubnets = ConcurrentHashMap.newKeySet();
    /** In-memory fast-path set of normalized gateway MAC addresses authorized for active scanning. */
    private final Set<String> inMemoryApprovedGatewayMacs = ConcurrentHashMap.newKeySet();

    /** Standard HTTP client (10s connect timeout) for external vendor, geolocation, and OUI sync calls. */
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();
    /** Fast-fail HTTP client (350ms connect timeout) for local LAN IPP printer probing. */
    private final HttpClient fastProbeHttpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofMillis(350))
            .build();

    /** Optional JPA repository for persisting and querying OUI MAC vendor mappings. */
    private final MacVendorStore MacVendorStore;
    /** Optional service for discovering and polling Bambu Lab 3D printers. */
    /** Optional JPA repository for persisting Zero-Trust approved network authorizations. */
    private final ApprovedNetworkStore ApprovedNetworkStore;
    /** Optional Philips Hue bridge service, lazily injected to avoid circular dependencies. */
        /**
     * Constructs a NetworkScannerService with required repositories and printer services.
     *
     * @param MacVendorStore       the MAC vendor persistence repository
     * @param bambuService              the Bambu printer integration service
     * @param ApprovedNetworkStore the approved network authorizations repository
     */
    public NetworkScannerServiceImpl(MacVendorStore macVendorStore, ApprovedNetworkStore approvedNetworkStore, NadiaPluginContext pluginContext) {
        this.MacVendorStore = macVendorStore;
        this.ApprovedNetworkStore = approvedNetworkStore;
    }
    public NetworkScannerServiceImpl(MacVendorStore macVendorStore) { this(macVendorStore, null, null); }
    /**
     * Default constructor for standalone or test instantiation.
     */
    public NetworkScannerServiceImpl() {
        this(null, null, null);
    }

    static {
        // Pre-seed known common OUI prefixes
        MAC_VENDOR_CACHE.put("00:30:1B", "Bambu Lab");
        MAC_VENDOR_CACHE.put("AC:12:03", "Bambu Lab");
        MAC_VENDOR_CACHE.put("B4:8A:0A", "Bambu Lab");
        MAC_VENDOR_CACHE.put("00:1B:21", "Intel Corporate");
        MAC_VENDOR_CACHE.put("B8:27:EB", "Raspberry Pi Foundation");
        MAC_VENDOR_CACHE.put("DC:A6:32", "Raspberry Pi Foundation");
        MAC_VENDOR_CACHE.put("E4:5F:01", "Raspberry Pi Trading");
        MAC_VENDOR_CACHE.put("24:0A:C4", "Espressif Systems");
        MAC_VENDOR_CACHE.put("30:AE:A4", "Espressif Systems");
        MAC_VENDOR_CACHE.put("84:F3:EB", "Espressif Systems");
        MAC_VENDOR_CACHE.put("F0:18:98", "Apple, Inc.");
        MAC_VENDOR_CACHE.put("AC:BC:32", "Apple, Inc.");
        MAC_VENDOR_CACHE.put("BC:D0:74", "Apple, Inc.");
    }

    /**
     * Inspects local network interfaces and routing configuration to detect current network attributes
     * without initiating active subnet ping sweeps or port audits. Uses cached status within a 10-second TTL.
     *
     * @return the resolved {@link CurrentNetwork} summary and permission status
     */
    @Override
    public CurrentNetwork detectCurrentNetwork() {
        return detectCurrentNetwork(false);
    }

    /**
     * Inspects local network interfaces and routing configuration to detect current network attributes,
     * optionally forcing a live re-probe bypassing the cache.
     *
     * @param forceRefresh whether to bypass the in-memory cache
     * @return the resolved {@link CurrentNetwork} summary and permission status
     */
    @Override
    public CurrentNetwork detectCurrentNetwork(boolean forceRefresh) {
        // Return cached snapshot if within TTL and caller did not request a live re-probe
        long now = System.currentTimeMillis();
        CurrentNetwork cached = this.cachedCurrentNetwork;
        if (!forceRefresh && cached != null && (now - lastNetworkDetectionTime < NETWORK_CACHE_TTL_MS)) {
            return cached;
        }

        String os = System.getProperty("os.name").toLowerCase();
        String gateway = "Unknown";
        String localIp = "Unknown";
        String ifaceName = "Unknown";
        List<String> dns = new ArrayList<>();

        try {
            if (os.contains("win")) {
                ProcessBuilder pb = new ProcessBuilder("ipconfig", "/all");
                Process p = pb.start();
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                    String line;
                    String tempIp = "Unknown";
                    String tempGateway = "Unknown";
                    String currentAdapter = "Unknown";
                    List<String> tempDns = new ArrayList<>();
                    boolean parsingGateway = false;
                    boolean parsingDns = false;

                    while ((line = reader.readLine()) != null) {
                        // Top-level adapter headers start at column 0 and end with ':'
                        if (!line.startsWith(" ") && line.trim().endsWith(":")) {
                            // Select the first adapter that has both an IPv4 address and a default gateway
                            if (!tempIp.equals("Unknown") && !tempGateway.equals("Unknown")) {
                                localIp = tempIp;
                                gateway = tempGateway;
                                dns = new ArrayList<>(tempDns);
                                ifaceName = currentAdapter;
                                break;
                            }
                            currentAdapter = line.trim().replace(":", "");
                            tempIp = "Unknown";
                            tempGateway = "Unknown";
                            tempDns.clear();
                            parsingGateway = false;
                            parsingDns = false;
                            continue;
                        }

                        line = line.trim();
                        if (line.isEmpty())
                            continue;

                        if (line.startsWith("IPv4 Address")) {
                            String ip = parseIp(line);
                            if (!ip.isEmpty())
                                tempIp = ip;
                            parsingGateway = false;
                            parsingDns = false;
                        } else if (line.startsWith("Default Gateway")) {
                            String gw = parseIp(line);
                            if (!gw.isEmpty()) {
                                tempGateway = gw;
                            }
                            parsingGateway = true;
                            parsingDns = false;
                        } else if (line.startsWith("DNS Servers")) {
                            String d = parseIp(line);
                            if (!d.isEmpty())
                                tempDns.add(d);
                            parsingDns = true;
                            parsingGateway = false;
                        } else if (!line.contains(":")) {
                            // Continuation lines (no key/colon) belong to the active multi-line Gateway or DNS block
                            if (parsingGateway && tempGateway.equals("Unknown")) {
                                String gw = parseIp(line);
                                if (!gw.isEmpty())
                                    tempGateway = gw;
                            } else if (parsingDns) {
                                String d = parseIp(line);
                                if (!d.isEmpty())
                                    tempDns.add(d);
                            }
                        } else {
                            parsingGateway = false;
                            parsingDns = false;
                        }
                    }

                    // Commit the trailing adapter block if the stream ended before another adapter header
                    if (localIp.equals("Unknown") && !tempIp.equals("Unknown") && !tempGateway.equals("Unknown")) {
                        localIp = tempIp;
                        gateway = tempGateway;
                        dns = new ArrayList<>(tempDns);
                        ifaceName = currentAdapter;
                    }
                }
            } else {
                // On POSIX systems, read the default route gateway and /etc/resolv.conf nameservers
                ProcessBuilder pb = new ProcessBuilder("sh", "-c", "netstat -rn | grep 'default' | awk '{print $2}'");
                Process p = pb.start();
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                    String line = reader.readLine();
                    if (line != null && !line.trim().isEmpty()) {
                        gateway = line.trim();
                    }
                }

                pb = new ProcessBuilder("cat", "/etc/resolv.conf");
                p = pb.start();
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        if (line.startsWith("nameserver")) {
                            String[] parts = line.split("\\s+");
                            if (parts.length > 1) {
                                dns.add(parts[1]);
                            }
                        }
                    }
                }

                localIp = InetAddress.getLocalHost().getHostAddress();
                ifaceName = "Default Interface";
            }
        } catch (Exception e) {
            logger.error("[NetworkScannerService] Error detecting current network", e);
        }

        // Derive a /24 CIDR prefix from non-loopback IPv4 addresses
        String subnetPrefix = "Unknown";
        if (!localIp.equals("Unknown") && localIp.contains(".") && !localIp.startsWith("127.")) {
            subnetPrefix = localIp.substring(0, localIp.lastIndexOf(".")) + ".0/24";
        }

        String gatewayMac = "Unknown";
        if (!gateway.equals("Unknown")) {
            gatewayMac = getMacAddress(gateway);
        }

        // Check whether a configured Philips Hue Bridge resides on the detected /24 subnet
        boolean hasHue = false;
        String hueIp = null;
        String hueId = null;
        if (false) { // Handled by philips-hue plugin
            String bIp = "";
            if (!subnetPrefix.equals("Unknown") && subnetPrefix.contains(".")) {
                String prefix = subnetPrefix.substring(0, subnetPrefix.lastIndexOf(".") + 1);
                if (bIp.startsWith(prefix)) {
                    hasHue = true;
                    hueIp = bIp;
                    hueId = "hue-" + bIp.replace(".", "-");
                }
            }
        }

        boolean approved = false;
        if (!subnetPrefix.equals("Unknown") && !gateway.equals("Unknown")) {
            approved = isNetworkPermitted(subnetPrefix, gatewayMac);
        }
        CurrentNetwork result = new CurrentNetwork(localIp, gateway, gatewayMac, subnetPrefix, dns, ifaceName, approved, hasHue, hueIp, hueId);
        this.cachedCurrentNetwork = result;
        this.lastNetworkDetectionTime = now;
        return result;
    }

    /**
     * Checks if the active local network has permission to be scanned.
     *
     * @return {@code true} if authorized, {@code false} otherwise
     */
    @Override
    public boolean isCurrentNetworkApproved() {
        return detectCurrentNetwork().isApproved();
    }

    /**
     * Verifies if a given subnet prefix or gateway MAC address is approved for scanning.
     *
     * @param subnet     the CIDR subnet prefix (e.g. "192.168.1.0/24")
     * @param gatewayMac the hardware MAC address of the default gateway router
     * @return {@code true} if authorized, {@code false} otherwise
     */
    @Override
    public boolean isNetworkPermitted(String subnet, String gatewayMac) {
        if (subnet == null || subnet.isBlank() || subnet.equalsIgnoreCase("Unknown")) {
            return false;
        }
        // Check in-memory fast-path sets before hitting the database
        if (inMemoryApprovedSubnets.contains(subnet.trim())) {
            return true;
        }
        if (gatewayMac != null && !gatewayMac.equalsIgnoreCase("Unknown")
                && inMemoryApprovedGatewayMacs.contains(normalizeMacAddress(gatewayMac))) {
            return true;
        }

        if (ApprovedNetworkStore != null) {
            try {
                // Prefer gateway MAC match (more specific across identical private subnets like 192.168.1.0/24)
                if (gatewayMac != null && !gatewayMac.equalsIgnoreCase("Unknown")) {
                    String normMac = normalizeMacAddress(gatewayMac);
                    if (ApprovedNetworkStore.existsByGatewayMacIgnoreCaseAndApprovedTrue(normMac)) {
                        inMemoryApprovedGatewayMacs.add(normMac);
                        return true;
                    }
                }
                String s = subnet.trim();
                if (ApprovedNetworkStore.existsBySubnetAndApprovedTrue(s)) {
                    inMemoryApprovedSubnets.add(s);
                    return true;
                }
            } catch (Exception e) {
                logger.error("[NetworkScannerService] Error checking approved network repository", e);
            }
        }
        return false;
    }

    /**
     * Checks if a target host IP, hostname, or CIDR subnet is permitted for active scanning and probes
     * under Zero-Trust policy. Loopback targets are always permitted; non-loopback targets require the
     * current network to be connected and approved, and private/link-local targets must belong to an
     * approved {@code /24} subnet.
     *
     * @param target the target host IP, hostname, or CIDR subnet
     * @return {@code true} if authorized, {@code false} if unapproved
     */
    @Override
    public boolean isTargetPermitted(String target) {
        if (target == null || target.isBlank() || target.equalsIgnoreCase("Unknown")) {
            return false;
        }
        // Loopback probes never leave the host and are unconditionally allowed
        if (target.startsWith("127.") || target.equalsIgnoreCase("localhost")) {
            return true;
        }
        CurrentNetwork currentNet = detectCurrentNetwork();
        if (!currentNet.isConnected() || !currentNet.isApproved()) {
            return false;
        }
        if (target.contains("/")) {
            return isNetworkPermitted(target.trim(), null);
        }
        try {
            InetAddress addr = InetAddress.getByName(target.trim());
            if (addr.isLoopbackAddress()) {
                return true;
            }
            if (addr.isSiteLocalAddress() || addr.isLinkLocalAddress()) {
                String ipStr = addr.getHostAddress();
                String subnet = ipStr.substring(0, ipStr.lastIndexOf(".")) + ".0/24";
                return isNetworkPermitted(subnet, null);
            }
            // Public WAN IP or domain: permitted as long as the current network is connected and approved
            return true;
        } catch (Exception e) {
            // If DNS resolution fails on a literal IP-like string, evaluate its /24 subnet conservatively
            if (target.contains(".")) {
                String subnet = target.substring(0, target.lastIndexOf(".")) + ".0/24";
                return isNetworkPermitted(subnet, null);
            }
            return false;
        }
    }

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
    @Override
    public ApprovedNetworkEntity approveNetwork(String subnet, String gatewayIp, String gatewayMac,
                                                String networkName, String approvedBy, String notes) {
        if (subnet == null || subnet.isBlank() || subnet.equalsIgnoreCase("Unknown")) {
            throw new IllegalArgumentException("Cannot approve network: No active network subnet detected.");
        }
        if (gatewayIp == null || gatewayIp.isBlank() || gatewayIp.equalsIgnoreCase("Unknown")) {
            throw new IllegalArgumentException("Cannot approve network: No default gateway detected.");
        }
        boolean hasHue = false;
        String hueIp = null;
        String hueId = null;
        // Auto-associate the Philips Hue Bridge when it shares the approved /24 prefix
        if (false) { // Handled by philips-hue plugin
            String bIp = "";
            String cleanSubnet = subnet.trim();
            if (cleanSubnet.contains(".")) {
                String prefix = cleanSubnet.substring(0, cleanSubnet.lastIndexOf(".") + 1);
                if (bIp.startsWith(prefix)) {
                    hasHue = true;
                    hueIp = bIp;
                    hueId = "hue-" + bIp.replace(".", "-");
                }
            }
        }
        return approveNetwork(subnet, gatewayIp, gatewayMac, networkName, approvedBy, notes, hasHue, hueIp, hueId);
    }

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
    @Override
    public ApprovedNetworkEntity approveNetwork(String subnet, String gatewayIp, String gatewayMac,
                                                String networkName, String approvedBy, String notes,
                                                boolean hasHueBridge, String hueBridgeIp, String hueBridgeId) {
        if (subnet == null || subnet.isBlank() || subnet.equalsIgnoreCase("Unknown")) {
            throw new IllegalArgumentException("Cannot approve network: No active network subnet detected.");
        }
        if (gatewayIp == null || gatewayIp.isBlank() || gatewayIp.equalsIgnoreCase("Unknown")) {
            throw new IllegalArgumentException("Cannot approve network: No default gateway detected.");
        }
        String cleanSubnet = subnet.trim();
        String cleanMac = normalizeMacAddress(gatewayMac);
        String name = (networkName != null && !networkName.isBlank()) ? networkName.trim() : "Network " + cleanSubnet;
        String user = (approvedBy != null && !approvedBy.isBlank()) ? approvedBy.trim() : "User";

        // Update in-memory caches immediately so authorization takes effect even if DB persistence fails
        inMemoryApprovedSubnets.add(cleanSubnet);
        if (!cleanMac.equalsIgnoreCase("Unknown")) {
            inMemoryApprovedGatewayMacs.add(cleanMac);
        }

        ApprovedNetworkEntity entity = null;
        if (ApprovedNetworkStore != null) {
            try {
                // Look up existing record by gateway MAC first, falling back to subnet
                Optional<ApprovedNetworkEntity> existing = Optional.empty();
                if (!cleanMac.equalsIgnoreCase("Unknown")) {
                    existing = ApprovedNetworkStore.findByGatewayMacIgnoreCase(cleanMac);
                }
                if (existing.isEmpty()) {
                    existing = ApprovedNetworkStore.findBySubnet(cleanSubnet);
                }

                if (existing.isPresent()) {
                    entity = existing.get();
                    entity.setApproved(true);
                    entity.setApprovedBy(user);
                    entity.setApprovedAt(LocalDateTime.now());
                    entity.setGatewayIp(gatewayIp);
                    entity.setGatewayMac(cleanMac);
                    entity.setHasHueBridge(hasHueBridge);
                    entity.setHueBridgeIp(hueBridgeIp);
                    entity.setHueBridgeId(hueBridgeId);
                    // Preserve existing audit notes if no new notes were supplied
                    if (notes != null && !notes.isBlank()) {
                        entity.setNotes(notes);
                    }
                } else {
                    entity = new ApprovedNetworkEntity(name, cleanSubnet, gatewayIp, cleanMac,
                            "Default", true, user, LocalDateTime.now(), notes,
                            hasHueBridge, hueBridgeIp, hueBridgeId);
                }
                entity = ApprovedNetworkStore.save(entity);
            } catch (Exception e) {
                logger.error("[NetworkScannerService] Error persisting approved network to database", e);
            }
        }

        // Synthesize an in-memory entity when running without a repository or if persistence threw
        if (entity == null) {
            entity = new ApprovedNetworkEntity(name, cleanSubnet, gatewayIp, cleanMac,
                    "Default", true, user, LocalDateTime.now(), notes,
                    hasHueBridge, hueBridgeIp, hueBridgeId);
        }

        logger.info("[NetworkScannerService] Approved network for scanning: subnet={}, gatewayMac={}, approvedBy={}, hasHueBridge={}",
                cleanSubnet, cleanMac, user, hasHueBridge);
        return entity;
    }

    /**
     * Revokes scanning permission for a previously approved network.
     *
     * @param id the entity ID of the approved network
     * @return {@code true} if successfully revoked, {@code false} otherwise
     */
    @Override
    public boolean revokeNetworkApproval(Long id) {
        if (ApprovedNetworkStore != null && id != null) {
            try {
                Optional<ApprovedNetworkEntity> opt = ApprovedNetworkStore.findById(id);
                if (opt.isPresent()) {
                    ApprovedNetworkEntity entity = opt.get();
                    entity.setApproved(false);
                    ApprovedNetworkStore.save(entity);
                    // Evict both subnet and gateway MAC entries from the in-memory fast-path sets
                    if (entity.getSubnet() != null) {
                        inMemoryApprovedSubnets.remove(entity.getSubnet());
                    }
                    if (entity.getGatewayMac() != null) {
                        inMemoryApprovedGatewayMacs.remove(entity.getGatewayMac());
                    }
                    return true;
                }
            } catch (Exception e) {
                logger.error("[NetworkScannerService] Error revoking network approval", e);
            }
        }
        return false;
    }

    /**
     * Retrieves all approved networks recorded in the database or active memory.
     *
     * @return list of {@link ApprovedNetworkEntity} records
     */
    @Override
    public List<ApprovedNetworkEntity> getApprovedNetworks() {
        if (ApprovedNetworkStore != null) {
            try {
                return ApprovedNetworkStore.findAll();
            } catch (Exception e) {
                logger.error("[NetworkScannerService] Error loading approved networks from database", e);
            }
        }
        List<ApprovedNetworkEntity> list = new ArrayList<>();
        for (String s : inMemoryApprovedSubnets) {
            list.add(new ApprovedNetworkEntity("Cached " + s, s, "Unknown", "Unknown", "Default", true, "Memory", LocalDateTime.now(), "In-memory cache"));
        }
        return list;
    }

    /**
     * Scans local network interfaces, gateway, DNS servers, and discovers active subnet devices.
     * If the current network is not permitted for scanning, skips the subnet sweep and returns a safe baseline.
     *
     * @return the assembled {@link NetworkTopology}
     */
    @Override
    public NetworkTopology scanInfo() {
        CurrentNetwork currentNet = detectCurrentNetwork();
        String gateway = currentNet.gatewayIp();
        String localIp = currentNet.localIp();
        List<String> dns = currentNet.dnsServers();

        List<Device> devices = new ArrayList<>();

        if (!currentNet.isApproved()) {
            // Under Zero-Trust policy, return only the known gateway and local host without sweeping the subnet
            logger.warn("[NetworkScannerService] Local subnet {} is NOT approved for scanning. Device discovery sweep blocked.", currentNet.subnetPrefix());
            if (!gateway.equals("Unknown")) {
                String gwMac = currentNet.gatewayMac();
                String gwVendor = lookupMacVendor(gwMac);
                devices.add(new Device(gateway, gwMac, "Default Gateway", "Router", gwVendor));
            }
            if (!localIp.equals("Unknown")) {
                String localMac = getLocalMacAddress(localIp);
                String localVendor = lookupMacVendor(localMac);
                String hostName = "This Computer";
                try {
                    hostName = InetAddress.getLocalHost().getHostName();
                } catch (Exception e) {
                    // Fallback to generic display name if local hostname lookup fails
                }
                devices.add(new Device(localIp, localMac, hostName, "Computer", localVendor));
            }
            return new NetworkTopology(gateway, dns, localIp, devices);
        }

        devices = scanDevices(localIp);
        // Ensure the default gateway is present (at index 0) even if it did not appear in the ARP sweep
        final String finalGateway = gateway;
        if (!gateway.equals("Unknown")) {
            boolean hasGateway = devices.stream().anyMatch(d -> d.ip().equals(finalGateway));
            if (!hasGateway) {
                String gwMac = getMacAddress(finalGateway);
                String gwVendor = lookupMacVendor(gwMac);
                devices.add(0, new Device(finalGateway, gwMac, "Default Gateway", "Router", gwVendor));
            }
        }

        // Ensure the local host itself is included in the topology (ARP tables omit self)
        String finalLocalIp = localIp;
        boolean hasLocal = devices.stream().anyMatch(d -> d.ip().equals(finalLocalIp));
        if (!hasLocal && !finalLocalIp.equals("Unknown")) {
            String localMac = getLocalMacAddress(finalLocalIp);
            String localVendor = lookupMacVendor(localMac);
            String hostName = "This Computer";
            try {
                hostName = InetAddress.getLocalHost().getHostName();
            } catch (Exception e) {
                // Fallback to generic display name if local hostname lookup fails
            }
            devices.add(new Device(finalLocalIp, localMac, hostName, "Computer", localVendor));
        }

        return new NetworkTopology(gateway, dns, localIp, devices);
    }

    /**
     * Parses the first IPv4 address found within a text line.
     *
     * @param line the text line to inspect
     * @return the extracted IP address, or empty string if not found
     */
    private String parseIp(String line) {
        Matcher m = IP_PATTERN.matcher(line);
        if (m.find()) {
            return m.group();
        }
        return "";
    }

    /**
     * Normalizes a raw MAC address string into uppercase hyphen-separated 6-byte hex format (e.g. 00-11-22-33-44-55).
     *
     * @param rawMac the raw MAC address string
     * @return the normalized MAC address or "Unknown"
     */
    public static String normalizeMacAddress(String rawMac) {
        if (rawMac == null || rawMac.isBlank()) {
            return "Unknown";
        }
        String cleaned = rawMac.trim().replaceAll("[^0-9a-fA-F]", "");
        // Only reformat standard 48-bit (12-hex-char) MAC addresses; preserve malformed inputs uppercased
        if (cleaned.length() != 12) {
            return rawMac.trim().toUpperCase();
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 12; i += 2) {
            if (i > 0) sb.append("-");
            sb.append(cleaned.substring(i, i + 2).toUpperCase());
        }
        return sb.toString();
    }

    /**
     * Looks up the local machine's MAC Address for a given IP or active network adapter.
     *
     * @param localIp target local IP address or {@code "Unknown"} to select the first active IPv4 NIC
     * @return normalized MAC address string, or {@code "Unknown"}
     */
    @Override
    public String getLocalMacAddress(String localIp) {
        try {
            Enumeration<NetworkInterface> networks = NetworkInterface.getNetworkInterfaces();
            while (networks != null && networks.hasMoreElements()) {
                NetworkInterface network = networks.nextElement();
                if (network.isLoopback() || !network.isUp()) continue;

                Enumeration<InetAddress> inetAddresses = network.getInetAddresses();
                while (inetAddresses.hasMoreElements()) {
                    InetAddress nextElement = inetAddresses.nextElement();
                    // Match requested IP, or pick the first non-loopback IPv4 interface if localIp is "Unknown"
                    if (localIp == null || nextElement.getHostAddress().equalsIgnoreCase(localIp)
                            || (localIp.equals("Unknown") && !nextElement.isLoopbackAddress() && nextElement.getHostAddress().contains("."))) {
                        byte[] mac = network.getHardwareAddress();
                        if (mac != null && mac.length >= 6) {
                            StringBuilder sb = new StringBuilder();
                            for (int i = 0; i < mac.length; i++) {
                                sb.append(String.format("%02X%s", mac[i], (i < (mac.length - 1)) ? "-" : ""));
                            }
                            return sb.toString();
                        }
                    }
                }
            }
        } catch (SocketException e) {
            logger.debug("[NetworkScannerService] SocketException reading local MAC", e);
        }
        return "Unknown";
    }

    /**
     * Looks up the MAC address for a target IP address (local host or ARP cache).
     *
     * @param ip the IP address to resolve
     * @return the resolved MAC address or "Unknown"
     */
    @Override
    public String getMacAddress(String ip) {
        if (ip == null || ip.isBlank() || ip.equals("Unknown")) {
            return "Unknown";
        }

        // 1. Check local host interfaces
        String localMac = getLocalMacAddress(ip);
        if (localMac != null && !localMac.equals("Unknown")) {
            return localMac;
        }

        // 2. Query ARP table for remote IP
        try {
            String os = System.getProperty("os.name").toLowerCase();
            ProcessBuilder pb;
            if (os.contains("win")) {
                pb = new ProcessBuilder("arp", "-a", ip);
            } else {
                pb = new ProcessBuilder("arp", "-n", ip);
            }
            Process p = pb.start();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.contains(ip)) {
                        Matcher m = MAC_PATTERN.matcher(line);
                        if (m.find()) {
                            String mac = normalizeMacAddress(m.group(1));
                            // Ignore broadcast and uninitialized placeholder ARP entries
                            if (!mac.equalsIgnoreCase("FF-FF-FF-FF-FF-FF") && !mac.equalsIgnoreCase("00-00-00-00-00-00")) {
                                return mac;
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            logger.debug("[NetworkScannerService] Error querying ARP for IP: {}", ip, e);
        }

        return "Unknown";
    }

    /**
     * Looks up the hardware manufacturer / vendor for a given MAC address.
     * Uses in-memory cache, PostgreSQL mac_vendor table, and fallback REST APIs.
     *
     * @param mac the MAC address string
     * @return the vendor name or "Unknown"
     */
    @Override
    public String lookupMacVendor(String mac) {
        if (mac == null || mac.isBlank() || mac.equalsIgnoreCase("Unknown")) {
            return "Unknown";
        }

        String cleaned = mac.trim().replaceAll("[^0-9a-fA-F]", "").toUpperCase();
        if (cleaned.length() < 6) {
            return "Unknown";
        }

        String rawOui = cleaned.substring(0, 6);
        String formattedOui = cleaned.substring(0, 2) + ":" + cleaned.substring(2, 4) + ":" + cleaned.substring(4, 6);

        // 1. In-Memory Cache Check
        if (MAC_VENDOR_CACHE.containsKey(formattedOui)) {
            return MAC_VENDOR_CACHE.get(formattedOui);
        }
        if (MAC_VENDOR_CACHE.containsKey(rawOui)) {
            return MAC_VENDOR_CACHE.get(rawOui);
        }

        // 2. Database Lookup
        if (MacVendorStore != null) {
            try {
                Optional<MacVendorEntity> dbEntry = MacVendorStore.findByPrefix(rawOui);
                if (dbEntry.isEmpty()) {
                    dbEntry = MacVendorStore.findByPrefix(formattedOui);
                }
                if (dbEntry.isPresent()) {
                    String vendor = dbEntry.get().getVendor();
                    if (vendor != null && !vendor.isBlank()) {
                        MAC_VENDOR_CACHE.put(rawOui, vendor);
                        MAC_VENDOR_CACHE.put(formattedOui, vendor);
                        return vendor;
                    }
                }
            } catch (Exception e) {
                logger.debug("[NetworkScannerService] DB lookup error for OUI {}: {}", rawOui, e.getMessage());
            }
        }

        // 3. Fallback Online APIs
        String resolvedVendor = queryFallbackApis(formattedOui, rawOui);
        if (resolvedVendor != null && !resolvedVendor.equalsIgnoreCase("Unknown")) {
            MAC_VENDOR_CACHE.put(rawOui, resolvedVendor);
            MAC_VENDOR_CACHE.put(formattedOui, resolvedVendor);

            if (MacVendorStore != null) {
                try {
                    MacVendorStore.save(new MacVendorEntity(rawOui, resolvedVendor, LocalDateTime.now()));
                } catch (Exception e) {
                    logger.debug("[NetworkScannerService] Failed to persist resolved vendor to DB", e);
                }
            }
            return resolvedVendor;
        }

        return "Unknown";
    }

    /**
     * Queries online fallback APIs to identify MAC manufacturer vendor.
     *
     * @param formattedOui colon-separated OUI (e.g. 00:11:22)
     * @param rawOui       raw 6-character hex string
     * @return resolved company name or "Unknown"
     */
    private String queryFallbackApis(String formattedOui, String rawOui) {
        // Fallback 1: macvendors.com
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("https://api.macvendors.com/" + formattedOui))
                    .header("User-Agent", "Nadia-NetworkDiagnostics/1.0")
                    .timeout(Duration.ofMillis(2000))
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 200) {
                String vendor = response.body().trim();
                if (!vendor.isEmpty()) {
                    return vendor;
                }
            }
        } catch (Exception e) {
            logger.debug("[NetworkScannerService] Fallback 1 macvendors.com failed for OUI: {}", formattedOui, e);
        }

        // Fallback 2: maclookup.app
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("https://api.maclookup.app/v2/macs/" + rawOui))
                    .header("User-Agent", "Nadia-NetworkDiagnostics/1.0")
                    .timeout(Duration.ofMillis(2000))
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 200) {
                String body = response.body();
                Matcher m = COMPANY_PATTERN.matcher(body);
                if (m.find()) {
                    String company = m.group(1).trim();
                    if (!company.isEmpty()) {
                        return company;
                    }
                }
            }
        } catch (Exception e) {
            logger.debug("[NetworkScannerService] Fallback 2 maclookup.app failed for OUI: {}", rawOui, e);
        }

        return "Unknown";
    }

    /**
     * Downloads the latest Nmap MAC prefixes database and synchronizes the PostgreSQL mac_vendor table.
     *
     * @return map containing sync status, counts, and elapsed duration
     */
    @Override
    public Map<String, Object> syncMacPrefixesDatabase() {
        String url = "https://raw.githubusercontent.com/nmap/nmap/master/nmap-mac-prefixes";
        logger.info("[NetworkScannerService] Starting Nmap MAC prefixes sync from {}", url);
        int parsedCount = 0;
        int savedCount = 0;
        long startTime = System.currentTimeMillis();

        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header("User-Agent", "Nadia-NetworkEngineer/1.0")
                    .timeout(Duration.ofSeconds(30))
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                return Map.of("status", "FAILED", "error", "HTTP " + response.statusCode(), "source", url);
            }

            List<MacVendorEntity> batch = new ArrayList<>(1000);
            LocalDateTime now = LocalDateTime.now();

            try (BufferedReader reader = new BufferedReader(new StringReader(response.body()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    line = line.trim();
                    if (line.isEmpty() || line.startsWith("#")) {
                        continue;
                    }

                    // Format: "00000C Cisco Systems, Inc." or "00:00:0C Cisco Systems"
                    int spaceIdx = line.indexOf(' ');
                    int tabIdx = line.indexOf('\t');
                    int splitIdx = (spaceIdx != -1 && tabIdx != -1) ? Math.min(spaceIdx, tabIdx) : Math.max(spaceIdx, tabIdx);

                    if (splitIdx > 0) {
                        String rawPrefix = line.substring(0, splitIdx).trim().replaceAll("[^0-9a-fA-F]", "").toUpperCase();
                        String vendor = line.substring(splitIdx).trim();

                        if (rawPrefix.length() >= 6 && !vendor.isEmpty()) {
                            String prefix = rawPrefix.substring(0, 6);
                            parsedCount++;
                            MAC_VENDOR_CACHE.put(prefix, vendor);

                            if (MacVendorStore != null) {
                                // Persist in batches of 1,000 to bound transaction size during full OUI sync
                                batch.add(new MacVendorEntity(prefix, vendor, now));
                                if (batch.size() >= 1000) {
                                    MacVendorStore.saveAll(batch);
                                    savedCount += batch.size();
                                    batch.clear();
                                }
                            }
                        }
                    }
                }
            }

            // Flush any trailing partial batch after EOF
            if (MacVendorStore != null && !batch.isEmpty()) {
                MacVendorStore.saveAll(batch);
                savedCount += batch.size();
                batch.clear();
            }

            long durationMs = System.currentTimeMillis() - startTime;
            logger.info("[NetworkScannerService] Successfully synced {} MAC vendor prefixes (saved to DB: {}) in {}ms",
                    parsedCount, savedCount, durationMs);

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("status", "SUCCESS");
            result.put("totalParsed", parsedCount);
            result.put("totalSavedToDatabase", savedCount);
            result.put("durationMs", durationMs);
            result.put("source", url);
            return result;
        } catch (Exception e) {
            logger.error("[NetworkScannerService] Error syncing MAC vendor prefixes", e);
            return Map.of("status", "FAILED", "error", e.getMessage(), "source", url);
        }
    }

    /**
     * Executes a traceroute to the specified target IP address and returns hop IP addresses.
     *
     * @param targetIp the destination IP address
     * @return list of intermediate hop IP addresses
     */
    @Override
    public List<String> traceRoute(String targetIp) {
        if (!isTargetPermitted(targetIp)) {
            logger.warn("[NetworkScannerService] Zero-trust network security: Refusing traceroute for host {} because network is unapproved", targetIp);
            return List.of("Zero-trust network security: Host/network is unapproved");
        }
        List<String> hops = new ArrayList<>();
        String os = System.getProperty("os.name").toLowerCase();
        try {
            ProcessBuilder pb;
            if (os.contains("win")) {
                pb = new ProcessBuilder("tracert", "-d", "-4", "-h", "30", targetIp);
            } else {
                pb = new ProcessBuilder("traceroute", "-n", "-4", "-m", "30", targetIp);
            }
            Process p = pb.start();
            BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                // Skip header/banner text and process only numbered hop lines
                if (line.isEmpty() || !Character.isDigit(line.charAt(0))) {
                    continue;
                }

                String ip = parseIp(line);
                if (!ip.isEmpty() && !hops.contains(ip)) {
                    hops.add(ip);
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        return hops;
    }

    /**
     * Scans active subnet devices for a given local IP by pinging sweep and reading ARP table.
     *
     * @param localIp local host IP address
     * @return list of discovered active {@link Device} instances
     */
    private List<Device> scanDevices(String localIp) {
        List<Device> devices = new ArrayList<>();
        if (localIp == null || localIp.equals("Unknown"))
            return devices;

        String subnet = localIp.substring(0, localIp.lastIndexOf("."));
        String subnetPrefix = subnet + ".0/24";
        if (!isNetworkPermitted(subnetPrefix, null)) {
            logger.warn("[NetworkScannerService] Subnet {} is NOT approved for scanning. Aborting ping sweep.", subnetPrefix);
            return devices;
        }

        // Parallel reachability sweep across .1-.254 to warm the OS ARP cache
        ExecutorService pingExecutor = Executors.newFixedThreadPool(25);

        for (int i = 1; i < 255; i++) {
            final String host = subnet + "." + i;
            pingExecutor.submit(() -> {
                try {
                    InetAddress.getByName(host).isReachable(150);
                } catch (Exception e) {
                    // Unreachable hosts are expected during subnet sweeps
                }
            });
        }

        pingExecutor.shutdown();
        try {
            pingExecutor.awaitTermination(2, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        // Read the OS ARP table to collect live unicast neighbors
        Map<String, String> ipToMac = new LinkedHashMap<>();
        try {
            ProcessBuilder pb = new ProcessBuilder("arp", "-a");
            Process p = pb.start();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    line = line.trim();
                    if (line.isEmpty() || line.startsWith("Interface"))
                        continue;

                    Matcher ipMatcher = IP_PATTERN.matcher(line);
                    Matcher macMatcher = MAC_PATTERN.matcher(line);

                    if (ipMatcher.find()) {
                        String ip = ipMatcher.group();
                        // Exclude self, subnet/global broadcast, and IPv4 multicast ranges (224.0.0.0/4, 239.x)
                        if (!ip.equals(localIp) && !ip.endsWith(".255") && !ip.startsWith("224.") && !ip.startsWith("239.") && !ip.equals("255.255.255.255")) {
                            String mac = "Unknown";
                            if (macMatcher.find()) {
                                mac = normalizeMacAddress(macMatcher.group(1));
                            }
                            if (!mac.equalsIgnoreCase("FF-FF-FF-FF-FF-FF") && !mac.equalsIgnoreCase("00-00-00-00-00-00")) {
                                ipToMac.put(ip, mac);
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            logger.error("[NetworkScannerService] Error parsing ARP table", e);
        }

        if (ipToMac.isEmpty()) {
            return devices;
        }

        // Parallel resolution of Hostnames and MAC Vendors (pool capped at 20 threads)
        ExecutorService resolveExecutor = Executors.newFixedThreadPool(Math.min(ipToMac.size(), 20));
        List<Future<Device>> futures = new ArrayList<>();

        for (Map.Entry<String, String> entry : ipToMac.entrySet()) {
            String ip = entry.getKey();
            String mac = entry.getValue();

            futures.add(resolveExecutor.submit(() -> {
                String hostname = "Unknown";
                try {
                    InetAddress inet = InetAddress.getByName(ip);
                    String h = inet.getCanonicalHostName();
                    if (h != null && !h.equalsIgnoreCase(ip) && !h.isBlank()) {
                        hostname = h;
                    }
                } catch (Exception e) {
                    // Reverse DNS lookup failure leaves hostname as "Unknown"
                }

                String vendor = lookupMacVendor(mac);

                // Infer friendly name & type
                String name = hostname;
                String type = "Device";

                String vendorLower = vendor.toLowerCase();
                String hostLower = hostname.toLowerCase();

                // Quick printer check on ports (631=IPP, 9100=JetDirect, 8883=Bambu MQTT)
                int[] quickPorts = {631, 9100, 8883};
                boolean hasPrinterPort = false;
                int foundPrinterPort = -1;
                for (int qp : quickPorts) {
                    try (Socket s = new Socket()) {
                        s.connect(new InetSocketAddress(ip, qp), 120);
                        hasPrinterPort = true;
                        foundPrinterPort = qp;
                        break;
                    } catch (Exception ignored) {}
                }

                // Classify device type by open printer ports first, then vendor/hostname heuristics
                if (hasPrinterPort) {
                    if (foundPrinterPort == 8883 || vendorLower.contains("bambu") || hostLower.contains("bambu")) {
                        type = "3D Printer";
                        if (name.equals("Unknown")) name = "Bambu Lab 3D Printer";
                    } else {
                        type = "2D Printer";
                        if (name.equals("Unknown")) {
                            name = (!vendor.equals("Unknown")) ? vendor + " Printer" : "Network Printer (" + ip + ")";
                        }
                    }
                } else if (vendorLower.contains("bambu") || hostLower.contains("bambu")) {
                    type = "3D Printer";
                    if (name.equals("Unknown")) name = "Bambu Lab 3D Printer";
                } else if (vendorLower.contains("apple") || hostLower.contains("apple") || hostLower.contains("macbook") || hostLower.contains("iphone") || hostLower.contains("ipad")) {
                    type = "Apple Device";
                    if (name.equals("Unknown")) name = "Apple Device";
                } else if (vendorLower.contains("espressif") || vendorLower.contains("raspberry") || vendorLower.contains("tuya") || vendorLower.contains("sonoff")) {
                    type = "IoT Device";
                    if (name.equals("Unknown")) name = vendor + " IoT Module";
                } else if (vendorLower.contains("cisco") || vendorLower.contains("netgear") || vendorLower.contains("ubiquiti") || vendorLower.contains("tp-link") || vendorLower.contains("asus") || vendorLower.contains("arris")) {
                    type = "Router / AP";
                    if (name.equals("Unknown")) name = vendor + " Networking Device";
                } else if (vendorLower.contains("intel") || vendorLower.contains("dell") || vendorLower.contains("lenovo") || vendorLower.contains("hp") || vendorLower.contains("microsoft")) {
                    type = "Computer";
                    if (name.equals("Unknown")) name = vendor + " Computer";
                } else if (vendorLower.contains("canon") || vendorLower.contains("epson") || vendorLower.contains("brother") || vendorLower.contains("xerox") || vendorLower.contains("ricoh") || vendorLower.contains("lexmark") || vendorLower.contains("kyocera")) {
                    type = "Printer";
                    if (name.equals("Unknown")) name = vendor + " Printer";
                } else {
                    if (name.equals("Unknown") && !vendor.equals("Unknown")) {
                        name = vendor + " Device";
                    } else if (name.equals("Unknown")) {
                        name = "Host " + ip;
                    }
                }

                return new Device(ip, mac, name, type, vendor);
            }));
        }

        resolveExecutor.shutdown();
        for (Future<Device> f : futures) {
            try {
                // Cap per-host enrichment wait so one stalled DNS/API lookup does not block the scan
                devices.add(f.get(3, TimeUnit.SECONDS));
            } catch (Exception e) {
                // Ignore timeout on individual resolve
            }
        }

        devices.sort(Comparator.comparing(Device::ip));
        return devices;
    }

    /**
     * Scans and returns all active devices on the local network.
     *
     * @return list of active {@link Device} instances
     */
    @Override
    public List<Device> scanDevices() {
        NetworkTopology topo = scanInfo();
        return (topo != null && topo.devices() != null) ? topo.devices() : List.of();
    }

    /**
     * Resolves node diagnostic details including hostname, ping latency, and status.
     *
     * @param ip the host IP address
     * @return {@link NodeDetails} diagnostic summary
     */
    @Override
    public NodeDetails getNodeDetails(String ip) {
        if (!isTargetPermitted(ip)) {
            logger.warn("[NetworkScannerService] Zero-trust network security: Refusing node details probe for host {} because network is unapproved", ip);
            return new NodeDetails(ip, "Unknown", "Blocked", "Zero-trust network policy: Host/network is not approved");
        }
        String hostname = "Unknown";
        String pingTime = "Timeout";
        String extraInfo = "";

        try {
            InetAddress inet = InetAddress.getByName(ip);
            hostname = inet.getCanonicalHostName();
            if (hostname.equals(ip)) {
                hostname = "Unknown";
            }
        } catch (Exception e) {
        }

        try {
            String os = System.getProperty("os.name").toLowerCase();
            ProcessBuilder pb;
            if (os.contains("win")) {
                pb = new ProcessBuilder("ping", "-n", "1", "-w", "1000", ip);
            } else {
                pb = new ProcessBuilder("ping", "-c", "1", "-W", "1", ip);
            }
            Process p = pb.start();
            BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String line;
            while ((line = reader.readLine()) != null) {
                String lower = line.toLowerCase();
                // Extract the first RTT token from Windows/POSIX ping output (e.g. "time=12ms" or "time<1ms")
                if (lower.contains("time=") || lower.contains("time<")) {
                    int idx = lower.indexOf("time");
                    if (idx != -1) {
                        String sub = line.substring(idx);
                        sub = sub.replaceAll("(?i)time[=<]", "");
                        String[] parts = sub.trim().split("\\s+");
                        if (parts.length > 0) {
                            pingTime = parts[0];
                        } else {
                            pingTime = sub.trim();
                        }
                        break;
                    }
                } else if (lower.contains("request timed out")) {
                    pingTime = "Request timed out";
                } else if (lower.contains("destination host unreachable")) {
                    pingTime = "Host unreachable";
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }

        return new NodeDetails(ip, hostname, pingTime, extraInfo);
    }

    /**
     * Concurrently scans a range of TCP ports for an IP address.
     *
     * @param ip        target host IP address
     * @param startPort starting port number
     * @param endPort   ending port number
     * @param threads   concurrency thread pool size
     * @return list of {@link PortResult} instances
     */
    @Override
    public List<PortResult> scanPorts(String ip, int startPort, int endPort, int threads) {
        if (!isTargetPermitted(ip)) {
            logger.warn("[NetworkScannerService] Zero-trust network security: Refusing port scan for host {} because network is unapproved", ip);
            return Collections.emptyList();
        }
        // Collect concurrently probed port states before sorting ascending by port number
        List<PortResult> results = new java.util.concurrent.CopyOnWriteArrayList<>();
        ExecutorService executor = Executors.newFixedThreadPool(threads > 0 ? threads : 20);
        for (int i = startPort; i <= endPort; i++) {
            final int port = i;
            executor.submit(() -> {
                boolean isOpen = false;
                try (java.net.Socket socket = new java.net.Socket()) {
                    socket.connect(new java.net.InetSocketAddress(ip, port), 200);
                    isOpen = true;
                } catch (Exception e) {
                    // Connection refused or timed out indicates closed/filtered port
                }
                results.add(new PortResult(port, isOpen));
            });
        }
        executor.shutdown();
        try {
            executor.awaitTermination(30, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        List<PortResult> sorted = new ArrayList<>(results);
        sorted.sort(Comparator.comparingInt(PortResult::port));
        return sorted;
    }

    /**
     * Connects to a TCP port and reads the initial service banner string.
     *
     * @param ip   target host IP address
     * @param port target TCP port
     * @return the banner string, or error description
     */
    @Override
    public String grabBanner(String ip, int port) {
        if (!isTargetPermitted(ip)) {
            logger.warn("[NetworkScannerService] Zero-trust network security: Refusing banner grab for host {}:{} because network is unapproved", ip, port);
            return "Zero-trust network security: Host/network is unapproved";
        }
        try (java.net.Socket socket = new java.net.Socket()) {
            // Bound both connect and read timeouts so silent protocols do not hang the caller
            socket.setSoTimeout(2000);
            socket.connect(new java.net.InetSocketAddress(ip, port), 2000);

            java.io.BufferedReader reader = new java.io.BufferedReader(
                    new java.io.InputStreamReader(socket.getInputStream()));
            String line = reader.readLine();
            if (line != null && !line.isBlank()) {
                return line.trim();
            } else {
                return "No banner received";
            }
        } catch (java.net.SocketTimeoutException e) {
            return "Timeout reading banner";
        } catch (Exception e) {
            return "Connection failed: " + e.getMessage();
        }
    }

    /**
     * Resolves the geographical location of an external IP address.
     *
     * @param ip target IP address (or blank/null to geolocate the caller's public IP)
     * @return {@link GeoLocation} coordinates and locality, or {@code null} if unresolvable
     */
    @Override
    public GeoLocation getGeoLocation(String ip) {
        try {
            String target = (ip == null || ip.isBlank()) ? "" : ip.trim();
            java.net.http.HttpRequest request = java.net.http.HttpRequest.newBuilder()
                    .uri(java.net.URI.create("http://ip-api.com/json/" + target))
                    .GET()
                    .timeout(java.time.Duration.ofSeconds(5))
                    .build();

            java.net.http.HttpResponse<String> response = httpClient.send(request,
                    java.net.http.HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 200) {
                String body = response.body();
                if (body.contains("\"status\":\"fail\""))
                    return null;

                double lat = 0;
                double lon = 0;
                String city = "Unknown";
                String country = "Unknown";

                java.util.regex.Matcher latM = LAT_PATTERN.matcher(body);
                if (latM.find())
                    lat = Double.parseDouble(latM.group(1));

                java.util.regex.Matcher lonM = LON_PATTERN.matcher(body);
                if (lonM.find())
                    lon = Double.parseDouble(lonM.group(1));

                java.util.regex.Matcher cityM = CITY_PATTERN.matcher(body);
                if (cityM.find())
                    city = cityM.group(1);

                java.util.regex.Matcher countryM = COUNTRY_PATTERN.matcher(body);
                if (countryM.find())
                    country = countryM.group(1);

                // Require at least one non-zero coordinate before treating the lookup as valid
                if (lat != 0 || lon != 0) {
                    return new GeoLocation(lat, lon, city, country);
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        return null;
    }

    /** Root WHOIS server hostname queried first to discover authoritative TLD referrals. */
        private String ianaWhoisServer;

    /**
     * Performs a WHOIS domain query, following referral servers if indicated.
     *
     * @param domain target domain name (e.g. google.com)
     * @return raw WHOIS registration record text
     */
    @Override
    public String getWhoIsInfo(String domain) {
        try {
            String ianaResponse = queryServer(ianaWhoisServer, domain);
            String referralServer = getReferralServer(ianaResponse);

            if (referralServer != null && !referralServer.isBlank()) {
                return queryServer(referralServer, domain);
            } else {
                return ianaResponse;
            }
        } catch (Exception e) {
            return "Error performing WHOIS lookup: " + e.getMessage();
        }
    }

    /**
     * Connects to a WHOIS server and queries domain registration text.
     *
     * @param server WHOIS server hostname
     * @param domain target domain name
     * @return raw response string
     */
    private String queryServer(String server, String domain) {
        WhoisClient whois = new WhoisClient();
        try {
            whois.connect(server);
            return whois.query(domain);
        } catch (IOException e) {
            return "Connection failed to " + server + ": " + e.getMessage();
        } finally {
            try {
                whois.disconnect();
            } catch (IOException e) {
                // ignore
            }
        }
    }

    /**
     * Extracts referral WHOIS server address from response headers if present.
     *
     * @param response raw WHOIS response text
     * @return referral server hostname or {@code null}
     */
    private String getReferralServer(String response) {
        Matcher matcher = REFER_PATTERN.matcher(response);
        if (matcher.find()) {
            return matcher.group(1);
        }
        return null;
    }

    // =========================================================================
    // IPP (Internet Printing Protocol - RFC 8011) Implementation & Port Probing
    // =========================================================================

    /**
     * Builds binary payload for an IPP Get-Printer-Attributes request (RFC 8011).
     *
     * @param printerUri the IPP printer URI (e.g. ipp://192.168.1.50:631/ipp/print)
     * @return binary byte array representing the serialized IPP request
     */
    public static byte[] buildIppGetAttributesRequest(String printerUri) {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(baos);
        try {
            out.writeShort(0x0101); // IPP 1.1
            out.writeShort(0x000B); // Operation: Get-Printer-Attributes
            out.writeInt(1);        // Request ID = 1
            out.writeByte(0x01);    // Operation Attributes Tag

            // attributes-charset = utf-8
            writeIppAttribute(out, 0x47, "attributes-charset", "utf-8");
            // attributes-natural-language = en
            writeIppAttribute(out, 0x48, "attributes-natural-language", "en");
            // printer-uri
            writeIppAttribute(out, 0x45, "printer-uri", printerUri);

            // requested-attributes
            String[] requested = {
                    "printer-state",
                    "printer-state-reasons",
                    "printer-state-message",
                    "printer-make-and-model",
                    "printer-name",
                    "printer-is-accepting-jobs",
                    "queued-job-count",
                    "marker-names",
                    "marker-levels",
                    "marker-high-levels",
                    "marker-colors"
            };
            for (int i = 0; i < requested.length; i++) {
                writeIppAttribute(out, 0x44, (i == 0) ? "requested-attributes" : "", requested[i]);
            }

            out.writeByte(0x03); // End of attributes tag
            out.flush();
        } catch (IOException e) {
            logger.debug("[NetworkScannerService] Error building IPP request", e);
        }
        return baos.toByteArray();
    }

    /**
     * Writes an individual attribute tag and value to an IPP output stream.
     *
     * @param out   the target data output stream
     * @param tag   the 1-byte IPP attribute syntax tag
     * @param name  the attribute name string
     * @param value the attribute value string
     * @throws IOException if writing to stream fails
     */
    private static void writeIppAttribute(DataOutputStream out, int tag, String name, String value) throws IOException {
        out.writeByte(tag);
        byte[] nameBytes = name.getBytes(StandardCharsets.UTF_8);
        out.writeShort(nameBytes.length);
        out.write(nameBytes);
        byte[] valBytes = value.getBytes(StandardCharsets.UTF_8);
        out.writeShort(valBytes.length);
        out.write(valBytes);
    }

    /**
     * Parses binary response data returned from an IPP Get-Printer-Attributes call.
     *
     * @param data binary response payload
     * @return map of attribute names to parsed object value lists
     */
    public static Map<String, List<Object>> parseIppResponse(byte[] data) {
        Map<String, List<Object>> attrs = new LinkedHashMap<>();
        // An IPP response requires at least an 8-byte header (version, status, requestId) plus 1 end tag
        if (data == null || data.length < 9) {
            return attrs;
        }

        try (DataInputStream dis = new DataInputStream(new ByteArrayInputStream(data))) {
            short version = dis.readShort();
            short statusCode = dis.readShort();
            int requestId = dis.readInt();

            String currentAttrName = "";

            while (dis.available() > 0) {
                int tag = dis.readUnsignedByte();
                if (tag == 0x03) { // End of attributes tag
                    break;
                }
                if (tag <= 0x0F) { // Delimiter group tag
                    continue;
                }

                // Per RFC 8011, nameLen == 0 indicates an additional value for the preceding attribute name
                int nameLen = dis.readUnsignedShort();
                if (nameLen > 0) {
                    byte[] nameBytes = new byte[nameLen];
                    dis.readFully(nameBytes);
                    currentAttrName = new String(nameBytes, StandardCharsets.UTF_8);
                }

                int valLen = dis.readUnsignedShort();
                byte[] valBytes = new byte[valLen];
                dis.readFully(valBytes);

                Object value = null;
                if (tag == 0x21 || tag == 0x23) { // integer or enum
                    if (valLen == 4) {
                        value = ByteBuffer.wrap(valBytes).getInt();
                    }
                } else if (tag == 0x22) { // boolean
                    if (valLen >= 1) {
                        value = (valBytes[0] != 0);
                    }
                } else { // text, name, keyword, uri, charset, language
                    value = new String(valBytes, StandardCharsets.UTF_8);
                }

                if (!currentAttrName.isEmpty() && value != null) {
                    attrs.computeIfAbsent(currentAttrName, k -> new ArrayList<>()).add(value);
                }
            }
        } catch (Exception e) {
            logger.debug("[NetworkScannerService] Error parsing IPP response", e);
        }
        return attrs;
    }

    /**
     * Queries an IPP printer endpoint for live printer status, queue, and supply levels.
     * Probes common IPP URI paths in sequence and falls back to an HTTP {@code Server} banner check.
     *
     * @param ip   printer IP address
     * @param port IPP port (usually 631)
     * @return parsed {@link PrinterStats}
     */
    @Override
    public PrinterStats queryIppPrinterStats(String ip, int port) {
        // Probe common vendor IPP endpoint paths in priority order
        String[] paths = {"/ipp/print", "/printers/", "/ipp", "/"};
        for (String path : paths) {
            try {
                String uri = "http://" + ip + ":" + port + path;
                byte[] payload = buildIppGetAttributesRequest("ipp://" + ip + ":" + port + path);

                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create(uri))
                        .header("Content-Type", "application/ipp")
                        .timeout(Duration.ofMillis(500))
                        .POST(HttpRequest.BodyPublishers.ofByteArray(payload))
                        .build();

                HttpResponse<byte[]> resp = fastProbeHttpClient.send(req, HttpResponse.BodyHandlers.ofByteArray());
                if (resp.statusCode() == 200 && resp.body() != null && resp.body().length > 8) {
                    Map<String, List<Object>> attrs = parseIppResponse(resp.body());
                    if (!attrs.isEmpty()) {
                        return extractPrinterStatsFromIpp(attrs);
                    }
                }
            } catch (Exception ignored) {
                // Try next candidate path on timeout or non-IPP endpoint error
            }
        }

        // Fallback HTTP banner/server check
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create("http://" + ip + ":" + port + "/"))
                    .timeout(Duration.ofMillis(400))
                    .GET()
                    .build();
            HttpResponse<String> resp = fastProbeHttpClient.send(req, HttpResponse.BodyHandlers.ofString());
            String serverHeader = resp.headers().firstValue("Server").orElse("");
            String stateMsg = serverHeader.isEmpty() ? "IPP Ready" : "Server: " + serverHeader;
            return new PrinterStats(false, "IDLE", stateMsg, 0, null, null, null, null, null, Map.of(), List.of());
        } catch (Exception ignored) {
        }

        return new PrinterStats(false, "IDLE", "Printer Port 631 Ready", 0, null, null, null, null, null, Map.of(), List.of());
    }

    /**
     * Translates IPP attribute key-values into structured {@link PrinterStats}.
     *
     * @param attrs attribute dictionary parsed from IPP response
     * @return assembled {@link PrinterStats} instance
     */
    private PrinterStats extractPrinterStatsFromIpp(Map<String, List<Object>> attrs) {
        // RFC 8011 printer-state enum: 3 = idle, 4 = processing (printing), 5 = stopped
        int stateCode = 3;
        if (attrs.containsKey("printer-state") && !attrs.get("printer-state").isEmpty()) {
            Object v = attrs.get("printer-state").get(0);
            if (v instanceof Integer) stateCode = (Integer) v;
        }

        boolean isPrinting = (stateCode == 4);
        String printState = (stateCode == 4) ? "PRINTING" : (stateCode == 5) ? "STOPPED" : "IDLE";

        String stateMsg = "Ready";
        if (attrs.containsKey("printer-state-message") && !attrs.get("printer-state-message").isEmpty()) {
            stateMsg = String.valueOf(attrs.get("printer-state-message").get(0));
        }

        int queuedJobs = 0;
        if (attrs.containsKey("queued-job-count") && !attrs.get("queued-job-count").isEmpty()) {
            Object v = attrs.get("queued-job-count").get(0);
            if (v instanceof Integer) queuedJobs = (Integer) v;
        }

        // Normalize standard IPP printer-state-reasons keywords into user-facing warnings
        List<String> warnings = new ArrayList<>();
        if (attrs.containsKey("printer-state-reasons")) {
            for (Object o : attrs.get("printer-state-reasons")) {
                String reason = String.valueOf(o).toLowerCase();
                if (reason.equals("none")) continue;
                if (reason.contains("media-needed") || reason.contains("media-empty")) {
                    warnings.add("Out of Paper (media-needed)");
                } else if (reason.contains("media-jam")) {
                    warnings.add("Paper Jam (media-jam)");
                } else if (reason.contains("toner-empty") || reason.contains("marker-supply-empty")) {
                    warnings.add("Toner / Ink Empty");
                } else if (reason.contains("toner-low") || reason.contains("marker-supply-low")) {
                    warnings.add("Toner / Ink Low");
                } else if (reason.contains("door-open") || reason.contains("cover-open")) {
                    warnings.add("Door / Cover Open");
                } else if (reason.contains("offline")) {
                    warnings.add("Printer Offline");
                } else if (reason.contains("paused")) {
                    warnings.add("Printer Paused");
                } else {
                    warnings.add(reason);
                }
            }
        }

        // Pair parallel marker-names, marker-levels, and marker-high-levels arrays into percentages
        Map<String, Integer> supplies = new LinkedHashMap<>();
        List<Object> markerNames = attrs.getOrDefault("marker-names", List.of());
        List<Object> markerLevels = attrs.getOrDefault("marker-levels", List.of());
        List<Object> markerHigh = attrs.getOrDefault("marker-high-levels", List.of());

        for (int i = 0; i < markerNames.size(); i++) {
            String mName = String.valueOf(markerNames.get(i));
            if (i < markerLevels.size()) {
                Object lvlObj = markerLevels.get(i);
                if (lvlObj instanceof Integer) {
                    int lvl = (Integer) lvlObj;
                    int maxLvl = 100;
                    if (i < markerHigh.size() && markerHigh.get(i) instanceof Integer) {
                        int h = (Integer) markerHigh.get(i);
                        if (h > 0) maxLvl = h;
                    }
                    int pct = (maxLvl == 100) ? Math.max(0, Math.min(100, lvl)) : (int) Math.round((lvl * 100.0) / maxLvl);
                    supplies.put(mName, pct);
                }
            }
        }

        return new PrinterStats(isPrinting, printState, stateMsg, queuedJobs, null, null, null, null, null, supplies, warnings);
    }

    /**
     * Queries a Bambu Lab 3D printer for status, temperature, and progress telemetry.
     *
     * @param ip printer IP address
     * @return {@link PrinterStats} instance
     */
    @Override
    public PrinterStats queryBambuPrinterStats(String ip) {
        if (false) { // Handled by bambu-printer plugin
            try {
                Map<String, Object> stats = java.util.Collections.emptyMap();
                if (stats != null && !stats.containsKey("error")) {
                    String currentState = String.valueOf(stats.getOrDefault("current_state", "Idle"));
                    boolean isPrinting = "RUNNING".equalsIgnoreCase(currentState) || "PREPARE".equalsIgnoreCase(currentState) || "PRINTING".equalsIgnoreCase(currentState);
                    String printState = isPrinting ? "PRINTING" : currentState.toUpperCase();

                    Double progress = null;
                    if (stats.get("progress") instanceof Number) {
                        progress = ((Number) stats.get("progress")).doubleValue();
                    }
                    Integer progressPct = (progress != null) ? (int) Math.round(progress) : null;

                    Double nozzleTemp = null;
                    if (stats.get("nozzle_temp") instanceof Number) {
                        nozzleTemp = ((Number) stats.get("nozzle_temp")).doubleValue();
                    }
                    Double bedTemp = null;
                    if (stats.get("bed_temp") instanceof Number) {
                        bedTemp = ((Number) stats.get("bed_temp")).doubleValue();
                    }

                    String subtask = (stats.get("subtask_name") != null) ? String.valueOf(stats.get("subtask_name")) : null;

                    List<String> warnings = new ArrayList<>();
                    if (stats.get("hms_errors") instanceof List) {
                        List<?> errs = (List<?>) stats.get("hms_errors");
                        for (Object o : errs) {
                            if (o instanceof Map) {
                                Object desc = ((Map<?, ?>) o).get("description");
                                if (desc != null) warnings.add(String.valueOf(desc));
                            }
                        }
                    }

                    return new PrinterStats(isPrinting, printState, "3D Print: " + currentState, null, progressPct, null, subtask, nozzleTemp, bedTemp, Map.of(), warnings);
                }
            } catch (Exception e) {
                logger.debug("[NetworkScannerService] Error querying Bambu stats for {}: {}", ip, e.getMessage());
            }
        }
        return new PrinterStats(false, "IDLE", "3D Printer Online (MQTT 8883)", null, null, null, null, null, null, Map.of(), List.of());
    }

    /**
     * Probes an IP address across common printer ports and protocol endpoints.
     *
     * @param ip       target IP address
     * @param mac      target MAC address
     * @param hostname target hostname
     * @param vendor   target vendor name
     * @return resolved {@link PrinterServiceInfo} or {@code null} if not a printer or unapproved
     */
    @Override
    public PrinterServiceInfo probePrinter(String ip, String mac, String hostname, String vendor) {
        if (ip == null || ip.isBlank() || ip.equals("Unknown") || ip.equals("127.0.0.1")) {
            return null;
        }
        if (!isTargetPermitted(ip)) {
            logger.warn("[NetworkScannerService] Zero-trust network security: Refusing to probe printer at {} because network is unapproved", ip);
            return null;
        }

        // Probe standard 2D (IPP/JetDirect/LPD) and 3D (Bambu MQTT) printer ports
        List<Integer> openPorts = new ArrayList<>();
        int[] portsToProbe = {631, 9100, 515, 8883};

        for (int port : portsToProbe) {
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(ip, port), 180);
                openPorts.add(port);
            } catch (Exception ignored) {
                // Closed/filtered port simply excluded from openPorts
            }
        }

        if (openPorts.isEmpty()) {
            return null;
        }

        List<String> protocols = new ArrayList<>();
        PrinterStats stats = null;
        String printerType = "2D Network Printer";
        String modelOrDetails = hostname;

        if (openPorts.contains(631)) {
            protocols.add("IPP (Port 631)");
            stats = queryIppPrinterStats(ip, 631);
        }
        if (openPorts.contains(9100)) {
            protocols.add("JetDirect/RAW (Port 9100)");
        }
        if (openPorts.contains(515)) {
            protocols.add("LPD (Port 515)");
        }
        // Upgrade classification to 3D Printer when Bambu MQTT port or Bambu vendor is detected
        if (openPorts.contains(8883) || (vendor != null && vendor.toLowerCase().contains("bambu"))) {
            protocols.add("Bambu MQTT (Port 8883)");
            printerType = "3D Printer";
            stats = queryBambuPrinterStats(ip);
        }

        if (stats == null) {
            stats = new PrinterStats(false, "IDLE", "Ready", 0, null, null, null, null, null, Map.of(), List.of());
        }

        String name = hostname;
        if (name.equals("Unknown") || name.startsWith("Host ")) {
            if ("3D Printer".equals(printerType)) {
                name = (vendor != null && !vendor.equals("Unknown")) ? vendor + " 3D Printer" : "Bambu Lab 3D Printer";
            } else {
                name = (vendor != null && !vendor.equals("Unknown")) ? vendor + " Printer" : "Network Printer (" + ip + ")";
            }
        }

        return new PrinterServiceInfo(ip, mac, name, printerType, vendor, openPorts, protocols, modelOrDetails, stats);
    }

    /**
     * Broadcasts multicast DNS (mDNS) discovery packets on UDP 5353 to locate network printers.
     *
     * @return list of discovered {@link PrinterServiceInfo} instances
     */
    @Override
    public List<PrinterServiceInfo> discoverPrintersViaMdns() {
        List<PrinterServiceInfo> mdnsPrinters = new ArrayList<>();
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setBroadcast(true);
            socket.setSoTimeout(400);

            // DNS Question packet for _ipp._tcp.local and _pdl-datastream._tcp.local
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(baos);

            out.writeShort(0x0000); // Transaction ID
            out.writeShort(0x0000); // Standard Query Flags
            out.writeShort(2);      // Questions count = 2
            out.writeShort(0);      // Answer RRs
            out.writeShort(0);      // Authority RRs
            out.writeShort(0);      // Additional RRs

            // Question 1: _ipp._tcp.local (PTR)
            writeDnsName(out, "_ipp._tcp.local");
            out.writeShort(12);     // Type: PTR
            out.writeShort(1);      // Class: IN

            // Question 2: _pdl-datastream._tcp.local (PTR)
            writeDnsName(out, "_pdl-datastream._tcp.local");
            out.writeShort(12);     // Type: PTR
            out.writeShort(1);      // Class: IN

            byte[] queryBytes = baos.toByteArray();
            DatagramPacket queryPacket = new DatagramPacket(
                    queryBytes, queryBytes.length, InetAddress.getByName("224.0.0.251"), 5353);
            socket.send(queryPacket);

            // Collect mDNS replies within a 450ms bounded window, deduplicating by source IP
            long startTime = System.currentTimeMillis();
            byte[] buf = new byte[4096];
            while (System.currentTimeMillis() - startTime < 450) {
                try {
                    DatagramPacket respPacket = new DatagramPacket(buf, buf.length);
                    socket.receive(respPacket);
                    String respIp = respPacket.getAddress().getHostAddress();
                    if (!respIp.equals("127.0.0.1") && mdnsPrinters.stream().noneMatch(p -> p.ip().equals(respIp))) {
                        String mac = getMacAddress(respIp);
                        String vendor = lookupMacVendor(mac);
                        PrinterServiceInfo probed = probePrinter(respIp, mac, "Unknown", vendor);
                        if (probed != null) {
                            mdnsPrinters.add(probed);
                        }
                    }
                } catch (Exception e) {
                    // Socket timeout ends the mDNS receive loop cleanly
                    break;
                }
            }
        } catch (Exception e) {
            logger.debug("[NetworkScannerService] mDNS discovery exception", e);
        }
        return mdnsPrinters;
    }

    /**
     * Serializes a domain/service name into DNS wire format.
     *
     * @param out  target data output stream
     * @param name domain name (e.g. "_ipp._tcp.local")
     * @throws IOException if writing fails
     */
    private static void writeDnsName(DataOutputStream out, String name) throws IOException {
        for (String part : name.split("\\.")) {
            byte[] b = part.getBytes(StandardCharsets.UTF_8);
            out.writeByte(b.length);
            out.write(b);
        }
        out.writeByte(0); // Root null label
    }

    /**
     * Discovers all available 2D and 3D network printers via mDNS, ARP subnet scan, and Bambu discovery.
     *
     * @return list of detected {@link PrinterServiceInfo} instances
     */
    @Override
    public List<PrinterServiceInfo> scanForPrinters() {
        if (!isCurrentNetworkApproved()) {
            logger.warn("[NetworkScannerService] Local network is NOT approved for printer discovery. Scan blocked under Zero-Trust policy.");
            return Collections.emptyList();
        }
        Map<String, PrinterServiceInfo> resultMap = new ConcurrentHashMap<>();

        // 1. Run mDNS Discovery
        List<PrinterServiceInfo> mdnsPrinters = discoverPrintersViaMdns();
        for (PrinterServiceInfo p : mdnsPrinters) {
            resultMap.put(p.ip(), p);
        }

        // 2. Discover Subnet Devices from ARP and probe each unvisited host concurrently
        List<Device> devices = scanDevices();
        ExecutorService probePool = Executors.newFixedThreadPool(Math.min(Math.max(devices.size(), 1), 20));
        List<Future<PrinterServiceInfo>> futures = new ArrayList<>();

        for (Device d : devices) {
            if (!resultMap.containsKey(d.ip())) {
                futures.add(probePool.submit(() -> probePrinter(d.ip(), d.mac(), d.name(), d.vendor())));
            }
        }

        probePool.shutdown();
        for (Future<PrinterServiceInfo> f : futures) {
            try {
                // Bounded 800ms per-future wait prevents slow non-printer hosts from delaying discovery
                PrinterServiceInfo info = f.get(800, TimeUnit.MILLISECONDS);
                if (info != null) {
                    resultMap.put(info.ip(), info);
                }
            } catch (Exception ignored) {
            }
        }

        // 3. Check Bambu configured printers
        if (false) { // Handled by bambu-printer plugin
            try {
                List<Map<String, Object>> bambuPrinters = java.util.Collections.emptyList();
                for (Map<String, Object> bp : bambuPrinters) {
                    String ip = String.valueOf(bp.get("ip"));
                    if (ip != null && !ip.isBlank() && !resultMap.containsKey(ip)) {
                        String mac = getMacAddress(ip);
                        String vendor = lookupMacVendor(mac);
                        if (vendor.equals("Unknown")) vendor = "Bambu Lab";
                        PrinterServiceInfo probed = probePrinter(ip, mac, String.valueOf(bp.getOrDefault("model", "Bambu Lab 3D Printer")), vendor);
                        if (probed != null) {
                            resultMap.put(ip, probed);
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        }

        List<PrinterServiceInfo> sorted = new ArrayList<>(resultMap.values());
        sorted.sort(Comparator.comparing(PrinterServiceInfo::ip));
        return sorted;
    }

    /**
     * Probes an individual printer IP address to retrieve live status and metric data.
     *
     * @param ip printer IP address
     * @return {@link PrinterServiceInfo} live details or {@code null} if unreachable
     */
    @Override
    public PrinterServiceInfo getPrinterLiveStats(String ip) {
        if (ip == null || ip.isBlank() || ip.equals("Unknown")) {
            return null;
        }
        String mac = getMacAddress(ip);
        String vendor = lookupMacVendor(mac);
        return probePrinter(ip, mac, "Unknown", vendor);
    }
}
