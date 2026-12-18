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
        // NadiaPluginContext.translate returns the raw key when unresolved
        return (resolved == null || resolved.equals(key)) ? fallback : resolved;
    }

    @Override
    public Optional<PluginDockableDescriptor> createDockableWindow(NadiaPluginContext context) {
        PhilipsHueRuntime runtime = PhilipsHueRuntime.getOrCreate(context);
        return Optional.of(new PluginDockableDescriptor(
                PhilipsHueRuntime.DOCKABLE_ID,
                tr(context, "plugin.hue.title", "💡 Philips Hue"),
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
