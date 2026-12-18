package com.nadia.plugin.eurepoc;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import org.pf4j.Extension;

import java.util.List;

/**
 * PF4J {@link NadiaDiagnosticExtension} verifying EuRepoC cyber-incidents runtime and dataset
 * source configuration for the {@code eurepoc-mcp} plugin.
 */
@Extension
public class EuRepoCDiagnosticExtension implements NadiaDiagnosticExtension {

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(PluginDiagnosticProbe.of(
                "config_and_runtime",
                "EuRepoC MCP: Runtime & Dataset Source",
                PluginDiagnosticCategory.PLUGINS,
                "Verifies EuRepoCRuntime client readiness and dataset/API source configuration",
                ctx -> {
                    boolean clientReady = EuRepoCRuntime.getInstance().getClient() != null;
                    String datasetUrl = ctx != null ? ctx.getProperty(EuRepoCPlugin.PROP_DATASET_URL, "") : "";
                    String apiUrl = ctx != null ? ctx.getProperty(EuRepoCPlugin.PROP_API_URL, "") : "";
                    String details = "Client Initialized: " + clientReady
                            + "\nDataset URL Override: " + (datasetUrl != null && !datasetUrl.isBlank() ? datasetUrl : "(auto-discover Zenodo release)")
                            + "\nDedicated API URL: " + (apiUrl != null && !apiUrl.isBlank() ? apiUrl : "(none)");
                    if (!clientReady) {
                        return PluginDiagnosticResult.failed("EuRepoC client is not initialized", details);
                    }
                    return PluginDiagnosticResult.passed("EuRepoC MCP client operational (keyless Zenodo auto-discovery)", details);
                }
        ));
    }
}
