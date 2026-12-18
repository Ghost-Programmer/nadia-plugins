package com.nadia.plugin.worldmap;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaUiExtension;
import com.nadia.app.plugin.api.PluginDockableDescriptor;
import com.nadia.plugin.worldmap.ui.MapWindowView;
import org.pf4j.Extension;

import java.util.Optional;

/**
 * PF4J {@link NadiaUiExtension} contributing the interactive
 * {@link MapWindowView} BentoFX dockable
 * workspace window ({@code "map"} / {@code "🗺️ World Map Viewer"}) to Nadia's
 * desktop shell and View menu.
 */
@Extension
public class WorldMapUiExtension implements NadiaUiExtension {

    /**
     * Default no-arg constructor for PF4J extension instantiation.
     */
    public WorldMapUiExtension() {
    }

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
        WorldMapRuntime runtime = WorldMapRuntime.getOrCreate(context);
        return Optional.of(new PluginDockableDescriptor(
                WorldMapRuntime.DOCKABLE_ID,
                tr(context, "plugin.map.title", "🗺️ World Map Viewer"),
                "left-top",
                () -> new MapWindowView(
                        runtime.getMapService(),
                        runtime.getAviationService(),
                        runtime.getSatelliteService(),
                        runtime.getEarthquakeService(),
                        runtime.getExtractedMapHtmlUri())));
    }
}
