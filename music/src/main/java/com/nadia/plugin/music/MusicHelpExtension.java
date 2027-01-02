package com.nadia.plugin.music;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown help documentation
 * for the {@code music} plugin into {@code ~/.nadia/help/music/}.
 */
@Extension
public final class MusicHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Music";
    }

    @Override
    public String getHelpSummary() {
        return "Compose original music with the Musician staff specialist in ABC Notation, render musical staves in Markdown preview, choose General MIDI instruments, and play scores via abc2midi and javax.sound.midi.";
    }

    @Override
    public String getHelpCategory() {
        return "Productivity & Content";
    }
}
