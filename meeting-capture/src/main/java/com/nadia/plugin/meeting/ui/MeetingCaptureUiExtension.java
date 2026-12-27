package com.nadia.plugin.meeting.ui;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaUiExtension;
import com.nadia.app.plugin.api.PluginDockableDescriptor;
import com.nadia.plugin.meeting.MeetingCapturePlugin;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.Tab;
import javafx.scene.control.TextField;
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

        Label heading = new Label("Meeting Capture & Transcription Settings");
        heading.setStyle("-fx-text-fill: #f8fafc; -fx-font-size: 14px; -fx-font-weight: bold;");

        Label note = new Label(
                "Leave Whisper URL blank to default automatically to Windows Offline Speech Recognition (zero extra setup).");
        note.setWrapText(true);
        note.setStyle("-fx-text-fill: #94a3b8; -fx-font-size: 12px;");

        TextField whisperUrl = new TextField(context != null ? context.getProperty(MeetingCapturePlugin.PROP_WHISPER_URL, "") : "");
        whisperUrl.setPromptText("Optional: http://localhost:8178/v1/audio/transcriptions or https://api.openai.com/v1/audio/transcriptions");

        PasswordField whisperKey = new PasswordField();
        whisperKey.setText(context != null ? context.getProperty(MeetingCapturePlugin.PROP_WHISPER_API_KEY, "") : "");
        whisperKey.setPromptText("Optional Bearer API Key");

        TextField whisperModel = new TextField(context != null ? context.getProperty(MeetingCapturePlugin.PROP_WHISPER_MODEL, "whisper-1") : "whisper-1");
        TextField ffmpegPath = new TextField(context != null ? context.getProperty(MeetingCapturePlugin.PROP_FFMPEG_PATH, "") : "");
        ffmpegPath.setPromptText("Optional path to ffmpeg.exe (auto-detected on PATH if blank)");

        Label savedLabel = new Label("");
        savedLabel.setStyle("-fx-text-fill: #6ee7b7; -fx-font-weight: bold;");

        Button saveBtn = new Button("Save Meeting Capture Settings");
        saveBtn.setOnAction(e -> {
            if (context != null) {
                context.setProperty(MeetingCapturePlugin.PROP_WHISPER_URL, whisperUrl.getText().trim());
                context.setProperty(MeetingCapturePlugin.PROP_WHISPER_API_KEY, whisperKey.getText().trim());
                context.setProperty(MeetingCapturePlugin.PROP_WHISPER_MODEL, whisperModel.getText().trim());
                context.setProperty(MeetingCapturePlugin.PROP_FFMPEG_PATH, ffmpegPath.getText().trim());
                savedLabel.setText("✅ Saved!");
            }
        });

        VBox content = new VBox(10,
                heading, note,
                new Label("Whisper / OpenAI Transcription URL (optional):"), whisperUrl,
                new Label("Whisper API Key (optional):"), whisperKey,
                new Label("Whisper Model:"), whisperModel,
                new Label("FFmpeg Path for WASAPI Speaker Loopback (optional):"), ffmpegPath,
                saveBtn, savedLabel);
        content.setPadding(new Insets(16));
        tab.setContent(content);
        return Optional.of(tab);
    }
}
