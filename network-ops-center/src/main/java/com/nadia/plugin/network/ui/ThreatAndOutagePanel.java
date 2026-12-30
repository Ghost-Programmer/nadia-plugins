package com.nadia.plugin.network.ui;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginChatTurn;
import com.nadia.app.plugin.api.PluginI18n;
import com.nadia.app.plugin.api.ui.PluginMarkdownRenderer;
import com.nadia.plugin.network.service.NocEventBus;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.awt.Desktop;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Draggable right-side NOC control panel providing one-click access to
 * {@code CyberThreatBriefingSkill} (CISA KEV, NVD CVEs, Cloudflare Radar L7/BGP, IOC checks)
 * and {@code InternetOutageInvestigatorSkill} (Cloudflare Radar outages/traffic/BGP + GDELT)
 * via the {@code Network Operations Engineer} staff persona.
 *
 * <p><b>Threading Model:</b> UI mutations run on the JavaFX Application Thread; staff queries
 * execute asynchronously on virtual threads.</p>
 */
public class ThreatAndOutagePanel extends VBox {

    /** Optional host plugin context used to invoke {@code Network Operations Engineer}. */
    private final NadiaPluginContext pluginContext;
    /** Shared NOC event bus supplying monitored-systems JSON context and action events. */
    private final NocEventBus nocEventBus;

    /** Input for country ISO-2 code or ASN when investigating Internet outages. */
    private final TextField regionAsnField = new TextField();
    /** Input for IP address, domain, or URL IOC reputation checks. */
    private final TextField iocField = new TextField();
    /** Scrollable Markdown container displaying the latest threat briefing, outage report, or IOC lookup. */
    private final ScrollPane briefingScroll = new ScrollPane();
    /** Inner VBox populated by {@link PluginMarkdownRenderer}. */
    private final VBox briefingMarkdownContainer = new VBox(6);
    /** Raw Markdown backing {@link #briefingMarkdownContainer} for clipboard copy and status checks. */
    private String rawBriefingMarkdown = "";
    /** Inline status feedback label. */
    private final Label statusLabel = new Label("");

    /** Primary action buttons disabled while an investigation is running. */
    private final Button threatBtn;
    private final Button outageBtn;
    private final Button iocBtn;

    /** Guards against concurrent overlapping staff investigations. */
    private final AtomicBoolean investigationRunning = new AtomicBoolean(false);

