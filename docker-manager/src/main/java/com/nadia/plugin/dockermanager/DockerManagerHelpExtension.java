package com.nadia.plugin.dockermanager;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code docker-manager} plugin into {@code ~/.nadia/help/docker-manager/}.
 */
@Extension
public class DockerManagerHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Docker Manager";
    }

    @Override
    public String getHelpSummary() {
        return "Docker container lifecycle, log inspection, health auditing, and sandboxed container execution PF4J plugin for Nadia.";
    }

    @Override
    public String getHelpCategory() {
        return "Operations & Monitoring";
    }
}
