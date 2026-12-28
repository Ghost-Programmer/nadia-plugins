package com.nadia.plugin.network.service;

import com.nadia.plugin.network.service.NetworkScannerService.Device;
import com.nadia.plugin.network.store.NetworkDeviceMetadataStore;
import com.nadia.plugin.network.store.NetworkDeviceMetadataStore.DeviceMetadata;
import org.apache.commons.net.whois.WhoisClient;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Utility helpers powering interactive networking tools across the Smart Home &amp; Devices Hub
 * and the Network Operations Center:
 * <ul>
 *   <li>Wake-on-LAN (WoL) UDP magic packet transmission.</li>
 *   <li>Fast parallel common-port probing with service banner grabbing and security risk flagging.</li>
 *   <li>WAN / Gateway / DNS health latency probing.</li>
 *   <li>DNS / Reverse-DNS and WHOIS lookups.</li>
 *   <li>Exportable CSV &amp; Markdown LAN inventory and security audit reports.</li>
 * </ul>
 */
public final class NetworkToolsHelper {

    /** Common LAN service ports mapped to concise protocol labels. */
    public static final Map<Integer, String> COMMON_SERVICE_PORTS = new LinkedHashMap<>();
    static {
        COMMON_SERVICE_PORTS.put(21, "FTP");
        COMMON_SERVICE_PORTS.put(22, "SSH");
        COMMON_SERVICE_PORTS.put(23, "Telnet");
        COMMON_SERVICE_PORTS.put(53, "DNS");
        COMMON_SERVICE_PORTS.put(80, "HTTP");
        COMMON_SERVICE_PORTS.put(443, "HTTPS");
        COMMON_SERVICE_PORTS.put(445, "SMB");
        COMMON_SERVICE_PORTS.put(554, "RTSP");
        COMMON_SERVICE_PORTS.put(631, "IPP");
        COMMON_SERVICE_PORTS.put(3389, "RDP");
        COMMON_SERVICE_PORTS.put(5000, "HTTP-Alt");
        COMMON_SERVICE_PORTS.put(8080, "HTTP-Proxy");
        COMMON_SERVICE_PORTS.put(8443, "HTTPS-Alt");
        COMMON_SERVICE_PORTS.put(8883, "MQTT-TLS");
    }

    /** Ports considered elevated security risks when exposed on a LAN device. */
    public static final Set<Integer> RISKY_PORTS = Set.of(21, 23, 445, 3389);

    /**
     * Represents an open service port discovered on a host with optional banner and risk flag.
     *
     * @param port    TCP port number
     * @param service friendly protocol name (e.g., {@code "SSH"}, {@code "HTTPS"})
     * @param banner  optional grabbed service banner text
     * @param risky   {@code true} when the port represents an elevated security exposure
     */
    public record OpenServiceInfo(int port, String service, String banner, boolean risky) {}

    /**
     * Snapshot of WAN, Gateway, and DNS health latencies.
     *
     * @param gatewayMs    gateway ping latency in milliseconds, or {@code -1} if unreachable
     * @param cloudflareMs {@code 1.1.1.1} ping latency in milliseconds, or {@code -1} if unreachable
     * @param dnsMs        DNS lookup time for {@code cloudflare.com} in milliseconds, or {@code -1} on failure
     */
    public record WanHealthSnapshot(long gatewayMs, long cloudflareMs, long dnsMs) {}

    private NetworkToolsHelper() {}

    /**
     * Sends a standard 102-byte Wake-on-LAN (WoL) UDP broadcast magic packet to port 9 for the given MAC.
     *
     * @param macAddress target device MAC address (colon or hyphen separated)
     * @return status message describing success or failure
     */
    public static String sendWakeOnLan(String macAddress) {
        if (macAddress == null || macAddress.isBlank() || "Unknown".equalsIgnoreCase(macAddress.trim())) {
            return "No valid MAC address available for Wake-on-LAN.";
        }
        try {
            String clean = macAddress.trim().replace("-", ":").replace(".", ":");
            String[] hex = clean.split(":");
            if (hex.length != 6) {
                return "Invalid MAC format: " + macAddress;
            }
            byte[] macBytes = new byte[6];
            for (int i = 0; i < 6; i++) {
                macBytes[i] = (byte) Integer.parseInt(hex[i], 16);
            }
            // Magic packet: 6 bytes of 0xFF followed by 16 repetitions of the 6-byte MAC
            byte[] packetBytes = new byte[6 + 16 * 6];
            for (int i = 0; i < 6; i++) {
                packetBytes[i] = (byte) 0xFF;
            }
            for (int i = 6; i < packetBytes.length; i += 6) {
                System.arraycopy(macBytes, 0, packetBytes, i, 6);
            }
            InetAddress broadcast = InetAddress.getByName("255.255.255.255");
            DatagramPacket packet = new DatagramPacket(packetBytes, packetBytes.length, broadcast, 9);
            try (DatagramSocket socket = new DatagramSocket()) {
                socket.setBroadcast(true);
                socket.send(packet);
            }
            return "Magic packet sent to " + clean.toUpperCase(Locale.ROOT);
        } catch (Exception ex) {
            return "WoL failed: " + ex.getMessage();
        }
    }

