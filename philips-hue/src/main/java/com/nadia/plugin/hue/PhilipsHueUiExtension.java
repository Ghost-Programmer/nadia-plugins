package com.nadia.plugin.hue;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaUiExtension;
import com.nadia.app.plugin.api.PluginDockableDescriptor;
import javafx.scene.control.ScrollPane;
import org.pf4j.Extension;

import java.util.Optional;

/**
 * PF4J {@link NadiaUiExtension} contributing the interactive {@link PhilipsHuePanel}
 * as a BentoFX dockable window ({@code "philips-hue"} / {@code "💡 Philips Hue"}).
 */
@Extension
public class PhilipsHueUiExtension implements NadiaUiExtension {

    @Override
    public Optional<PluginDockableDescriptor> createDockableWindow(NadiaPluginContext context) {
        PhilipsHueRuntime runtime = PhilipsHueRuntime.getOrCreate(context);
        return Optional.of(new PluginDockableDescriptor(
                PhilipsHueRuntime.DOCKABLE_ID,
                "💡 Philips Hue",
                "center-right",
                () -> {
                    PhilipsHuePanel panel = new PhilipsHuePanel(runtime.getHueService());
                    ScrollPane scroll = new ScrollPane(panel);
                    scroll.setFitToWidth(true);
                    scroll.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
                    return scroll;
                }));
    }
}
