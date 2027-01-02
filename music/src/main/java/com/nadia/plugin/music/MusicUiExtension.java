package com.nadia.plugin.music;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaUiExtension;
import com.nadia.app.plugin.api.PluginDockableDescriptor;
import com.nadia.app.plugin.api.PluginFileHandlerDescriptor;
import com.nadia.plugin.music.service.MusicPlaybackService;
import com.nadia.plugin.music.ui.MusicStudioView;
import org.pf4j.Extension;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Optional;

/**
 * PF4J UI extension registering the dockable {@code Music Studio} workspace and
 * the {@code .abc} ABC Notation file handler.
 */
@Extension
public final class MusicUiExtension implements NadiaUiExtension {

    /**
     * Registers the dockable Music Studio window in Nadia's center workspace.
     *
     * @param context host plugin context
     * @return dockable descriptor for Music Studio
     */
    @Override
    public Optional<PluginDockableDescriptor> createDockableWindow(NadiaPluginContext context) {
        MusicPlaybackService playback = MusicPlugin.getOrCreatePlaybackService(context);
        return Optional.of(new PluginDockableDescriptor(
                "music-studio",
                "♪ Music Studio",
                "center",
                () -> new MusicStudioView(context, playback, null)
        ));
    }

    /**
     * Registers the {@code .abc} file handler so Project Files can open and create ABC scores directly.
     *
     * @param context host plugin context
     * @return list containing the {@code .abc} file handler descriptor
     */
    @Override
    public List<PluginFileHandlerDescriptor> createFileHandlers(NadiaPluginContext context) {
        MusicPlaybackService playback = MusicPlugin.getOrCreatePlaybackService(context);
        return List.of(new PluginFileHandlerDescriptor(
                "music-abc-file",
                "ABC Music Score (.abc)",
                "♪",
                List.of(".abc"),
                "NewComposition",
                ".abc",
                file -> new MusicStudioView(context, playback, file),
                (parentDir, requestedName) -> {
                    try {
                        String clean = (requestedName == null || requestedName.isBlank())
                                ? "NewComposition.abc"
                                : requestedName.trim();
                        if (!clean.toLowerCase().endsWith(".abc")) {
                            clean = clean + ".abc";
                        }
                        File target = new File(parentDir, clean);
                        String template = """
                                X:1
                                T:New Composition
                                C:Musician (Nadia)
                                M:4/4
                                L:1/8
                                Q:1/4=120
                                K:C
                                %%MIDI program 0
                                |: C2 E2 G2 c2 | B2 A2 G4 | F2 A2 G2 E2 | D4 C4 :|
                                """;
                        Files.writeString(target.toPath(), template, StandardCharsets.UTF_8);
                        return target;
                    } catch (IOException e) {
                        throw new RuntimeException("Failed to create ABC score file: " + e.getMessage(), e);
                    }
                }
        ));
    }
}
