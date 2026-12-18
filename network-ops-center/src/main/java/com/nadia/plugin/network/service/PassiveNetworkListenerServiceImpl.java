package com.nadia.plugin.network.service;

import com.nadia.app.plugin.api.NadiaPluginContext;

import com.nadia.plugin.network.store.ApprovedNetworkStore;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.net.DatagramPacket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Enumeration;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Service managing passive local network discovery and device join monitoring using mDNS and SSDP multicast packets.
 * <p>
 * Replaces periodic, aggressive subnet sweeps by joining multicast groups ({@code 224.0.0.251:5353} and {@code 239.255.255.250:1900})
 * to capture real-time broadcast announcements when new devices connect to the local LAN. Upon detecting an unknown device,
 * publishes a {@link StaffArrayEvent} to trigger the Network Engineer specialist persona.
 * </p>
 * <p>
 * Lifecycle is managed via {@link PostConstruct} and {@link PreDestroy}; start/stop transitions are synchronized and
 * guarded by an {@link AtomicBoolean}, while each multicast listener runs on its own virtual thread.
 * </p>
 */
public class PassiveNetworkListenerServiceImpl implements PassiveNetworkListenerService {

    /** SLF4J logger for multicast discovery and Zero-Trust network checks. */
    private static final Logger logger = LoggerFactory.getLogger(PassiveNetworkListenerService.class);

    /** Standard IPv4 multicast group address for Multicast DNS (mDNS). */
    private static final String MDNS_GROUP = "224.0.0.251";
    /** Standard UDP port for mDNS discovery traffic. */
    private static final int MDNS_PORT = 5353;

    /** Standard IPv4 multicast group address for Simple Service Discovery Protocol (SSDP). */
    private static final String SSDP_GROUP = "239.255.255.250";
    /** Standard UDP port for SSDP discovery traffic. */
    private static final int SSDP_PORT = 1900;

    /** Case-insensitive pattern matching common device or service descriptor headers in multicast payloads. */
    private static final Pattern HOSTNAME_PATTERN = Pattern.compile("(?i)(?:DEVNAME|HOST|LOCATION|SERVER):\\s*([^\r\n]+)");

    /** Spring event publisher used to notify listeners of newly discovered devices or gateway outages. */
    private final NadiaPluginContext pluginContext;
    /** Optional lazy-injected network scanner service used for Zero-Trust network approval checks. */
    private final NetworkScannerService networkScannerService;
    /** Optional fallback repository used to validate approved {@code /24} subnets. */
    private final ApprovedNetworkStore ApprovedNetworkStore;
    /** Thread-safe set of local and previously observed IPv4 addresses to suppress duplicate discovery events. */
    private final Set<String> knownIps = Collections.newSetFromMap(new ConcurrentHashMap<>());
    /** Atomic lifecycle flag indicating whether the multicast listener loops should continue running. */
    private final AtomicBoolean running = new AtomicBoolean(false);

    /** Active multicast socket bound to the mDNS port, retained so {@link #closeSockets()} can unblock {@code receive}. */
    private MulticastSocket mdnsSocket;
    /** Active multicast socket bound to the SSDP port, retained so {@link #closeSockets()} can unblock {@code receive}. */
    private MulticastSocket ssdpSocket;

    /**
     * Constructs a new {@code PassiveNetworkListenerService} with event publisher and zero-trust network approval dependencies.
     *
     * @param eventPublisher            the Spring application event publisher
     * @param networkScannerService     the network scanner service for zero-trust authorization
     * @param ApprovedNetworkStore the approved network repository for network whitelisting
     */
    public PassiveNetworkListenerServiceImpl(NadiaPluginContext pluginContext, NetworkScannerService networkScannerService, ApprovedNetworkStore approvedNetworkRepository) {
        this.pluginContext = pluginContext;
        this.networkScannerService = networkScannerService;
        this.ApprovedNetworkStore = approvedNetworkRepository;
    }

    /**
     * Post-construction lifecycle hook; seeds local network IPs and starts multicast listeners on virtual threads.
     */
    @Override
        public void init() {
        seedLocalIps();
        start();
    }

    /**
     * Pre-destroy lifecycle hook; closes sockets and releases network resources.
     */
    @Override
        public void shutdown() {
        stop();
    }

