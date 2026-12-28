package com.nadia.plugin.network;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaUiExtension;
import com.nadia.app.plugin.api.PluginDeviceCardDescriptor;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import com.nadia.app.plugin.api.PluginDockableDescriptor;
import com.nadia.plugin.network.service.NetworkScannerService;
import com.nadia.plugin.network.service.NetworkScannerService.Device;
import com.nadia.plugin.network.service.NetworkScannerService.NodeDetails;
import com.nadia.plugin.network.service.NetworkScannerService.PrinterServiceInfo;
import com.nadia.plugin.network.ui.NetworkOpsWindowView;
import com.nadia.plugin.network.ui.NetworkPrinter2DPanel;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import org.pf4j.Extension;

import java.awt.Desktop;
import java.net.URI;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * PF4J UI &amp; Diagnostic extensions for {@code network-ops-center}, contributing individual
 * device cards for discovered **2D Network Printers** (with printer icon &amp; direct access)
 * and **Network Topology Devices** (with device-type icons) to Nadia's Smart Home &amp; Devices Hub.
 */
@Extension
public class NetworkOpsExtensions implements NadiaUiExtension, NadiaDiagnosticExtension {

    /**
     * Resolves a localized string via {@link NadiaPluginContext#translate(String, Object...)},
     * falling back to {@code fallback} when no context is bound or the key is undefined.
     *
     * @param ctx      optional host plugin context
     * @param key      i18n message key
     * @param fallback default English label when translation is unavailable
     * @return localized string or fallback
     */
    private static String tr(NadiaPluginContext ctx, String key, String fallback) {
        if (ctx == null) return fallback;
        String resolved = ctx.translate(key);
        return (resolved == null || resolved.equals(key)) ? fallback : resolved;
    }

    @Override
    public Optional<PluginDockableDescriptor> createDockableWindow(NadiaPluginContext context) {
        NetworkOpsRuntime rt = NetworkOpsRuntime.getOrCreate(context);
        return Optional.of(new PluginDockableDescriptor(
                NetworkOpsRuntime.DOCKABLE_ID,
                tr(context, "plugin.network.title", "🌐 Network Operations Center"),
                "center-right",
                () -> new NetworkOpsWindowView(
                        rt.getNetworkScannerService(),
                        rt.getPassiveListenerService(),
                        context != null ? context::requestDeviceHubRefresh : null)));
    }

