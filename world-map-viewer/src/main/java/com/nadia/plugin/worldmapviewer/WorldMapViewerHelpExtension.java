package com.nadia.plugin.worldmapviewer;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code world-map-viewer} plugin into {@code ~/.nadia/help/world-map-viewer/}.
 */
@Extension
public class WorldMapViewerHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "World Map Viewer";
    }

    @Override
    public String getHelpSummary() {
        return "Interactive Leaflet.js World Map Viewer PF4J plugin for Nadia with live OpenSky aviation, FAA Registry, and N2YO satellite tracking.";
    }

    @Override
    public String getHelpCategory() {
        return "Operations & Monitoring";
    }
}