    /**
     * Starts background mDNS and SSDP multicast packet listeners.
     */
    @Override
    public synchronized void start() {
        // Guard with CAS so repeated start() calls do not spawn duplicate listener virtual threads
        if (running.compareAndSet(false, true)) {
            Thread.ofVirtual().name("passive-mdns-listener").start(() -> runMulticastListener(MDNS_GROUP, MDNS_PORT, "mDNS"));
            Thread.ofVirtual().name("passive-ssdp-listener").start(() -> runMulticastListener(SSDP_GROUP, SSDP_PORT, "SSDP"));
            logger.info("[PassiveNetworkListenerService] Passive mDNS and SSDP discovery listeners started on virtual threads.");
        }
    }

    /**
     * Stops multicast packet listeners and closes open sockets.
     */
    @Override
    public synchronized void stop() {
        // Transition running flag first so receive loops treat subsequent socket close exceptions as expected shutdown
        if (running.compareAndSet(true, false)) {
            logger.info("[PassiveNetworkListenerService] Stopping passive multicast network listeners...");
            closeSockets();
        }
    }

    /**
     * Seeds the local interface IP addresses into the known IP cache to avoid self-discovery triggers.
     */
    private void seedLocalIps() {
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces != null && interfaces.hasMoreElements()) {
                NetworkInterface ni = interfaces.nextElement();
                // Skip down or loopback interfaces and record only IPv4 host addresses
                if (ni.isLoopback() || !ni.isUp()) continue;
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (!addr.isLoopbackAddress() && addr.getAddress().length == 4) {
                        knownIps.add(addr.getHostAddress());
                        logger.debug("[PassiveNetworkListenerService] Seeded local interface IP: {}", addr.getHostAddress());
                    }
                }
            }
        } catch (Exception e) {
            logger.debug("[PassiveNetworkListenerService] Error seeding local interface IPs: {}", e.getMessage());
        }
    }

    /**
     * Runs a multicast listening loop on the specified group and port.
     *
     * @param groupStr  the multicast IP string
     * @param port      the UDP port
     * @param protoName protocol name for logging
     */
    private void runMulticastListener(String groupStr, int port, String protoName) {
        byte[] buffer = new byte[4096];
        try {
            InetAddress group = InetAddress.getByName(groupStr);
            // Enable SO_REUSEADDR before binding because mDNS/SSDP ports are commonly shared with OS services
            MulticastSocket socket = new MulticastSocket(null);
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress(port));

            // Join group on all active non-loopback network interfaces
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces != null && interfaces.hasMoreElements()) {
                NetworkInterface ni = interfaces.nextElement();
                if (!ni.isLoopback() && ni.isUp() && ni.supportsMulticast()) {
                    try {
                        socket.joinGroup(new InetSocketAddress(group, port), ni);
                    } catch (Exception ignored) {}
                }
            }

            if ("mDNS".equalsIgnoreCase(protoName)) {
                this.mdnsSocket = socket;
            } else {
                this.ssdpSocket = socket;
            }

            logger.info("[PassiveNetworkListenerService] Joined multicast group {}:{} ({})", groupStr, port, protoName);

            while (running.get()) {
                try {
                    DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                    socket.receive(packet);

                    String srcIp = packet.getAddress().getHostAddress();
                    // Ignore loopback or missing source addresses
                    if (srcIp == null || srcIp.isBlank() || srcIp.startsWith("127.")) {
                        continue;
                    }

                    // Enforce Zero-Trust policy: do not process or alert on packets from unapproved networks
                    if (!isNetworkApprovedFor(srcIp)) {
                        logger.debug("[PassiveNetworkListenerService] Zero-trust network security: Ignoring {} packet from {} on unapproved network",
                                protoName, srcIp);
                        continue;
                    }

                    // Atomically deduplicate by IP so only the first packet from a new host triggers an event
                    if (knownIps.add(srcIp)) {
                        String payload = new String(packet.getData(), 0, packet.getLength(), StandardCharsets.UTF_8);
                        String devInfo = extractDeviceInfo(payload, protoName);

                        logger.info("[PassiveNetworkListenerService] Detected NEW device on LAN via {}: IP={}, Info='{}'",
                                protoName, srcIp, devInfo);

                        if (pluginContext != null) {
                            if (pluginContext != null) { String[] _ev = new String[]{"network", "rogue_device", srcIp, devInfo + " (Detected via " + protoName + ")"}; pluginContext.publishEvent(_ev[0], _ev[1], _ev[2], _ev[3]); }
                        }
                    }
                } catch (Exception e) {
                    // SocketException is expected when stop() closes the socket while receive() is blocked
                    if (!running.get()) break;
                    logger.debug("[PassiveNetworkListenerService] {} packet receive note: {}", protoName, e.getMessage());
                }
            }
        } catch (Exception e) {
            logger.debug("[PassiveNetworkListenerService] {} listener initialization exception: {}", protoName, e.getMessage());
        }
    }

    /**
     * Extracts human-readable device name or server info from multicast discovery packets.
     *
     * @param payload   raw string payload
     * @param protoName protocol name
     * @return parsed device description or default identifier
     */
    private String extractDeviceInfo(String payload, String protoName) {
        if (payload != null && !payload.isBlank()) {
            Matcher matcher = HOSTNAME_PATTERN.matcher(payload);
            if (matcher.find()) {
                return matcher.group(1).trim();
            }
        }
        return "Unknown Device (" + protoName + " Broadcast)";
    }

    /**
     * Verifies whether the current network and target IP are approved under Zero-Trust policy.
     *
     * @param ip target host IP or {@code null} for general network connection approval check
     * @return {@code true} if network is approved, {@code false} otherwise
     */
    @Override
    public boolean isNetworkApprovedFor(String ip) {
        // Default to permissive mode if neither Zero-Trust validation dependency is configured
        if (networkScannerService == null && ApprovedNetworkStore == null) {
            return true;
        }

        // Primary check: verify both active interface approval and /24 subnet permission via NetworkScannerService
        if (networkScannerService != null) {
            try {
                NetworkScannerService.CurrentNetwork currentNet = networkScannerService.detectCurrentNetwork();
                if (!currentNet.isConnected() || !currentNet.isApproved()) {
                    return false;
                }
                if (ip != null && ip.contains(".")) {
                    String subnet = ip.substring(0, ip.lastIndexOf(".")) + ".0/24";
                    if (!networkScannerService.isNetworkPermitted(subnet, null)) {
                        return false;
                    }
                }
                return true;
            } catch (Exception e) {
                logger.warn("[PassiveNetworkListenerService] Error checking network approval via NetworkScannerService: {}", e.getMessage());
            }
        }

        // Fallback check: query the approved network repository directly for the IPv4 /24 subnet
        if (ApprovedNetworkStore != null && ip != null && ip.contains(".")) {
            try {
                String subnet = ip.substring(0, ip.lastIndexOf(".")) + ".0/24";
                return ApprovedNetworkStore.existsBySubnetAndApprovedTrue(subnet);
            } catch (Exception e) {
                logger.warn("[PassiveNetworkListenerService] Error checking approved network repository: {}", e.getMessage());
            }
        }

        return false;
    }

    /**
     * Periodic 5-minute health check testing local gateway reachability without sweeping the full subnet.
     */
    @Override
        public void checkGatewayHealth() {
        // Skip probing when the listener service is stopped or attached to an unapproved network
        if (!running.get()) return;
        if (!isNetworkApprovedFor(null)) {
            logger.debug("[PassiveNetworkListenerService] Zero-trust network security: Skipping gateway health probe on unapproved network");
            return;
        }

        // Execute the blocking 2-second TCP reachability check off the scheduler thread on a virtual thread
        Thread.ofVirtual().name("gateway-health-probe").start(() -> {
            try {
                // Probe common default gateway / DNS port (e.g., 1.1.1.1:53 or 8.8.8.8:53)
                try (Socket socket = new Socket()) {
                    socket.connect(new InetSocketAddress("1.1.1.1", 53), 2000);
                }
            } catch (Exception e) {
                logger.warn("[PassiveNetworkListenerService] Local internet / gateway reachability failed: {}", e.getMessage());
                if (pluginContext != null) {
                    if (pluginContext != null) { String[] _ev = new String[]{"network", "host_offline", "WAN Gateway", "Internet connectivity drop: " + e.getMessage()}; pluginContext.publishEvent(_ev[0], _ev[1], _ev[2], _ev[3]); }
                }
            }
        });
    }

    /**
     * Safely closes active mDNS and SSDP multicast sockets and clears their references.
     */
    private void closeSockets() {
        try {
            if (mdnsSocket != null && !mdnsSocket.isClosed()) {
                mdnsSocket.close();
            }
        } catch (Exception ignored) {}
        try {
            if (ssdpSocket != null && !ssdpSocket.isClosed()) {
                ssdpSocket.close();
            }
        } catch (Exception ignored) {}
        mdnsSocket = null;
        ssdpSocket = null;
    }

    /**
     * Returns an unmodifiable set of all known IP addresses discovered passively.
     *
     * @return set of known IP addresses
     */
    @Override
    public Set<String> getKnownIps() {
        return Collections.unmodifiableSet(knownIps);
    }
}
