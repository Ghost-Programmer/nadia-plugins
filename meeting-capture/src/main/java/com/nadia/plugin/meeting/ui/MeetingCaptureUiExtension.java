package com.nadia.plugin.meeting.ui;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaUiExtension;
import com.nadia.app.plugin.api.PluginDockableDescriptor;
import com.nadia.plugin.meeting.MeetingCapturePlugin;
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
 * PF4J {@link NadiaUiExtension} contributing the dedicated {@code 🎙️ Meeting Capture} BentoFX
 * dockable window and its Settings configuration tab.
 */
@Extension
public class MeetingCaptureUiExtension implements NadiaUiExtension {

    public static final String DOCKABLE_ID = "plugin-meeting-capture";

    @Override
    public Optional<PluginDockableDescriptor> createDockableWindow(NadiaPluginContext context) {
        return Optional.of(new PluginDockableDescriptor(
                DOCKABLE_ID,
                "🎙️ Meeting Capture",
                "left-top",
                () -> new MeetingCaptureView(context)
        ));
    }

    @Override
    public Optional<Tab> createSettingsTab(NadiaPluginContext context) {
        Tab tab = new Tab("🎙️ Meeting Capture");
        tab.setClosable(false);

        Label heading = new Label("🎙️ Meeting Capture & Transcription Settings");
        heading.setStyle("-fx-text-fill: -title-color; -fx-font-size: 16px; -fx-font-weight: bold;");

        Label note = new Label(
                "Leave Whisper URL blank to default automatically to Windows Offline Speech Recognition (zero extra setup).");
        note.setWrapText(true);
        note.setStyle("-fx-text-fill: -text-muted; -fx-font-size: 12px;");

        Label urlLbl = formLabel("Whisper / OpenAI Transcription URL (optional):");
        TextField whisperUrl = new TextField(context != null ? context.getProperty(MeetingCapturePlugin.PROP_WHISPER_URL, "") : "");
        whisperUrl.getStyleClass().add("settings-input");
        whisperUrl.setPromptText("Optional: http://localhost:8178/v1/audio/transcriptions or https://api.openai.com/v1/audio/transcriptions");

        Label keyLbl = formLabel("Whisper API Key (optional):");
        PasswordField whisperKey = new PasswordField();
        whisperKey.getStyleClass().add("settings-input");
        whisperKey.setText(context != null ? context.getProperty(MeetingCapturePlugin.PROP_WHISPER_API_KEY, "") : "");
        whisperKey.setPromptText("Optional Bearer API Key");

        Label modelLbl = formLabel("Whisper Model:");
        TextField whisperModel = new TextField(context != null ? context.getProperty(MeetingCapturePlugin.PROP_WHISPER_MODEL, "whisper-1") : "whisper-1");
        whisperModel.getStyleClass().add("settings-input");

        Label ffmpegLbl = formLabel("FFmpeg Path for WASAPI Speaker Loopback (optional):");
        TextField ffmpegPath = new TextField(context != null ? context.getProperty(MeetingCapturePlugin.PROP_FFMPEG_PATH, "") : "");
        ffmpegPath.getStyleClass().add("settings-input");
        ffmpegPath.setPromptText("Optional path to ffmpeg.exe (auto-detected on PATH if blank)");

        Label savedLabel = new Label("");
        savedLabel.setStyle("-fx-text-fill: #22c55e; -fx-font-size: 12px; -fx-font-weight: bold;");

        Button saveBtn = new Button("💾 Save Meeting Capture Settings");
        saveBtn.getStyleClass().add("settings-btn");
        saveBtn.setStyle("-fx-background-color: -accent-color; -fx-text-fill: #ffffff; -fx-font-weight: bold; "
                + "-fx-background-radius: 6px; -fx-padding: 7 16; -fx-cursor: hand;");
        saveBtn.setOnAction(e -> {
            if (context != null) {
                context.setProperty(MeetingCapturePlugin.PROP_WHISPER_URL, whisperUrl.getText().trim());
                context.setProperty(MeetingCapturePlugin.PROP_WHISPER_API_KEY, whisperKey.getText().trim());
                context.setProperty(MeetingCapturePlugin.PROP_WHISPER_MODEL, whisperModel.getText().trim());
                context.setProperty(MeetingCapturePlugin.PROP_FFMPEG_PATH, ffmpegPath.getText().trim());
                savedLabel.setText("✅ Saved!");
            }
        });

        HBox actionRow = new HBox(12, saveBtn, savedLabel);
        actionRow.setAlignment(Pos.CENTER_LEFT);

        VBox formCard = new VBox(10,
                urlLbl, whisperUrl,
                keyLbl, whisperKey,
                modelLbl, whisperModel,
                ffmpegLbl, ffmpegPath,
                actionRow);
        formCard.setStyle("-fx-background-color: -window-bg; -fx-border-color: -window-border; "
                + "-fx-border-radius: 8px; -fx-background-radius: 8px; -fx-padding: 15px;");

        VBox content = new VBox(12, heading, note, formCard);
        content.setPadding(new Insets(16));
        content.getStyleClass().add("settings-tab-content");
        content.setStyle("-fx-background-color: -window-bg;");

        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.setStyle("-fx-background-color: -window-bg; -fx-background: -window-bg;");

        tab.setContent(scroll);
        return Optional.of(tab);
    }

    /**
     * Creates a theme-aware bold form label for the Meeting Capture settings card.
     *
     * @param text label text
     * @return styled {@link Label}
     */
    private static Label formLabel(String text) {
        Label lbl = new Label(text);
        lbl.setStyle("-fx-text-fill: -text-color; -fx-font-size: 12px; -fx-font-weight: bold;");
        return lbl;
    }
}
