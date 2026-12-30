package com.nadia.plugin.meetingcapture;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code meeting-capture} plugin into {@code ~/.nadia/help/meeting-capture/}.
 */
@Extension
public class MeetingCaptureHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Meeting Capture";
    }

    @Override
    public String getHelpSummary() {
        return "Multi-Screen Meeting Capture, Dual-Channel Audio (Mic + Speakers), Always-On-Top Snap Slide Overlay, Transcription (Offline STT / Whisper), and AI Analysis P...";
    }

    @Override
    public String getHelpCategory() {
        return "Productivity & Content";
    }
}
