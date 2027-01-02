package com.nadia.plugin.music;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import com.nadia.plugin.music.service.AudiverisOmrService;
import com.nadia.plugin.music.service.MusicPlaybackService;
import org.pf4j.Extension;

import javax.sound.midi.MidiSystem;
import javax.sound.midi.Sequencer;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * PF4J diagnostic extension reporting {@code abc2midi} binary resolution and
 * {@code javax.sound.midi} sequencer readiness in Nadia's Diagnostics view.
 */
@Extension
public final class MusicDiagnosticExtension implements NadiaDiagnosticExtension {

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(
                PluginDiagnosticProbe.of(
                        "music-abc2midi",
                        "Music: abc2midi Converter",
                        PluginDiagnosticCategory.PLUGINS,
                        "Checks whether external abc2midi is installed or configured for ABC-to-MIDI conversion.",
                        this::probeAbc2Midi
                ),
                PluginDiagnosticProbe.of(
                        "music-javax-midi",
                        "Music: javax.sound.midi Sequencer",
                        PluginDiagnosticCategory.PLUGINS,
                        "Checks whether the JVM javax.sound.midi Sequencer is available for playback.",
                        this::probeSequencer
                ),
                PluginDiagnosticProbe.of(
                        "music-audiveris-omr",
                        "Music: Audiveris OMR Engine",
                        PluginDiagnosticCategory.PLUGINS,
                        "Checks whether Audiveris CLI is installed for deterministic PDF/image sheet music OMR (falls back to Vision AI when absent).",
                        this::probeAudiveris
                )
        );
    }

    /** Probes for the optional Audiveris OMR CLI binary. */
    private PluginDiagnosticResult probeAudiveris(NadiaPluginContext context) {
        AudiverisOmrService omr = new AudiverisOmrService(context, MusicPlugin.getOrCreatePlaybackService(context));
        Optional<Path> path = omr.resolveAudiverisPath();
        if (path.isPresent()) {
            return PluginDiagnosticResult.passed(
                    "Audiveris OMR found at " + path.get(),
                    "Deterministic PDF/image OMR -> MusicXML -> ABC conversion enabled."
            );
        }
        return PluginDiagnosticResult.warning(
                "Audiveris not found (automatically falling back to Vision AI via @Musician)",
                "Install Audiveris (Windows/macOS/Linux) or set music.audiverisPath in Settings -> Properties for deterministic OMR."
        );
    }

    /** Probes for the external {@code abc2midi} converter binary. */
    private PluginDiagnosticResult probeAbc2Midi(NadiaPluginContext context) {
        MusicPlaybackService playback = MusicPlugin.getOrCreatePlaybackService(context);
        Optional<Path> path = playback.resolveAbc2MidiPath();
        if (path.isPresent()) {
            return PluginDiagnosticResult.passed(
                    "abc2midi found at " + path.get(),
                    "Full ABC-to-MIDI conversion enabled."
            );
        }
        return PluginDiagnosticResult.warning(
                "abc2midi not found on PATH (using built-in javax.sound.midi fallback)",
                "Install abcmidi / EasyABC or set nadia.prop.music.abc2midiPath in Settings -> Properties."
        );
    }

    /** Probes for JVM {@link Sequencer} availability. */
    private PluginDiagnosticResult probeSequencer(NadiaPluginContext context) {
        try (Sequencer seq = MidiSystem.getSequencer()) {
            return PluginDiagnosticResult.passed(
                    "MIDI Sequencer available: " + seq.getDeviceInfo().getName(),
                    seq.getDeviceInfo().getDescription()
            );
        } catch (Exception e) {
            return PluginDiagnosticResult.failed(
                    "MIDI Sequencer unavailable: " + e.getMessage(),
                    "Verify system audio / JVM soundbank support."
            );
        }
    }
}