    /**
     * Pushes individual live device cards for discovered 2D Network Printers (printer icon + web/IPP
     * access) and Network Topology devices (type-specific icons + ping/web access) when running on
     * an approved zero-trust network.
     *
     * @param context host {@link NadiaPluginContext}
     * @return list of per-device {@link PluginDeviceCardDescriptor} instances
     */
    @Override
    public List<PluginDeviceCardDescriptor> createDeviceCards(NadiaPluginContext context) {
        NetworkOpsRuntime rt = NetworkOpsRuntime.getOrCreate(context);
        NetworkScannerService scanner = rt.getNetworkScannerService();
        if (!scanner.isCurrentNetworkApproved()) {
            return List.of();
        }

        List<PluginDeviceCardDescriptor> cards = new ArrayList<>();
        Set<String> printerIps = new HashSet<>();

        // 1. 2D Network Printers (dedicated printer icon & direct access)
        try {
            List<PrinterServiceInfo> printers = scanner.discoverPrintersViaMdns();
            if (printers != null) {
                for (PrinterServiceInfo p : printers) {
                    if (p == null || p.ip() == null || p.ip().isBlank()) continue;
                    // Skip Bambu 3D printers here since bambu-printer contributes full 3D printer cards
                    String combined = ((p.modelOrDetails() != null ? p.modelOrDetails() : "") + " " + (p.name() != null ? p.name() : ""))
                            .toLowerCase(Locale.ROOT);
                    if (combined.contains("bambu") || "3D Printer".equalsIgnoreCase(p.printerType())) continue;

                    printerIps.add(p.ip());
                    String title = (p.name() != null && !p.name().isBlank()) ? p.name() : ("Network Printer " + p.ip());
                    String sub = (p.modelOrDetails() != null && !p.modelOrDetails().isBlank() ? p.modelOrDetails() + " • " : "") + p.ip();
                    cards.add(new PluginDeviceCardDescriptor(
                            "net-2d-printer-" + p.ip(),
                            "🖨",
                            title,
                            sub,
                            "2D Printers",
                            () -> new NetworkPrinter2DPanel(scanner, p)
                    ));
                }
            }
        } catch (Exception ignored) {
            // Keep hub resilient if mDNS discovery fails
        }

        // 2. Network Topology Devices (icon depicting the device type)
        try {
            List<Device> devices = scanner.scanDevices();
            if (devices != null) {
                for (Device dev : devices) {
                    if (dev == null || dev.ip() == null || dev.ip().isBlank() || printerIps.contains(dev.ip())) {
                        continue;
                    }
                    // Promote LAN-discovered 2D printers (HP, Epson, Canon, Brother, etc.) into the 2D Printers category
                    if (is2dPrinterDevice(dev)) {
                        printerIps.add(dev.ip());
                        String title = (dev.name() != null && !dev.name().isBlank() && !"Unknown".equalsIgnoreCase(dev.name()))
                                ? dev.name()
                                : ("Network Printer " + dev.ip());
                        String sub = (dev.vendor() != null && !dev.vendor().isBlank() && !"Unknown".equalsIgnoreCase(dev.vendor())
                                ? dev.vendor() + " • " : "") + dev.ip();
                        PrinterServiceInfo synthesized = new PrinterServiceInfo(
                                dev.ip(), dev.mac(), title, "2D Network Printer", dev.vendor(),
                                List.of(631, 9100), List.of("IPP", "HTTP"), dev.vendor(), null);
                        cards.add(new PluginDeviceCardDescriptor(
                                "net-2d-printer-" + dev.ip(),
                                "🖨",
                                title,
                                sub,
                                "2D Printers",
                                () -> new NetworkPrinter2DPanel(scanner, synthesized)
                        ));
                        continue;
                    }
                    String icon = resolveDeviceTypeIcon(dev);
                    String title = (dev.name() != null && !dev.name().isBlank() && !"Unknown".equalsIgnoreCase(dev.name()))
                            ? dev.name()
                            : dev.ip();
                    String sub = dev.ip() + (dev.vendor() != null && !dev.vendor().isBlank() && !"Unknown".equalsIgnoreCase(dev.vendor())
                            ? " • " + dev.vendor() : "");
                    cards.add(new PluginDeviceCardDescriptor(
                            "net-device-" + dev.ip(),
                            icon,
                            title,
                            sub,
                            "Network",
                            () -> buildNetworkDeviceCardBody(scanner, dev)
                    ));
                }
            }
        } catch (Exception ignored) {
            // Keep hub resilient if LAN scan fails
        }

        return cards;
    }

    /**
     * Determines whether a LAN-discovered {@link Device} is a 2D network printer (excluding Bambu 3D printers).
     *
     * @param dev discovered LAN device
     * @return {@code true} if the device is a 2D network printer
     */
    private static boolean is2dPrinterDevice(Device dev) {
        String text = ((dev.type() != null ? dev.type() : "") + " "
                + (dev.name() != null ? dev.name() : "") + " "
                + (dev.vendor() != null ? dev.vendor() : "")).toLowerCase(Locale.ROOT);
        if (text.contains("bambu") || text.contains("3d printer")) {
            return false;
        }
        return text.contains("printer") || text.contains("officejet") || text.contains("laserjet")
                || text.contains("deskjet") || text.contains("epson") || text.contains("canon")
                || text.contains("brother") || text.contains("xerox") || text.contains("lexmark")
                || text.contains("ricoh") || text.contains("kyocera");
    }

