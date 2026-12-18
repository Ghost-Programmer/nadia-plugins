package com.nadia.plugin.acled;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import org.pf4j.Extension;

import java.util.List;

/**
 * PF4J {@link NadiaDiagnosticExtension} verifying ACLED runtime readiness and myACLED credential
 * configuration for the {@code acled-mcp} plugin.
 */
@Extension
public class AcledDiagnosticExtension implements NadiaDiagnosticExtension {

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(PluginDiagnosticProbe.of(
                "config_and_runtime",
                "ACLED MCP: Credentials & Runtime",
                PluginDiagnosticCategory.PLUGINS,
                "Verifies ACLED client readiness and myACLED OAuth2/API key configuration",
                ctx -> {
                    boolean clientReady = AcledRuntime.getInstance().getClient() != null;
                    String email = ctx != null ? ctx.getProperty(AcledPlugin.PROP_EMAIL, "") : "";
                    String password = ctx != null ? ctx.getProperty(AcledPlugin.PROP_PASSWORD, "") : "";
                    String apiKey = ctx != null ? ctx.getProperty(AcledPlugin.PROP_API_KEY, "") : "";
                    boolean hasEmail = email != null && !email.isBlank();
                    boolean hasAuth = (password != null && !password.isBlank()) || (apiKey != null && !apiKey.isBlank());
                    String details = "Client Initialized: " + clientReady
                            + "\nEmail Configured: " + hasEmail
                            + "\nOAuth Password / API Key Configured: " + hasAuth;
                    if (!clientReady) {
                        return PluginDiagnosticResult.failed("ACLED client is not initialized", details);
                    }
                    if (hasEmail && hasAuth) {
                        return PluginDiagnosticResult.passed("ACLED MCP client and credentials ready", details);
                    }
                    return PluginDiagnosticResult.warning(
                            "ACLED MCP credentials incomplete",
                            details + "\nConfigure " + AcledPlugin.PROP_EMAIL + " and " + AcledPlugin.PROP_PASSWORD
                                    + " (or " + AcledPlugin.PROP_API_KEY + ").");
                }
        ));
    }
}
