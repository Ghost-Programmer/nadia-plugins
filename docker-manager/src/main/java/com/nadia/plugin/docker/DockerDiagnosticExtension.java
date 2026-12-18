package com.nadia.plugin.docker;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import org.pf4j.Extension;

import java.util.List;

/**
 * PF4J {@link NadiaDiagnosticExtension} checking local Docker CLI and daemon availability.
 */
@Extension
public class DockerDiagnosticExtension implements NadiaDiagnosticExtension {

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(
                PluginDiagnosticProbe.of(
                        "docker_daemon",
                        "Docker Manager: CLI & Daemon Readiness",
                        PluginDiagnosticCategory.EXTERNAL,
                        "Verifies Docker CLI is on PATH and daemon responds to 'docker version'",
                        ctx -> {
                            try {
                                DockerTool.ProcessOutput out = DockerTool.runProcess(List.of("docker", "version", "--format", "{{.Client.Version}}"), 5);
                                if (out.finished() && out.exitCode() == 0) {
                                    return PluginDiagnosticResult.passed("Docker CLI reachable (v" + out.output().trim() + ")");
                                }
                                return PluginDiagnosticResult.warning("Docker CLI returned exit code " + out.exitCode(), out.output());
                            } catch (Exception e) {
                                return PluginDiagnosticResult.warning("Docker CLI not available: " + e.getMessage());
                            }
                        }
                )
        );
    }
}