    /**
     * Resolves an intuitive icon depicting the network device type based on its detected type,
     * hostname, and MAC vendor.
     *
     * @param dev discovered LAN device
     * @return emoji icon depicting the device category
     */
    private static String resolveDeviceTypeIcon(Device dev) {
        String text = ((dev.type() != null ? dev.type() : "") + " "
                + (dev.name() != null ? dev.name() : "") + " "
                + (dev.vendor() != null ? dev.vendor() : "")).toLowerCase(Locale.ROOT);
        if (text.contains("router") || text.contains("gateway") || text.contains("ubiquiti")
                || text.contains("netgear") || text.contains("asus") || text.contains("tp-link") || text.contains("cisco")) {
            return "🌐";
        }
        if (text.contains("printer") || text.contains("epson") || text.contains("canon")
                || text.contains("brother") || text.contains("xerox") || text.contains("hp inc")) {
            return "🖨️";
        }
        if (text.contains("camera") || text.contains("reolink") || text.contains("hikvision")
                || text.contains("wyze") || text.contains("ring")) {
            return "📷";
        }
        if (text.contains("phone") || text.contains("iphone") || text.contains("android")
                || text.contains("pixel") || text.contains("samsung") || text.contains("mobile")) {
            return "📱";
        }
        if (text.contains("tv") || text.contains("roku") || text.contains("apple tv")
                || text.contains("chromecast") || text.contains("sonos") || text.contains("lg electronics")) {
            return "📺";
        }
        if (text.contains("nas") || text.contains("server") || text.contains("synology")
                || text.contains("qnap") || text.contains("raspberry") || text.contains("proxmox")) {
            return "🖥️";
        }
        if (text.contains("hue") || text.contains("philips") || text.contains("signify") || text.contains("light")) {
            return "💡";
        }
        if (text.contains("switch") || text.contains("access point") || text.contains("wifi") || text.contains("mesh")) {
            return "📡";
        }
        if (text.contains("macbook") || text.contains("laptop") || text.contains("desktop")
                || text.contains("windows") || text.contains("apple") || text.contains("dell")
                || text.contains("lenovo") || text.contains("intel")) {
            return "💻";
        }
        return "🔌";
    }

    /**
     * Builds an interactive card body for a discovered 2D network printer with Web UI access,
     * live IPP status query, and Ping check.
     *
     * @param scanner network scanner service
     * @param printer discovered 2D printer metadata
     * @return JavaFX {@link VBox}
     */
    private static VBox build2dPrinterCardBody(NetworkScannerService scanner, PrinterServiceInfo printer) {
        Label statusLbl = new Label("🖨️ Ready • IPP/HTTP on " + printer.ip());
        statusLbl.setWrapText(true);
        statusLbl.setStyle("-fx-text-fill: #6ee7b7; -fx-font-size: 11px; -fx-font-weight: bold;");

        Button webBtn = netBtn("🌐 Open Web UI", "#38bdf8", () -> openInBrowser("http://" + printer.ip()));
        Button statsBtn = netBtn("📊 Live Status", "#6366f1", () -> Thread.ofVirtual().name("net-2d-ipp").start(() -> {
            PrinterServiceInfo live = scanner.getPrinterLiveStats(printer.ip());
            Platform.runLater(() -> {
                if (live != null && live.stats() != null) {
                    String state = live.stats().printState() != null ? live.stats().printState() : "READY";
                    String msg = live.stats().stateMessage() != null && !live.stats().stateMessage().isBlank()
                            ? " • " + live.stats().stateMessage() : "";
                    String jobs = live.stats().queuedJobs() != null ? " • Jobs: " + live.stats().queuedJobs() : "";
                    statusLbl.setText("🟢 " + state + msg + jobs);
                } else {
                    statusLbl.setText("ℹ️ Printer reachable at " + printer.ip());
                }
            });
        }));
        Button pingBtn = netBtn("📡 Ping", "#10b981", () -> Thread.ofVirtual().name("net-2d-ping").start(() -> {
            NodeDetails details = scanner.getNodeDetails(printer.ip());
            Platform.runLater(() -> statusLbl.setText(details != null
                    ? "📡 Ping: " + details.pingTime()
                    : "⚠️ No ping response"));
        }));

        HBox actions = new HBox(6, webBtn, statsBtn, pingBtn);
        actions.setAlignment(Pos.CENTER_LEFT);
        return new VBox(8, statusLbl, actions);
    }