    /**
     * Constructs a {@code ThreatAndOutagePanel}.
     *
     * @param pluginContext optional host {@link NadiaPluginContext}
     * @param nocEventBus   shared {@link NocEventBus}
     */
    public ThreatAndOutagePanel(NadiaPluginContext pluginContext, NocEventBus nocEventBus) {
        this.pluginContext = pluginContext;
        this.nocEventBus = nocEventBus;

        setSpacing(7);
        setFillWidth(true);
        VBox.setVgrow(this, Priority.ALWAYS);

        // 1. Cyber Threat Briefing button (correlates CISA KEV / NVD against monitored Spring & Docker stack)
        threatBtn = new Button(PluginI18n.t(
                "plugin.network.ui.run_cyber_briefing", "🛡 Cyber Threat Briefing"));
        threatBtn.setMaxWidth(Double.MAX_VALUE);
        threatBtn.setTooltip(new Tooltip(PluginI18n.t(
                "plugin.network.tooltip.run_cyber_briefing",
                "Correlate CISA KEV, NVD CVEs, and Cloudflare Radar threats against your monitored systems")));
        threatBtn.setStyle("-fx-background-color: -accent-color; -fx-text-fill: #ffffff; "
                + "-fx-border-radius: 6px; -fx-background-radius: 6px; "
                + "-fx-font-size: 11px; -fx-font-weight: bold; -fx-padding: 5 10; -fx-cursor: hand;");
        threatBtn.setOnAction(e -> runCyberThreatBriefing());

        // 2. Internet Outage Investigator row (optional country ISO-2 / ASN + button)
        regionAsnField.setPromptText(PluginI18n.t(
                "plugin.network.ui.outage_region_prompt", "Country/ASN (e.g. US, AS7922)"));
        regionAsnField.getStyleClass().add("settings-input");
        HBox.setHgrow(regionAsnField, Priority.ALWAYS);

        outageBtn = new Button(PluginI18n.t("plugin.network.ui.investigate_outage", "🌍 Outage"));
        outageBtn.setTooltip(new Tooltip(PluginI18n.t(
                "plugin.network.tooltip.investigate_outage",
                "Investigate regional Internet outages, BGP hijacks/leaks, and GDELT outage reports")));
        outageBtn.setStyle("-fx-background-color: rgba(245, 158, 11, 0.22); -fx-text-fill: #fde68a; "
                + "-fx-border-color: rgba(245, 158, 11, 0.55); -fx-border-radius: 6px; -fx-background-radius: 6px; "
                + "-fx-font-size: 11px; -fx-font-weight: bold; -fx-padding: 4 9; -fx-cursor: hand;");
        outageBtn.setOnAction(e -> runInternetOutageInvestigation());

        HBox outageRow = new HBox(6, regionAsnField, outageBtn);
        outageRow.setAlignment(Pos.CENTER_LEFT);

        // 3. IOC Reputation Check row (IP, domain, or URL)
        iocField.setPromptText(PluginI18n.t(
                "plugin.network.ui.ioc_prompt", "IOC: IP, domain, or URL..."));
        iocField.getStyleClass().add("settings-input");
        HBox.setHgrow(iocField, Priority.ALWAYS);

        iocBtn = new Button(PluginI18n.t("plugin.network.ui.check_ioc", "🔍 IOC"));
        iocBtn.setTooltip(new Tooltip(PluginI18n.t(
                "plugin.network.tooltip.check_ioc",
                "Check IP/domain/URL reputation across AbuseIPDB, OTX, and URLhaus")));
        iocBtn.setStyle("-fx-background-color: -window-border; -fx-text-fill: -text-color; "
                + "-fx-border-radius: 6px; -fx-background-radius: 6px; "
                + "-fx-font-size: 11px; -fx-font-weight: bold; -fx-padding: 4 9; -fx-cursor: hand;");
        iocBtn.setOnAction(e -> runIocCheck());

        HBox iocRow = new HBox(6, iocField, iocBtn);
        iocRow.setAlignment(Pos.CENTER_LEFT);

        // 4. Briefing Output Header + Copy/Clear buttons
        Label outHeader = new Label(PluginI18n.t(
                "plugin.network.ui.threat_briefing_output", "Intelligence Output"));
        outHeader.setStyle("-fx-text-fill: -title-color; -fx-font-size: 11px; -fx-font-weight: bold;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button mapBtn = smallBtn("🗺 Map", () -> {
            if (pluginContext != null) {
                pluginContext.openDockable("map");
            }
        });
        mapBtn.setTooltip(new Tooltip("Open World Map to view plotted cyber threat & outage flags"));
        Button copyBtn = smallBtn(PluginI18n.t("plugin.network.ui.copy", "📋 Copy"), () -> {
            if (rawBriefingMarkdown != null && !rawBriefingMarkdown.isBlank()) {
                ClipboardContent cc = new ClipboardContent();
                cc.putString(rawBriefingMarkdown);
                Clipboard.getSystemClipboard().setContent(cc);
                statusLabel.setText(PluginI18n.t("plugin.network.ui.briefing_copied", "📋 Output copied to clipboard"));
            }
        });
        Button clearBtn = smallBtn("🗑", () -> setBriefingMarkdown(""));

        HBox outHeaderRow = new HBox(5, outHeader, spacer, mapBtn, copyBtn, clearBtn);
        outHeaderRow.setAlignment(Pos.CENTER_LEFT);

        briefingMarkdownContainer.setPadding(new Insets(10));
        briefingMarkdownContainer.setFillWidth(true);
        briefingMarkdownContainer.setStyle("-fx-background-color: -input-bg;");
        briefingScroll.setContent(briefingMarkdownContainer);
        briefingScroll.setFitToWidth(true);
        briefingScroll.setMinHeight(140);
        briefingScroll.setPrefHeight(220);
        briefingScroll.setStyle("-fx-background: -input-bg; -fx-background-color: -input-bg; "
                + "-fx-border-color: -input-border; -fx-border-radius: 6px; -fx-background-radius: 6px;");
        VBox.setVgrow(briefingScroll, Priority.ALWAYS);
        setBriefingMarkdown("");

        statusLabel.setWrapText(true);
        statusLabel.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 10.5px;");

