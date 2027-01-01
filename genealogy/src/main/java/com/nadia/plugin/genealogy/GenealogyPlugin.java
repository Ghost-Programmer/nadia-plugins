package com.nadia.plugin.genealogy;

import com.nadia.app.plugin.api.NadiaPlugin;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.plugin.genealogy.model.GedcomPerson;
import com.nadia.plugin.genealogy.service.GedcomService;
import com.nadia.plugin.genealogy.ui.GenealogistChatPanel;
import org.pf4j.PluginWrapper;

import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * PF4J plugin entrypoint for Nadia's Genealogy plugin:
 * bundles the Genealogist staff persona, Read/Write GEDCOM skills, AI tools,
 * interactive 3-pane Genealogy Tree view, and contextual bottom-panel Genealogist chat.
 */
public final class GenealogyPlugin extends NadiaPlugin {

    public static final String PLUGIN_ID = "genealogy";
    public static final String BOTTOM_CHAT_ID = "genealogy-chat";

    private static volatile GedcomService sharedGedcomService;
    private static volatile NadiaPluginContext currentPluginContext;
    private static volatile GenealogistChatPanel sharedChatPanel;
    private static volatile String selectedPersonId;
    private static final AtomicInteger openViewCount = new AtomicInteger(0);

    public GenealogyPlugin(PluginWrapper wrapper) {
        super(wrapper);
    }

    @Override
    public void start() {
        super.start();
        currentPluginContext = getPluginContext();
    }

    @Override
    public void stop() {
        NadiaPluginContext ctx = currentPluginContext;
        if (ctx != null) {
            ctx.hideBottomPanel(BOTTOM_CHAT_ID);
        }
        openViewCount.set(0);
        sharedChatPanel = null;
        sharedGedcomService = null;
        currentPluginContext = null;
        super.stop();
    }

    public static NadiaPluginContext getCurrentPluginContext() {
        return currentPluginContext;
    }

    public static synchronized GedcomService getOrCreateGedcomService(NadiaPluginContext context) {
        if (context != null) {
            currentPluginContext = context;
        }
        if (sharedGedcomService == null) {
            sharedGedcomService = new GedcomService();
        }
        return sharedGedcomService;
    }

    /**
     * Called when a Genealogy view is attached to Nadia's workspace scene.
     * Shows the direct-to-Genealogist chat tab in Nadia's bottom panel.
     */
    public static void onGenealogyViewOpened() {
        int count = openViewCount.incrementAndGet();
        NadiaPluginContext ctx = currentPluginContext;
        if (count >= 1 && ctx != null) {
            GenealogistChatPanel panel = getOrCreateChatPanel(ctx);
            ctx.showBottomPanel(BOTTOM_CHAT_ID, "🌳 Genealogist Chat", panel);
        }
    }

    /**
     * Called when a Genealogy view is closed/detached from Nadia's workspace scene.
     * Hides the direct-to-Genealogist chat tab from Nadia's bottom panel when no Genealogy views remain open.
     */
    public static void onGenealogyViewClosed() {
        int count = openViewCount.updateAndGet(c -> Math.max(0, c - 1));
        NadiaPluginContext ctx = currentPluginContext;
        if (count == 0 && ctx != null) {
            ctx.hideBottomPanel(BOTTOM_CHAT_ID);
        }
    }

    /**
     * Updates the selected person context badge in the bottom Genealogist chat panel.
     */
    public static void updateSelectedPerson(GedcomPerson person) {
        selectedPersonId = person != null ? person.getId() : null;
        GenealogistChatPanel panel = sharedChatPanel;
        if (panel != null) {
            panel.setSelectedPerson(person);
        }
    }

    public static String getSelectedPersonId() {
        return selectedPersonId;
    }

    /**
     * Creates (or activates if existing) a Nadia Project named after the GEDCOM file's base name.
     *
     * @param gedcomPath path to the opened or saved {@code .ged} file
     * @return optional path to the active project directory
     */
    public static Optional<Path> ensureProjectForGedcomFile(Path gedcomPath) {
        if (gedcomPath == null || gedcomPath.getFileName() == null) {
            return Optional.empty();
        }
        NadiaPluginContext ctx = currentPluginContext;
        if (ctx == null) {
            return Optional.empty();
        }
        String fileName = gedcomPath.getFileName().toString();
        String baseName = fileName.replaceAll("(?i)\\.(ged|gedcom)$", "").trim();
        if (baseName.isBlank()) {
            baseName = "Genealogy";
        }
        return ctx.createOrOpenProject(baseName);
    }

    private static synchronized GenealogistChatPanel getOrCreateChatPanel(NadiaPluginContext ctx) {
        if (sharedChatPanel == null) {
            sharedChatPanel = new GenealogistChatPanel(getOrCreateGedcomService(ctx), ctx);
        }
        return sharedChatPanel;
    }
}
