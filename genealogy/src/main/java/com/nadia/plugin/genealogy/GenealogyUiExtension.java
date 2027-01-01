package com.nadia.plugin.genealogy;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaUiExtension;
import com.nadia.app.plugin.api.PluginDockableDescriptor;
import com.nadia.app.plugin.api.PluginFileHandlerDescriptor;
import com.nadia.plugin.genealogy.model.GedcomDocument;
import com.nadia.plugin.genealogy.service.GedcomService;
import com.nadia.plugin.genealogy.ui.GenealogyWindowView;
import org.pf4j.Extension;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * PF4J UI extension registering the dockable {@code Genealogy} workspace and
 * {@code .ged} / {@code .gedcom} Project Files handler.
 */
@Extension
public final class GenealogyUiExtension implements NadiaUiExtension {

    @Override
    public Optional<PluginDockableDescriptor> createDockableWindow(NadiaPluginContext context) {
        GedcomService service = GenealogyPlugin.getOrCreateGedcomService(context);
        return Optional.of(new PluginDockableDescriptor(
                "genealogy",
                "🌳 Genealogy",
                "center",
                () -> new GenealogyWindowView(service, null)
        ));
    }

    @Override
    public List<PluginFileHandlerDescriptor> createFileHandlers(NadiaPluginContext context) {
        GedcomService service = GenealogyPlugin.getOrCreateGedcomService(context);
        return List.of(new PluginFileHandlerDescriptor(
                "genealogy-gedcom-file",
                "GEDCOM Tree (.ged)",
                "🌳",
                List.of(".ged", ".gedcom"),
                "FamilyTree",
                ".ged",
                file -> new GenealogyWindowView(service, file),
                (parentDir, requestedName) -> {
                    try {
                        String clean = (requestedName == null || requestedName.isBlank()) ? "FamilyTree.ged" : requestedName.trim();
                        if (!clean.toLowerCase().endsWith(".ged") && !clean.toLowerCase().endsWith(".gedcom")) {
                            clean = clean + ".ged";
                        }
                        java.io.File target = new java.io.File(parentDir, clean);
                        service.saveFile(new GedcomDocument(), target.toPath());
                        return target;
                    } catch (IOException e) {
                        throw new RuntimeException("Failed to create GEDCOM file: " + e.getMessage(), e);
                    }
                }
        ));
    }
}