    /**
     * Probes common LAN service ports in parallel on {@code ip}, grabs brief service banners for
     * open ports, and flags potentially risky exposures.
     *
     * @param scanner host {@link NetworkScannerService} used for banner grabbing
     * @param ip      target host IP address
     * @return ordered list of discovered {@link OpenServiceInfo} entries
     */
    public static List<OpenServiceInfo> probeCommonServices(NetworkScannerService scanner, String ip) {
        if (ip == null || ip.isBlank()) {
            return List.of();
        }
        List<CompletableFuture<OpenServiceInfo>> futures = new ArrayList<>();
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (Map.Entry<Integer, String> entry : COMMON_SERVICE_PORTS.entrySet()) {
                int port = entry.getKey();
                String svcName = entry.getValue();
                futures.add(CompletableFuture.supplyAsync(() -> {
                    try (Socket s = new Socket()) {
                        s.connect(new InetSocketAddress(ip, port), 350);
                    } catch (Exception closed) {
                        return null;
                    }
                    String banner = "";
                    try {
                        if (scanner != null) {
                            String raw = scanner.grabBanner(ip, port);
                            if (raw != null && !raw.isBlank() && !raw.toLowerCase(Locale.ROOT).startsWith("error")) {
                                banner = raw.trim().replaceAll("\\s+", " ");
                                if (banner.length() > 90) {
                                    banner = banner.substring(0, 87) + "...";
                                }
                            }
                        }
                    } catch (Exception ignored) {}
                    return new OpenServiceInfo(port, svcName, banner, RISKY_PORTS.contains(port));
                }, pool));
            }
        }
        List<OpenServiceInfo> open = new ArrayList<>();
        for (CompletableFuture<OpenServiceInfo> f : futures) {
            try {
                OpenServiceInfo info = f.get();
                if (info != null) {
                    open.add(info);
                }
            } catch (Exception ignored) {}
        }
        return open;
    }

    /**
     * Probes local gateway reachability, Cloudflare {@code 1.1.1.1} WAN latency, and DNS lookup latency.
     *
     * @param gatewayIp local default gateway IP (nullable)
     * @return {@link WanHealthSnapshot}
     */
    public static WanHealthSnapshot probeWanHealth(String gatewayIp) {
        long gwMs = (gatewayIp != null && !gatewayIp.isBlank()) ? pingHostMs(gatewayIp) : -1;
        long cfMs = pingHostMs("1.1.1.1");
        long dnsMs = -1;
        try {
            long start = System.nanoTime();
            InetAddress.getByName("cloudflare.com");
            dnsMs = Math.max(1, (System.nanoTime() - start) / 1_000_000L);
        } catch (Exception ignored) {}
        return new WanHealthSnapshot(gwMs, cfMs, dnsMs);
    }

    /**
     * Measures reachability latency in milliseconds for a host via {@link InetAddress#isReachable(int)}.
     *
     * @param host IP or hostname
     * @return round-trip milliseconds, or {@code -1} if unreachable
     */
    public static long pingHostMs(String host) {
        try {
            long start = System.nanoTime();
            boolean ok = InetAddress.getByName(host).isReachable(1200);
            if (ok) {
                return Math.max(1, (System.nanoTime() - start) / 1_000_000L);
            }
        } catch (Exception ignored) {}
        return -1;
    }

    /**
     * Performs a forward/reverse DNS lookup plus WHOIS query for the given target IP or domain.
     *
     * @param target IP address or domain name
     * @return formatted multi-line diagnostic report
     */
    public static String runDnsAndWhois(String target) {
        StringBuilder sb = new StringBuilder();
        try {
            InetAddress addr = InetAddress.getByName(target.trim());
            sb.append("DNS Lookup:\n");
            sb.append("  Host Address : ").append(addr.getHostAddress()).append("\n");
            sb.append("  Host Name    : ").append(addr.getHostName()).append("\n");
            sb.append("  Canonical    : ").append(addr.getCanonicalHostName()).append("\n");
            sb.append("  Reachable    : ").append(addr.isReachable(1200) ? "Yes" : "No").append("\n\n");
        } catch (Exception ex) {
            sb.append("DNS Lookup failed: ").append(ex.getMessage()).append("\n\n");
        }

        sb.append("WHOIS Lookup (whois.iana.org / whois.arin.net):\n");
        WhoisClient whois = new WhoisClient();
        try {
            whois.setDefaultTimeout(4000);
            String server = target.matches("\\d+\\.\\d+\\.\\d+\\.\\d+") ? "whois.arin.net" : "whois.iana.org";
            whois.connect(server);
            String res = whois.query(target.trim());
            if (res != null && !res.isBlank()) {
                String[] lines = res.split("\\r?\\n");
                int shown = 0;
                for (String line : lines) {
                    if (line.isBlank() || line.startsWith("#") || line.startsWith("%")) continue;
                    sb.append("  ").append(line).append("\n");
                    if (++shown >= 24) {
                        sb.append("  ... (truncated)\n");
                        break;
                    }
                }
            } else {
                sb.append("  No WHOIS data returned.\n");
            }
        } catch (Exception ex) {
            sb.append("  WHOIS unavailable: ").append(ex.getMessage()).append("\n");
        } finally {
            try {
                if (whois.isConnected()) whois.disconnect();
            } catch (Exception ignored) {}
        }
        return sb.toString();
    }

    /**
     * Generates a CSV inventory &amp; security audit report for the discovered LAN devices.
     *
     * @param devices       discovered devices
     * @param metadataStore user nickname/trust metadata store
     * @param openPortsByIp map of IP address to probed open services
     * @return CSV text
     */
    public static String exportInventoryCsv(
            List<Device> devices,
            NetworkDeviceMetadataStore metadataStore,
            Map<String, List<OpenServiceInfo>> openPortsByIp) {
        StringBuilder sb = new StringBuilder();
        sb.append("Nickname,Hostname,IP,MAC,Vendor,Type,Trusted,OpenPorts,SecurityRisks\n");
        for (Device d : devices) {
            DeviceMetadata meta = metadataStore != null ? metadataStore.get(d.mac(), d.ip()).orElse(null) : null;
            List<OpenServiceInfo> svcs = openPortsByIp.getOrDefault(d.ip(), List.of());
            String ports = svcs.stream().map(s -> s.service() + ":" + s.port()).reduce((a, b) -> a + "; " + b).orElse("");
            String risks = svcs.stream().filter(OpenServiceInfo::risky).map(s -> s.service() + ":" + s.port()).reduce((a, b) -> a + "; " + b).orElse("None");
            sb.append(csv(meta != null ? meta.nickname() : "")).append(',')
                    .append(csv(d.name())).append(',')
                    .append(csv(d.ip())).append(',')
                    .append(csv(d.mac())).append(',')
                    .append(csv(d.vendor())).append(',')
                    .append(csv(d.type())).append(',')
                    .append(meta != null && meta.trusted() ? "Trusted" : "Unknown").append(',')
                    .append(csv(ports)).append(',')
                    .append(csv(risks)).append('\n');
        }
        return sb.toString();
    }

    /**
     * Generates a Markdown LAN inventory and security audit report.
     *
     * @param devices       discovered devices
     * @param metadataStore user nickname/trust metadata store
     * @param openPortsByIp map of IP address to probed open services
     * @return Markdown report text
     */
    public static String exportInventoryMarkdown(
            List<Device> devices,
            NetworkDeviceMetadataStore metadataStore,
            Map<String, List<OpenServiceInfo>> openPortsByIp) {
        StringBuilder sb = new StringBuilder();
        sb.append("# LAN Inventory & Security Audit Report\n\n");
        sb.append("Generated: ").append(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))).append("\n\n");
        sb.append("| Name | IP | MAC | Vendor | Type | Trust | Open Ports | Risks |\n");
        sb.append("|---|---|---|---|---|---|---|---|\n");
        for (Device d : devices) {
            DeviceMetadata meta = metadataStore != null ? metadataStore.get(d.mac(), d.ip()).orElse(null) : null;
            String displayName = (meta != null && !meta.nickname().isBlank()) ? meta.nickname() : d.name();
            List<OpenServiceInfo> svcs = openPortsByIp.getOrDefault(d.ip(), List.of());
            String ports = svcs.stream().map(s -> s.service() + ":" + s.port()).reduce((a, b) -> a + ", " + b).orElse("-");
            String risks = svcs.stream().filter(OpenServiceInfo::risky).map(s -> "⚠ " + s.service() + ":" + s.port()).reduce((a, b) -> a + ", " + b).orElse("None");
            sb.append("| ").append(safeMd(displayName))
                    .append(" | ").append(safeMd(d.ip()))
                    .append(" | ").append(safeMd(d.mac()))
                    .append(" | ").append(safeMd(d.vendor()))
                    .append(" | ").append(safeMd(d.type()))
                    .append(" | ").append(meta != null && meta.trusted() ? "✅ Trusted" : "⚠ Unknown")
                    .append(" | ").append(safeMd(ports))
                    .append(" | ").append(safeMd(risks))
                    .append(" |\n");
        }
        return sb.toString();
    }

    private static String csv(String v) {
        String s = v != null ? v : "";
        return "\"" + s.replace("\"", "\"\"") + "\"";
    }

    private static String safeMd(String v) {
        return v != null ? v.replace("|", "\\|") : "";
    }
}
