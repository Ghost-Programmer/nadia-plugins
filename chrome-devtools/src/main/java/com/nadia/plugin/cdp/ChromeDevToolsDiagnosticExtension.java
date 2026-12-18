package com.nadia.plugin.cdp;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import org.pf4j.Extension;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;

/**
 * PF4J {@link NadiaDiagnosticExtension} probing Chrome remote debugging port 9222 readiness.
 */
@Extension
public class ChromeDevToolsDiagnosticExtension implements NadiaDiagnosticExtension {

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(
                PluginDiagnosticProbe.of(
                        "cdp_endpoint",
                        "Chrome DevTools: CDP Port 9222 Readiness",
                        PluginDiagnosticCategory.EXTERNAL,
                        "Checks whether Chrome remote debugging endpoint is listening on localhost:9222 (auto-launched on demand)",
                        ctx -> {
                            try {
                                HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
                                HttpRequest req = HttpRequest.newBuilder().uri(URI.create("http://localhost:9222/json/version")).timeout(Duration.ofSeconds(2)).GET().build();
                                HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
                                if (resp.statusCode() == 200) {
                                    return PluginDiagnosticResult.passed("Chrome DevTools Protocol active on port 9222");
                                }
                                return PluginDiagnosticResult.warning("Chrome CDP returned HTTP " + resp.statusCode());
                            } catch (Exception e) {
                                return PluginDiagnosticResult.warning("Chrome CDP not currently running on port 9222 (will auto-launch on first browser_* tool call)");
                            }
                        }
                )
        );
    }
}
