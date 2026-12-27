package com.nadia.plugin.discord;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaSettingsTabExtension;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import org.pf4j.Extension;

import java.util.Optional;

/**
 * PF4J {@link NadiaSettingsTabExtension} contributing the {@code 🎮 Discord} configuration tab
 * to Nadia's Application Settings view.
 */
@Extension
public class DiscordSettingsTabExtension implements NadiaSettingsTabExtension {

    /**
     * Resolves a localized label with fallback.
     *
     * @param ctx      optional host plugin context
     * @param key      i18n message key
     * @param fallback default English text
     * @return resolved text
     */
    private static String tr(NadiaPluginContext ctx, String key, String fallback) {
        if (ctx == null) return fallback;
        String resolved = ctx.translate(key);
        return (resolved == null || resolved.equals(key)) ? fallback : resolved;
    }

    @Override
    public Optional<Tab> createSettingsTab(NadiaPluginContext context) {
        Tab tab = new Tab(tr(context, "plugin.discord.tab_title", "🎮 Discord"));
        tab.setClosable(false);

        DiscordOmnichannelExtension channel = new DiscordOmnichannelExtension();

        Label heading = new Label(tr(context, "plugin.discord.title", "🎮 Discord Omnichannel Settings"));
        heading.setStyle("-fx-font-size: 16px; -fx-font-weight: bold; -fx-text-fill: -title-color;");

        Label desc = new Label(tr(context, "plugin.discord.desc",
                "Configure your Discord Webhook URL and display label so Nadia and staff personas can deliver messages and alerts to your Discord channel."));
        desc.setWrapText(true);
        desc.setStyle("-fx-font-size: 12px; -fx-text-fill: -text-muted;");

        Label statusBadge = new Label();
        Runnable refreshBadge = () -> {
            boolean ok = channel.isConfigured(context);
            statusBadge.setText(ok ? "● Configured" : "○ Not Configured");
            statusBadge.setStyle("-fx-font-size: 12px; -fx-font-weight: bold; -fx-text-fill: " + (ok ? "#22c55e;" : "#94a3b8;"));
        };
        refreshBadge.run();

        PasswordField webhookField = new PasswordField();
        webhookField.getStyleClass().add("settings-input");
        webhookField.setText(context != null ? context.getProperty(DiscordIntegrationPlugin.PROP_WEBHOOK_URL, "") : "");
        webhookField.setPromptText("https://discord.com/api/webhooks/...");

        TextField labelField = new TextField(
                context != null ? context.getProperty(DiscordIntegrationPlugin.PROP_CHANNEL_LABEL, "Guild #nadia-ops") : "Guild #nadia-ops");
        labelField.getStyleClass().add("settings-input");
        labelField.setPromptText("Guild #nadia-ops");

        Label feedbackLbl = new Label();
        feedbackLbl.setWrapText(true);
        feedbackLbl.setStyle("-fx-font-size: 11.5px; -fx-font-weight: bold; -fx-text-fill: -text-muted;");

        Button saveBtn = new Button("💾 Save Discord Settings");
        saveBtn.getStyleClass().add("settings-btn");
        saveBtn.setStyle("-fx-background-color: -accent-color; -fx-text-fill: #ffffff; -fx-font-weight: bold; "
                + "-fx-background-radius: 6px; -fx-padding: 7 16; -fx-cursor: hand;");
        saveBtn.setOnAction(e -> {
            if (context != null) {
                context.setProperty(DiscordIntegrationPlugin.PROP_WEBHOOK_URL, webhookField.getText().trim());
                context.setProperty(DiscordIntegrationPlugin.PROP_CHANNEL_LABEL, labelField.getText().trim());
                refreshBadge.run();
                feedbackLbl.setStyle("-fx-font-size: 11.5px; -fx-font-weight: bold; -fx-text-fill: #22c55e;");
                feedbackLbl.setText("✅ Saved Discord settings.");
            }
        });

        Button testBtn = new Button("📨 Send Test Message");
        testBtn.getStyleClass().add("settings-btn");
        testBtn.setStyle("-fx-background-color: -window-border; -fx-text-fill: -text-color; -fx-font-weight: bold; "
                + "-fx-background-radius: 6px; -fx-padding: 7 14; -fx-cursor: hand;");
        testBtn.setOnAction(e -> {
            if (context != null) {
                context.setProperty(DiscordIntegrationPlugin.PROP_WEBHOOK_URL, webhookField.getText().trim());
                context.setProperty(DiscordIntegrationPlugin.PROP_CHANNEL_LABEL, labelField.getText().trim());
                refreshBadge.run();
            }
            testBtn.setDisable(true);
            feedbackLbl.setStyle("-fx-font-size: 11.5px; -fx-font-weight: bold; -fx-text-fill: #38bdf8;");
            feedbackLbl.setText("⏳ Sending test message to Discord...");
            Thread.ofVirtual().name("discord-test-msg").start(() -> {
                boolean sent = channel.sendOutboundMessage(null, "✅ Hello from N.A.D.I.A.! Discord omnichannel test succeeded.", context);
                Platform.runLater(() -> {
                    testBtn.setDisable(false);
                    feedbackLbl.setStyle("-fx-font-size: 11.5px; -fx-font-weight: bold; -fx-text-fill: " + (sent ? "#22c55e;" : "#ef4444;"));
                    feedbackLbl.setText(sent ? "✅ Test message delivered to Discord!" : "❌ Failed to send—check Webhook URL.");
                });
            });
        });

        HBox actionRow = new HBox(10, saveBtn, testBtn, feedbackLbl);
        actionRow.setAlignment(Pos.CENTER_LEFT);

        VBox card = new VBox(10,
                statusBadge,
                fieldLabel("Discord Webhook URL:"), webhookField,
                fieldLabel("Channel Display Label:"), labelField,
                actionRow);
        card.setStyle("-fx-background-color: -window-bg; -fx-border-color: -window-border; "
                + "-fx-border-radius: 8px; -fx-background-radius: 8px; -fx-padding: 15px;");

        VBox root = new VBox(12, heading, desc, card);
        root.setPadding(new Insets(16));
        root.getStyleClass().add("settings-tab-content");
        root.setStyle("-fx-background-color: -window-bg;");

        ScrollPane scroll = new ScrollPane(root);
        scroll.setFitToWidth(true);
        scroll.setStyle("-fx-background-color: -window-bg; -fx-background: -window-bg;");
        tab.setContent(scroll);
        return Optional.of(tab);
    }

    /**
     * Creates a bold theme-aware field label.
     *
     * @param text label caption
     * @return styled {@link Label}
     */
    private static Label fieldLabel(String text) {
        Label lbl = new Label(text);
        lbl.setStyle("-fx-text-fill: -text-color; -fx-font-size: 12px; -fx-font-weight: bold;");
        return lbl;
    }
}
