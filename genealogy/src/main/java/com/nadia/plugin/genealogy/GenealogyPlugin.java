package com.nadia.plugin.genealogy;

import com.nadia.app.plugin.api.NadiaPlugin;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.plugin.genealogy.model.GedcomPerson;
import com.nadia.plugin.genealogy.service.GedcomService;
import org.pf4j.PluginWrapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.Optional;

/**
 * PF4J plugin entrypoint for Nadia's Genealogy plugin:
 * bundles the Genealogist staff persona, Read/Write GEDCOM skills, AI tools,
 * and interactive 3-pane Genealogy Tree view.
 */
public final class GenealogyPlugin extends NadiaPlugin {

    public static final String PLUGIN_ID = "genealogy";
    public static final String PROP_DEFAULT_GEDCOM = "genealogy.defaultGedcomFile";

    private static volatile GedcomService sharedGedcomService;
    private static volatile NadiaPluginContext currentPluginContext;
    private static volatile String selectedPersonId;

    public GenealogyPlugin(PluginWrapper wrapper) {
        super(wrapper);
    }

    @Override
    public void start() {
        super.start();
        currentPluginContext = getPluginContext();
        if (currentPluginContext != null) {
            currentPluginContext.registerPropertiesWithDescriptions(
                    Map.of(PROP_DEFAULT_GEDCOM, "Default GEDCOM (.ged) file automatically loaded when opening the Genealogy view"),
                    "Plugin: Genealogy"
            );
        }
    }

    @Override
    public void stop() {
        selectedPersonId = null;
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
     * Tracks the currently selected individual ID for report generation and AI tools.
     */
    public static void updateSelectedPerson(GedcomPerson person) {
        selectedPersonId = person != null ? person.getId() : null;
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

    /**
     * Copies the specified GEDCOM file into the matching Nadia project directory under
     * {@code ~/.nadia/session/projects/<projectName>/<filename>} and records it as the default
     * GEDCOM file loaded automatically when the Genealogy view opens.
     *
     * @param sourceGedcom path to the currently loaded GEDCOM file
     * @return path to the copied default GEDCOM file inside {@code .nadia}
     * @throws IOException if copying or persisting the default path fails
     */
    public static Path makeDefaultGedcomFile(Path sourceGedcom) throws IOException {
        if (sourceGedcom == null || !Files.exists(sourceGedcom)) {
            throw new IOException("GEDCOM file does not exist: " + sourceGedcom);
        }
        String fileName = sourceGedcom.getFileName().toString();
        String baseName = fileName.replaceAll("(?i)\\.(ged|gedcom)$", "").trim();
        if (baseName.isBlank()) {
            baseName = "Genealogy";
        }

        // Resolve/create the matching project directory under ~/.nadia/session/projects/<baseName>
        Path projectDir = ensureProjectForGedcomFile(sourceGedcom).orElse(null);
        if (projectDir == null) {
            NadiaPluginContext ctx = currentPluginContext;
            Path nadiaHome = (ctx != null && ctx.getNadiaHomeDir() != null)
                    ? ctx.getNadiaHomeDir()
                    : Path.of(System.getProperty("user.home"), ".nadia");
            projectDir = nadiaHome.resolve("session").resolve("projects").resolve(baseName);
        }
        Files.createDirectories(projectDir);

        Path targetPath = projectDir.resolve(fileName).toAbsolutePath().normalize();
        Path normalizedSource = sourceGedcom.toAbsolutePath().normalize();
        if (!normalizedSource.equals(targetPath)) {
            Files.copy(normalizedSource, targetPath, StandardCopyOption.REPLACE_EXISTING);
        }

        // Persist default GEDCOM path in both Nadia properties and plugin data directory
        NadiaPluginContext ctx = currentPluginContext;
        if (ctx != null) {
            ctx.setProperty(PROP_DEFAULT_GEDCOM, targetPath.toString());
            Path dataDir = ctx.getPluginDataDir(PLUGIN_ID);
            if (dataDir != null) {
                Files.createDirectories(dataDir);
                Files.writeString(dataDir.resolve("default-gedcom.txt"), targetPath.toString(), StandardCharsets.UTF_8);
            }
        }
        return targetPath;
    }

    /**
     * Returns the configured default GEDCOM file (copied into its project directory) if one has
     * been set and exists on disk, falling back to any {@code .ged} file inside the active project.
     *
     * @return optional path to the default {@code .ged} file
     */
    public static Optional<Path> getDefaultGedcomFile() {
        NadiaPluginContext ctx = currentPluginContext;
        if (ctx != null) {
            String propVal = ctx.getProperty(PROP_DEFAULT_GEDCOM, "");
            if (propVal != null && !propVal.isBlank()) {
                Path p = Path.of(propVal.trim());
                if (Files.exists(p)) {
                    return Optional.of(p);
                }
            }
        }
        try {
            Path dataDir = (ctx != null && ctx.getPluginDataDir(PLUGIN_ID) != null)
                    ? ctx.getPluginDataDir(PLUGIN_ID)
                    : Path.of(System.getProperty("user.home"), ".nadia", "plugins", "data", PLUGIN_ID);
            Path marker = dataDir.resolve("default-gedcom.txt");
            if (Files.exists(marker)) {
                String saved = Files.readString(marker, StandardCharsets.UTF_8).trim();
                if (!saved.isBlank()) {
                    Path p = Path.of(saved);
                    if (Files.exists(p)) {
                        return Optional.of(p);
                    }
                }
            }
        } catch (Exception ignored) {
            // Ignore fallback read errors
        }
        if (ctx != null && ctx.getActiveProjectDir().isPresent()) {
            Path projectDir = ctx.getActiveProjectDir().get();
            try (var stream = Files.list(projectDir)) {
                Optional<Path> projectGed = stream
                        .filter(Files::isRegularFile)
                        .filter(p -> {
                            String n = p.getFileName().toString().toLowerCase();
                            return n.endsWith(".ged") || n.endsWith(".gedcom");
                        })
                        .findFirst();
                if (projectGed.isPresent()) {
                    return projectGed;
                }
            } catch (Exception ignored) {
                // Ignore directory scan errors
            }
        }
        return Optional.empty();
    }
}