    /**
     * Builds an interactive card body for a discovered LAN topology device showing its MAC/type
     * and offering live Ping and Web UI access.
     *
     * @param scanner network scanner service
     * @param dev     discovered LAN device
     * @return JavaFX {@link VBox}
     */
    private static VBox buildNetworkDeviceCardBody(NetworkScannerService scanner, Device dev) {
        Label metaLbl = new Label("MAC: " + (dev.mac() != null ? dev.mac() : "Unknown")
                + (dev.type() != null && !dev.type().isBlank() ? " • " + dev.type() : ""));
        metaLbl.setStyle("-fx-text-fill: #94a3b8; -fx-font-size: 11px;");

        Label statusLbl = new Label("");
        statusLbl.setStyle("-fx-text-fill: #7dd3fc; -fx-font-size: 11px;");

        Button pingBtn = netBtn("📡 Ping", "#10b981", () -> Thread.ofVirtual().name("net-dev-ping").start(() -> {
            NodeDetails details = scanner.getNodeDetails(dev.ip());
            Platform.runLater(() -> statusLbl.setText(details != null
                    ? "🟢 " + details.hostname() + " (" + details.pingTime() + ")"
                    : "⚠️ Unreachable"));
        }));
        Button webBtn = netBtn("🌐 Web UI", "#38bdf8", () -> openInBrowser("http://" + dev.ip()));

        HBox actions = new HBox(6, pingBtn, webBtn);
        actions.setAlignment(Pos.CENTER_LEFT);
        return new VBox(7, metaLbl, actions, statusLbl);
    }

    /**
     * Opens a device's HTTP admin/status URL in the system default web browser.
     *
     * @param url target URL
     */
    private static void openInBrowser(String url) {
        Thread.ofVirtual().name("net-card-browser").start(() -> {
            try {
                if (Desktop.isDesktopSupported()) {
                    Desktop.getDesktop().browse(URI.create(url));
                }
            } catch (Exception ignored) {
                // Ignore browser launch errors in headless environments
            }
        });
    }

    /**
     * Creates a compact accent-styled button for network/printer device cards.
     *
     * @param text     button label
     * @param hexColor accent hex color
     * @param action   click handler
     * @return styled {@link Button}
     */
    private static Button netBtn(String text, String hexColor, Runnable action) {
        Button b = new Button(text);
        b.setStyle("-fx-background-color: " + hexColor + "33; -fx-text-fill: #f8fafc; "
                + "-fx-border-color: " + hexColor + "88; -fx-border-radius: 6; -fx-background-radius: 6; "
                + "-fx-font-size: 11px; -fx-font-weight: bold; -fx-padding: 3 8; -fx-cursor: hand;");
        b.setOnAction(e -> action.run());
        return b;
    }

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(
                PluginDiagnosticProbe.of(
                        "network_zero_trust",
                        "Network Ops Center: Zero-Trust & LAN Scanner",
                        PluginDiagnosticCategory.EXTERNAL,
                        "Checks active network interface detection and Zero-Trust approved subnet count",
                        ctx -> {
                            NetworkOpsRuntime rt = NetworkOpsRuntime.getOrCreate(ctx);
                            NetworkScannerService.CurrentNetwork net = rt.getNetworkScannerService().detectCurrentNetwork();
                            int approvedCount = rt.getApprovedNetworkStore().findByApprovedTrue().size();
                            if (net != null && net.isConnected()) {
                                return PluginDiagnosticResult.passed(
                                        "Active subnet " + net.subnetPrefix() + " (approved=" + net.isApproved() + ", saved approved networks=" + approvedCount + ")");
                            }
                            return PluginDiagnosticResult.warning("No active LAN interface detected (saved approved networks=" + approvedCount + ")");
                        }
                )
        );
    }
}