        getChildren().addAll(threatBtn, outageRow, iocRow, outHeaderRow, briefingScroll, statusLabel);
    }

    /**
     * Invokes {@code Network Operations Engineer} with {@code CyberThreatBriefingSkill} and the
     * live JSON snapshot of monitored systems.
     */
    private void runCyberThreatBriefing() {
        String snapshot = nocEventBus != null
                ? nocEventBus.buildAllMonitoredSystemsJson("Monitored Systems", "On-demand Cyber Threat Briefing")
                : "{}";
        if (nocEventBus != null) {
            nocEventBus.publish(NocEventBus.EVENT_SYSTEM_ACTION, "Threat & Outage Watch",
                    "[cyber_threat_briefing] Requested CISA KEV / NVD / Cloudflare Radar briefing");
        }
        String prompt = "Run a concise Cyber Threat Briefing using CyberThreatBriefingSkill (`cisaSearchKev`, `cisaGetAdvisories`, `nvdGetCve`, `eurepocSearchIncidents`, `cloudflareRadarGetLayer7Attacks`, `cloudflareRadarGetBgpEvents`).\n"
                + "Cross-reference any relevant CVEs against our currently monitored Spring Boot, Java, and Docker systems below, plot each geolocated cyber threat on the World Map using `addMapPin` (`category: \"cyber\"`, color `\"#a855f7\"`, `staffName: \"Network Operations Engineer\"`) and `setFlag`, and archive critical alerts via `storeBriefEntry`.\n\n"
                + "Monitored systems snapshot:\n```json\n" + snapshot + "\n```";
        dispatchToNocEngineer("Cyber Threat Briefing", prompt);
    }

    /**
     * Invokes {@code Network Operations Engineer} with {@code InternetOutageInvestigatorSkill}
     * scoped to the entered country ISO-2 / ASN (or auto-detected local ISP/region if blank).
     */
    private void runInternetOutageInvestigation() {
        String regionOrAsn = regionAsnField.getText() != null ? regionAsnField.getText().trim() : "";
        String target = regionOrAsn.isBlank() ? "local ISP/region (auto-detect via getGeoLocation)" : regionOrAsn;
        if (nocEventBus != null) {
            nocEventBus.publish(NocEventBus.EVENT_SYSTEM_ACTION, target,
                    "[internet_outage_investigation] Requested Cloudflare Radar + GDELT outage investigation");
        }
        String prompt = "Investigate Internet outages and BGP routing anomalies for: **" + target + "** using InternetOutageInvestigatorSkill.\n"
                + "Call `cloudflareRadarGetOutages`, `cloudflareRadarGetTrafficAnomalies`, `cloudflareRadarGetBgpEvents` (`hijacks` and `leaks`), and `gdeltSearchArticles` to classify probable root cause, timeline, and affected ASNs. "
                + "Plot each geolocated outage/disruption on the World Map using `addMapPin` (`category: \"outage\"`, color `\"#f59e0b\"`, `staffName: \"Network Operations Engineer\"`) and `setFlag`.";
        dispatchToNocEngineer("Internet Outage Investigation (" + target + ")", prompt);
    }

    /**
     * Invokes {@code Network Operations Engineer} to check an IP, domain, or URL across
     * AbuseIPDB, AlienVault OTX, and URLhaus.
     */
    private void runIocCheck() {
        String indicator = iocField.getText() != null ? iocField.getText().trim() : "";
        if (indicator.isBlank()) {
            statusLabel.setText("⚠ " + PluginI18n.t(
                    "plugin.network.ui.ioc_required", "Enter an IP, domain, or URL first."));
            return;
        }
        if (nocEventBus != null) {
            nocEventBus.publish(NocEventBus.EVENT_SYSTEM_ACTION, indicator,
                    "[ioc_check] Requested AbuseIPDB / OTX / URLhaus reputation lookup");
        }
        String prompt = "Perform an IOC reputation check for `" + indicator + "` using `abuseIpCheck`, `otxGetIndicator`, and `urlhausLookup` (plus `getGeoLocation` / `whoisLookup` if helpful). "
                + "If the IOC resolves to coordinates and is suspicious or malicious, plot it on the World Map using `addMapPin` (`category: \"cyber\"`, color `\"#ef4444\"`, `staffName: \"Network Operations Engineer\"`) and `setFlag`. Provide a concise verdict (Clean / Suspicious / Malicious) and recommended action.";
        dispatchToNocEngineer("IOC Check: " + indicator, prompt);
    }

    /**
     * Dispatches a prompt to {@code Network Operations Engineer} asynchronously via
     * {@link NadiaPluginContext#submitChatQuery} and renders the Markdown response in
     * {@link #briefingMarkdownContainer}.
     *
     * @param label  human-readable task label
     * @param prompt full prompt text
     */
    private void dispatchToNocEngineer(String label, String prompt) {
        if (pluginContext == null) {
            setBriefingMarkdown("Network Operations Engineer unavailable (no active Nadia host context).");
            return;
        }
        if (!investigationRunning.compareAndSet(false, true)) {
            return;
        }
        setButtonsDisabled(true);
        statusLabel.setText("⏳ " + label + "...");
        setBriefingMarkdown("*⏳ Network Operations Engineer is running: **" + label + "**...*");

        Thread.ofVirtual().name("noc-threat-watch").start(() -> {
            try {
                String sessionId = "noc-threat-watch-" + UUID.randomUUID();
                StringBuilder replyBuf = new StringBuilder();
                List<PluginChatTurn> turns = pluginContext.submitChatQuery(
                        sessionId,
                        prompt,
                        List.of(),
                        "Network Operations Engineer",
                        (staffName, reply) -> {
                            if (reply != null && !reply.isBlank()) {
                                Platform.runLater(() -> setBriefingMarkdown(reply.trim()));
                            }
                        });
                if (turns != null) {
                    for (PluginChatTurn t : turns) {
                        if (t != null && t.text() != null && !t.text().isBlank()) {
                            if (replyBuf.length() > 0) replyBuf.append("\n\n");
                            replyBuf.append(t.text().trim());
                        }
                    }
                }
                String finalOut = replyBuf.toString();
                Platform.runLater(() -> {
                    if (!finalOut.isBlank()) {
                        setBriefingMarkdown(finalOut);
                    } else if (rawBriefingMarkdown.startsWith("*⏳")) {
                        setBriefingMarkdown("*No output returned by Network Operations Engineer.*");
                    }
                    statusLabel.setText("✅ " + label + " complete");
                    setButtonsDisabled(false);
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    setBriefingMarkdown("**⚠ " + label + " failed:** `" + ex.getMessage() + "`");
                    statusLabel.setText("⚠ Investigation failed");
                    setButtonsDisabled(false);
                });
            } finally {
                investigationRunning.set(false);
            }
        });
    }

    /**
     * Renders Markdown into {@link #briefingMarkdownContainer} via Nadia's shared
     * {@link PluginMarkdownRenderer}, or shows the muted placeholder when blank.
     *
     * @param markdown raw CommonMark/GFM text
     */
    private void setBriefingMarkdown(String markdown) {
        rawBriefingMarkdown = markdown != null ? markdown.trim() : "";
        if (rawBriefingMarkdown.isBlank()) {
            Label placeholder = new Label(PluginI18n.t(
                    "plugin.network.ui.threat_briefing_placeholder",
                    "Run a Cyber Threat Briefing, Internet Outage Investigation, or IOC Check to view Network Operations Engineer findings here..."));
            placeholder.setWrapText(true);
            placeholder.setMaxWidth(Double.MAX_VALUE);
            placeholder.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 11px;");
            briefingMarkdownContainer.getChildren().setAll(placeholder);
        } else {
            VBox rendered = PluginMarkdownRenderer.render(rawBriefingMarkdown, this::openExternalUrl);
            rendered.setMaxWidth(Double.MAX_VALUE);
            VBox.setVgrow(rendered, Priority.ALWAYS);
            briefingMarkdownContainer.getChildren().setAll(rendered);
        }
        briefingScroll.setVvalue(0.0);
    }

    /**
     * Opens a clicked Markdown link in the system browser on a virtual thread.
     *
     * @param url external URL to open
     */
    private void openExternalUrl(String url) {
        if (url == null || url.isBlank()) {
            return;
        }
        Thread.ofVirtual().name("noc-open-url").start(() -> {
            try {
                if (Desktop.isDesktopSupported()) {
                    Desktop.getDesktop().browse(URI.create(url));
                }
            } catch (Exception ignored) {
                // Ignore malformed or unsupported desktop URLs
            }
        });
    }

    /**
     * Enables or disables all investigation trigger buttons while a query is in flight.
     *
     * @param disabled {@code true} to disable buttons
     */
    private void setButtonsDisabled(boolean disabled) {
        threatBtn.setDisable(disabled);
        outageBtn.setDisable(disabled);
        iocBtn.setDisable(disabled);
    }

    /**
     * Creates a compact secondary toolbar button.
     *
     * @param text   button label
     * @param action click handler
     * @return styled {@link Button}
     */
    private static Button smallBtn(String text, Runnable action) {
        Button b = new Button(text);
        b.setStyle("-fx-background-color: transparent; -fx-text-fill: -text-muted; "
                + "-fx-border-color: -input-border; -fx-border-radius: 4px; -fx-background-radius: 4px; "
                + "-fx-font-size: 10px; -fx-padding: 1 6; -fx-cursor: hand;");
        b.setOnAction(e -> action.run());
        return b;
    }
}
