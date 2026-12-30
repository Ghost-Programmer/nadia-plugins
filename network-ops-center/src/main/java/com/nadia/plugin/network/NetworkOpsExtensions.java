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
import com.nadia.plugin.network.service.NetworkToolsHelper;
import com.nadia.plugin.network.service.NetworkToolsHelper.OpenServiceInfo;
import com.nadia.plugin.network.store.NetworkDeviceMetadataStore;
import com.nadia.plugin.network.store.NetworkDeviceMetadataStore.DeviceMetadata;
import com.nadia.plugin.network.ui.NetworkOpsWindowView;
import com.nadia.plugin.network.ui.NetworkPrinter2DPanel;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.pf4j.Extension;

import java.awt.Desktop;
import java.io.File;
import java.net.URI;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * PF4J UI &amp; Diagnostic extensions for {@code network-ops-center}, contributing individual
 * device cards for discovered **2D Network Printers** (with live IPP telemetry &amp; controls)
 * and **Network Topology Devices** (with port probing, Wake-on-LAN, trust badges, custom
 * nicknames, live ping latency, and protocol launchers) to Nadia's Smart Home &amp; Devices Hub.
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
                        rt.getDeviceMetadataStore(),
                        rt.getSpringDiscoveryService(),
                        rt.getDockerMonitorService(),
                        context,
                        context != null ? context::requestDeviceHubRefresh : null)));
    }

    /**
     * Pushes individual live device cards for discovered 2D Network Printers (printer icon + web/IPP
     * access) and Network Topology devices (type-specific icons + port probe, WoL, trust labeling,
     * live ping, and direct protocol launchers) when running on an approved zero-trust network.
     *
     * @param context host {@link NadiaPluginContext}
     * @return list of per-device {@link PluginDeviceCardDescriptor} instances
     */
    @Override
    public List<PluginDeviceCardDescriptor> createDeviceCards(NadiaPluginContext context) {
        NetworkOpsRuntime rt = NetworkOpsRuntime.getOrCreate(context);
        NetworkScannerService scanner = rt.getNetworkScannerService();
        NetworkDeviceMetadataStore metadataStore = rt.getDeviceMetadataStore();
        Runnable refreshHub = context != null ? context::requestDeviceHubRefresh : null;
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

        // 2. Network Topology Devices (icon depicting the device type + custom nickname support)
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
                    DeviceMetadata meta = metadataStore != null
                            ? metadataStore.get(dev.mac(), dev.ip()).orElse(null)
                            : null;
                    String icon = resolveDeviceTypeIcon(dev);
                    String defaultTitle = (dev.name() != null && !dev.name().isBlank() && !"Unknown".equalsIgnoreCase(dev.name()))
                            ? dev.name()
                            : dev.ip();
                    String title = (meta != null && !meta.nickname().isBlank()) ? meta.nickname() : defaultTitle;
                    String sub = dev.ip() + (dev.vendor() != null && !dev.vendor().isBlank() && !"Unknown".equalsIgnoreCase(dev.vendor())
                            ? " • " + dev.vendor() : "");
                    cards.add(new PluginDeviceCardDescriptor(
                            "net-device-" + dev.ip(),
                            icon,
                            title,
                            sub,
                            "Network",
                            () -> buildNetworkDeviceCardBody(scanner, metadataStore, dev, refreshHub)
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
     * Resolves an intuitive single-codepoint icon depicting the network device type based on its
     * detected type, hostname, and MAC vendor.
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
            return "🖨";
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
            return "🖥";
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
     * Builds an interactive card body for a discovered LAN topology device with:
     * <ul>
     *   <li>Live online/latency badge and Trusted/Unknown pill.</li>
     *   <li>One-click common port &amp; service probe with clickable protocol chips and risk warnings.</li>
     *   <li>Wake-on-LAN magic packet launcher (when MAC is known).</li>
     *   <li>Custom nickname, trust toggle, and notes editor modal.</li>
     *   <li>Copy IP/MAC to clipboard and direct HTTP/SMB launchers.</li>
     * </ul>
     *
     * @param scanner       network scanner service
     * @param metadataStore user nickname/trust metadata store
     * @param dev           discovered LAN device
     * @param onHubRefresh  optional callback to refresh the Smart Home &amp; Devices Hub
     * @return JavaFX {@link VBox}
     */
    private static VBox buildNetworkDeviceCardBody(
            NetworkScannerService scanner,
            NetworkDeviceMetadataStore metadataStore,
            Device dev,
            Runnable onHubRefresh) {

        VBox root = new VBox(8);

        DeviceMetadata initialMeta = metadataStore != null
                ? metadataStore.get(dev.mac(), dev.ip()).orElse(null)
                : null;

        // 1. Live Reachability + Trust Badge Row
        Label latencyPill = new Label("⏳ Checking...");
        latencyPill.setStyle("-fx-font-size: 10.5px; -fx-font-weight: bold; -fx-text-fill: -text-muted; "
                + "-fx-background-color: -input-bg; -fx-border-color: -input-border; "
                + "-fx-border-radius: 10; -fx-background-radius: 10; -fx-padding: 2 8;");

        Label trustPill = new Label();
        applyTrustBadgeStyle(trustPill, initialMeta != null && initialMeta.trusted());

        Region topSpacer = new Region();
        HBox.setHgrow(topSpacer, Priority.ALWAYS);

        HBox badgeRow = new HBox(6, latencyPill, trustPill, topSpacer);
        badgeRow.setAlignment(Pos.CENTER_LEFT);

        // Background reachability check on card load
        Thread.ofVirtual().name("net-card-init-ping").start(() -> {
            long ms = NetworkToolsHelper.pingHostMs(dev.ip());
            Platform.runLater(() -> updateLatencyPill(latencyPill, ms));
        });

        // 2. MAC & Device Type + Notes
        String macText = (dev.mac() != null && !dev.mac().isBlank()) ? dev.mac() : "Unknown";
        Label metaLbl = new Label("MAC: " + macText
                + (dev.type() != null && !dev.type().isBlank() ? " • " + dev.type() : ""));
        metaLbl.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 11px;");
        metaLbl.setWrapText(true);

        Label notesLbl = new Label(initialMeta != null && !initialMeta.notes().isBlank() ? "📝 " + initialMeta.notes() : "");
        notesLbl.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 10.5px; -fx-font-style: italic;");
        notesLbl.setWrapText(true);
        notesLbl.setVisible(!notesLbl.getText().isBlank());
        notesLbl.setManaged(!notesLbl.getText().isBlank());

        // 3. Feedback status label & Open Ports chip container
        Label statusLbl = new Label("");
        statusLbl.setStyle("-fx-text-fill: #7dd3fc; -fx-font-size: 11px;");
        statusLbl.setWrapText(true);
        statusLbl.setVisible(false);
        statusLbl.setManaged(false);

        FlowPane portsPane = new FlowPane(5, 5);
        portsPane.setVisible(false);
        portsPane.setManaged(false);

        // 4. Action Buttons Row
        FlowPane actions = new FlowPane(6, 6);
        actions.setAlignment(Pos.CENTER_LEFT);

        Button pingBtn = netBtn("📡 Ping", "#10b981", () -> {
            setStatus(statusLbl, "⏳ Pinging " + dev.ip() + "...", "#7dd3fc");
            Thread.ofVirtual().name("net-dev-ping").start(() -> {
                long ms = NetworkToolsHelper.pingHostMs(dev.ip());
                NodeDetails details = scanner.getNodeDetails(dev.ip());
                Platform.runLater(() -> {
                    updateLatencyPill(latencyPill, ms);
                    if (details != null) {
                        setStatus(statusLbl, "🟢 " + details.hostname() + " (" + details.pingTime() + ")", "#6ee7b7");
                    } else if (ms >= 0) {
                        setStatus(statusLbl, "🟢 Reachable (" + ms + " ms)", "#6ee7b7");
                    } else {
                        setStatus(statusLbl, "⚠ Host unreachable", "#fbbf24");
                    }
                });
            });
        });

        Button probeBtn = netBtn("🔍 Probe Ports", "#6366f1", () -> {
            setStatus(statusLbl, "⏳ Probing common service ports on " + dev.ip() + "...", "#a5b4fc");
            Thread.ofVirtual().name("net-dev-probe").start(() -> {
                List<OpenServiceInfo> open = NetworkToolsHelper.probeCommonServices(scanner, dev.ip());
                Platform.runLater(() -> {
                    portsPane.getChildren().clear();
                    if (open.isEmpty()) {
                        portsPane.setVisible(false);
                        portsPane.setManaged(false);
                        setStatus(statusLbl, "ℹ No common service ports responded on " + dev.ip(), "#94a3b8");
                    } else {
                        long riskyCount = open.stream().filter(OpenServiceInfo::risky).count();
                        for (OpenServiceInfo svc : open) {
                            portsPane.getChildren().add(buildServiceChip(dev.ip(), svc, statusLbl));
                        }
                        portsPane.setVisible(true);
                        portsPane.setManaged(true);
                        if (riskyCount > 0) {
                            setStatus(statusLbl, "⚠ " + open.size() + " open ports (" + riskyCount + " risky) — click chips to open", "#fca5a5");
                        } else {
                            setStatus(statusLbl, "✅ " + open.size() + " open services found — click chips to launch", "#6ee7b7");
                        }
                    }
                });
            });
        });

        Button webBtn = netBtn("🌐 HTTP", "#38bdf8", () -> openInBrowser("http://" + dev.ip()));
        Button smbBtn = netBtn("📂 SMB", "#0ea5e9", () -> openSmbShare(dev.ip(), statusLbl));

        Button copyBtn = netBtn("📋 Copy IP/MAC", "#64748b", () -> {
            ClipboardContent cc = new ClipboardContent();
            cc.putString(dev.ip() + ("Unknown".equalsIgnoreCase(macText) ? "" : " (" + macText + ")"));
            Clipboard.getSystemClipboard().setContent(cc);
            setStatus(statusLbl, "📋 Copied " + dev.ip() + " to clipboard", "#cbd5e1");
        });

        Button labelBtn = netBtn("🏷 Label", "#f59e0b", () ->
                showEditDeviceDialog(root, dev, metadataStore, saved -> {
                    applyTrustBadgeStyle(trustPill, saved.trusted());
                    if (!saved.notes().isBlank()) {
                        notesLbl.setText("📝 " + saved.notes());
                        notesLbl.setVisible(true);
                        notesLbl.setManaged(true);
                    } else {
                        notesLbl.setText("");
                        notesLbl.setVisible(false);
                        notesLbl.setManaged(false);
                    }
                    setStatus(statusLbl, "✅ Saved device profile", "#6ee7b7");
                    if (onHubRefresh != null) {
                        onHubRefresh.run();
                    }
                }));

        actions.getChildren().addAll(pingBtn, probeBtn, webBtn, smbBtn);

        if (!"Unknown".equalsIgnoreCase(macText) && macText.length() >= 11) {
            Button wolBtn = netBtn("⚡ WoL", "#eab308", () -> {
                setStatus(statusLbl, "⏳ Sending Wake-on-LAN magic packet...", "#fde047");
                Thread.ofVirtual().name("net-dev-wol").start(() -> {
                    String result = NetworkToolsHelper.sendWakeOnLan(macText);
                    Platform.runLater(() -> setStatus(statusLbl, "⚡ " + result, "#fde047"));
                });
            });
            wolBtn.setTooltip(new Tooltip("Send Wake-on-LAN UDP magic packet to " + macText));
            actions.getChildren().add(wolBtn);
        }

        actions.getChildren().addAll(labelBtn, copyBtn);

        root.getChildren().addAll(badgeRow, metaLbl, notesLbl, actions, portsPane, statusLbl);
        return root;
    }

    /**
     * Builds a clickable service chip for an open port, coloring risky exposures in red and
     * attaching banner tooltips and protocol launchers.
     *
     * @param ip        device IP address
     * @param svc       discovered service info
     * @param statusLbl status feedback label
     * @return clickable {@link Button} chip
     */
    private static Button buildServiceChip(String ip, OpenServiceInfo svc, Label statusLbl) {
        String text = (svc.risky() ? "⚠ " : "") + svc.service() + ":" + svc.port();
        Button chip = new Button(text);
        if (svc.risky()) {
            chip.setStyle("-fx-background-color: rgba(239, 68, 68, 0.20); -fx-text-fill: #fca5a5; "
                    + "-fx-border-color: rgba(239, 68, 68, 0.60); -fx-border-radius: 10; -fx-background-radius: 10; "
                    + "-fx-font-size: 10.5px; -fx-font-weight: bold; -fx-padding: 2 8; -fx-cursor: hand;");
        } else {
            chip.setStyle("-fx-background-color: rgba(56, 189, 248, 0.16); -fx-text-fill: #bae6fd; "
                    + "-fx-border-color: rgba(56, 189, 248, 0.45); -fx-border-radius: 10; -fx-background-radius: 10; "
                    + "-fx-font-size: 10.5px; -fx-font-weight: bold; -fx-padding: 2 8; -fx-cursor: hand;");
        }
        String tip = svc.service() + " on port " + svc.port()
                + (svc.risky() ? " [Security Risk]" : "")
                + (!svc.banner().isBlank() ? "\nBanner: " + svc.banner() : "");
        chip.setTooltip(new Tooltip(tip));
        chip.setOnAction(e -> {
            switch (svc.port()) {
                case 80, 5000, 8080 -> openInBrowser("http://" + ip + (svc.port() == 80 ? "" : ":" + svc.port()));
                case 443, 8443 -> openInBrowser("https://" + ip + (svc.port() == 443 ? "" : ":" + svc.port()));
                case 445 -> openSmbShare(ip, statusLbl);
                default -> {
                    ClipboardContent cc = new ClipboardContent();
                    cc.putString(ip + ":" + svc.port());
                    Clipboard.getSystemClipboard().setContent(cc);
                    setStatus(statusLbl, "📋 Copied " + ip + ":" + svc.port() + " (" + svc.service() + ")", "#bae6fd");
                }
            }
        });
        return chip;
    }

    /**
     * Opens a themed modal dialog to edit a device's custom nickname, Trusted/Known status, and notes.
     *
     * @param ownerNode     node whose scene/window owns the modal
     * @param dev           target LAN device
     * @param metadataStore persistence store
     * @param onSaved       callback invoked on the FX thread after saving
     */
    public static void showEditDeviceDialog(
            Node ownerNode,
            Device dev,
            NetworkDeviceMetadataStore metadataStore,
            java.util.function.Consumer<DeviceMetadata> onSaved) {
        if (metadataStore == null || dev == null) return;
        DeviceMetadata existing = metadataStore.get(dev.mac(), dev.ip()).orElse(null);

        Dialog<DeviceMetadata> dialog = new Dialog<>();
        dialog.setTitle("🏷 Edit Network Device Profile");
        dialog.setHeaderText("Customize label, trust status, and notes for " + dev.ip());
        if (ownerNode != null && ownerNode.getScene() != null) {
            if (ownerNode.getScene().getWindow() != null) {
                dialog.initOwner(ownerNode.getScene().getWindow());
            }
            dialog.getDialogPane().getStylesheets().addAll(ownerNode.getScene().getStylesheets());
        }
        dialog.getDialogPane().setStyle("-fx-background-color: -window-bg; -fx-border-color: -window-border;");

        ButtonType saveType = new ButtonType("Save", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(saveType, ButtonType.CANCEL);

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(14, 16, 10, 16));

        Label nickLbl = new Label("Nickname:");
        nickLbl.setStyle("-fx-text-fill: -text-color; -fx-font-weight: bold;");
        TextField nickField = new TextField(existing != null ? existing.nickname() : "");
        nickField.setPromptText(dev.name() != null ? dev.name() : dev.ip());
        nickField.getStyleClass().add("settings-input");
        nickField.setPrefWidth(260);

        CheckBox trustedBox = new CheckBox("Mark as Trusted / Known Device");
        trustedBox.setSelected(existing != null && existing.trusted());
        trustedBox.setStyle("-fx-text-fill: -text-color;");

        Label notesLbl = new Label("Notes:");
        notesLbl.setStyle("-fx-text-fill: -text-color; -fx-font-weight: bold;");
        TextArea notesArea = new TextArea(existing != null ? existing.notes() : "");
        notesArea.setPromptText("Location, owner, VLAN, or static DHCP notes...");
        notesArea.setPrefRowCount(3);
        notesArea.setWrapText(true);
        notesArea.getStyleClass().add("settings-input");

        grid.add(nickLbl, 0, 0);
        grid.add(nickField, 1, 0);
        grid.add(trustedBox, 1, 1);
        grid.add(notesLbl, 0, 2);
        grid.add(notesArea, 1, 2);

        dialog.getDialogPane().setContent(grid);
        dialog.setResultConverter(btn -> {
            if (btn == saveType) {
                return metadataStore.save(dev.mac(), dev.ip(), nickField.getText(), trustedBox.isSelected(), notesArea.getText());
            }
            return null;
        });

        dialog.showAndWait().ifPresent(saved -> {
            if (onSaved != null) {
                onSaved.accept(saved);
            }
        });
    }

    /**
     * Styles the Trusted/Unknown status pill consistently.
     *
     * @param pill    target label
     * @param trusted {@code true} for Trusted, {@code false} for Unknown
     */
    private static void applyTrustBadgeStyle(Label pill, boolean trusted) {
        if (trusted) {
            pill.setText("✅ Trusted");
            pill.setStyle("-fx-font-size: 10.5px; -fx-font-weight: bold; -fx-text-fill: #6ee7b7; "
                    + "-fx-background-color: rgba(16, 185, 129, 0.16); -fx-border-color: rgba(16, 185, 129, 0.45); "
                    + "-fx-border-radius: 10; -fx-background-radius: 10; -fx-padding: 2 8;");
        } else {
            pill.setText("⚠ Unknown");
            pill.setStyle("-fx-font-size: 10.5px; -fx-font-weight: bold; -fx-text-fill: #fbbf24; "
                    + "-fx-background-color: rgba(245, 158, 11, 0.16); -fx-border-color: rgba(245, 158, 11, 0.45); "
                    + "-fx-border-radius: 10; -fx-background-radius: 10; -fx-padding: 2 8;");
        }
    }

    /**
     * Updates the mini online/latency pill color and text.
     *
     * @param pill target label
     * @param ms   latency in milliseconds, or {@code -1} when offline
     */
    private static void updateLatencyPill(Label pill, long ms) {
        if (ms >= 0) {
            pill.setText("🟢 " + ms + " ms");
            pill.setStyle("-fx-font-size: 10.5px; -fx-font-weight: bold; -fx-text-fill: #6ee7b7; "
                    + "-fx-background-color: rgba(16, 185, 129, 0.14); -fx-border-color: rgba(16, 185, 129, 0.40); "
                    + "-fx-border-radius: 10; -fx-background-radius: 10; -fx-padding: 2 8;");
        } else {
            pill.setText("🔴 Offline");
            pill.setStyle("-fx-font-size: 10.5px; -fx-font-weight: bold; -fx-text-fill: #fca5a5; "
                    + "-fx-background-color: rgba(239, 68, 68, 0.14); -fx-border-color: rgba(239, 68, 68, 0.40); "
                    + "-fx-border-radius: 10; -fx-background-radius: 10; -fx-padding: 2 8;");
        }
    }

    /**
     * Displays a status message in the card's feedback label.
     *
     * @param label    feedback label
     * @param text     message text
     * @param hexColor text color
     */
    private static void setStatus(Label label, String text, String hexColor) {
        label.setText(text);
        label.setStyle("-fx-text-fill: " + hexColor + "; -fx-font-size: 11px;");
        label.setVisible(true);
        label.setManaged(true);
    }

    /**
     * Opens a Windows/OS SMB share path ({@code \\<ip>}) or copies it to clipboard as fallback.
     *
     * @param ip        device IP address
     * @param statusLbl status feedback label
     */
    private static void openSmbShare(String ip, Label statusLbl) {
        String unc = "\\\\" + ip;
        Thread.ofVirtual().name("net-card-smb").start(() -> {
            try {
                if (Desktop.isDesktopSupported()) {
                    Desktop.getDesktop().open(new File(unc));
                    Platform.runLater(() -> setStatus(statusLbl, "📂 Opened " + unc, "#7dd3fc"));
                    return;
                }
            } catch (Exception ignored) {
                // Fallback to clipboard
            }
            Platform.runLater(() -> {
                ClipboardContent cc = new ClipboardContent();
                cc.putString(unc);
                Clipboard.getSystemClipboard().setContent(cc);
                setStatus(statusLbl, "📋 Copied SMB path " + unc, "#7dd3fc");
            });
        });
    }

    /**
     * Opens a device's HTTP/HTTPS admin/status URL in the system default web browser.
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
                ),
                PluginDiagnosticProbe.of(
                        "network_spring_discovery",
                        "Network Ops Center: Spring Discovery & Actuator",
                        PluginDiagnosticCategory.EXTERNAL,
                        "Reports configured Spring Discovery Servers and cached discovered Spring server counts",
                        ctx -> {
                            NetworkOpsRuntime rt = NetworkOpsRuntime.getOrCreate(ctx);
                            int registries = rt.getSpringDiscoveryService().listDiscoveryServers().size();
                            int instances = rt.getSpringDiscoveryService().getAllCachedServers().size();
                            if (registries == 0) {
                                return PluginDiagnosticResult.passed("No Spring Discovery Servers configured yet (ready)");
                            }
                            return PluginDiagnosticResult.passed(
                                    registries + " discovery server(s) configured, " + instances + " cached Spring instance(s)");
                        }
                )
        );
    }
}
