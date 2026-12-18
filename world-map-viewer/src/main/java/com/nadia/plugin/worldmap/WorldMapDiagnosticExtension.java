package com.nadia.plugin.worldmap;

import com.nadia.app.plugin.api.NadiaDiagnosticExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.PluginDiagnosticCategory;
import com.nadia.app.plugin.api.PluginDiagnosticProbe;
import com.nadia.app.plugin.api.PluginDiagnosticResult;
import com.nadia.plugin.worldmap.service.AviationService;
import com.nadia.plugin.worldmap.service.MapService;
import com.nadia.plugin.worldmap.service.SatelliteService;
import org.pf4j.Extension;

import java.util.ArrayList;
import java.util.List;

/**
 * PF4J {@link NadiaDiagnosticExtension} contributing geospatial runtime, Leaflet asset extraction,
 * and optional telemetry API credential diagnostics for {@code world-map-viewer}.
 */
@Extension
public class WorldMapDiagnosticExtension implements NadiaDiagnosticExtension {

    @Override
    public List<PluginDiagnosticProbe> getDiagnosticProbes(NadiaPluginContext context) {
        return List.of(
                PluginDiagnosticProbe.of(
                        "runtime_and_assets",
                        "World Map: Runtime & Leaflet Assets",
                        PluginDiagnosticCategory.PLUGINS,
                        "Verifies WorldMapRuntime services (Map, Aviation, Satellite, Earthquake, FAA) and extracted map.html",
                        this::probeRuntimeAndAssets
                ),
                PluginDiagnosticProbe.of(
                        "telemetry_credentials",
                        "World Map: Optional Telemetry API Keys",
                        PluginDiagnosticCategory.EXTERNAL,
                        "Checks optional OpenSky, N2YO satellite, and Windy weather/webcam API credentials",
                        this::probeTelemetryCredentials
                )
        );
    }

    /**
     * Verifies core geospatial service initialization and extracted Leaflet HTML asset availability.
     *
     * @param context host {@link NadiaPluginContext}
     * @return passed when services and assets are ready, warning if assets are unextracted
     */
    private PluginDiagnosticResult probeRuntimeAndAssets(NadiaPluginContext context) {
        WorldMapRuntime runtime = WorldMapRuntime.getOrCreate(context);
        boolean servicesOk = runtime.getMapService() != null
                && runtime.getAviationService() != null
                && runtime.getSatelliteService() != null
                && runtime.getEarthquakeService() != null
                && runtime.getFaaRegistryService() != null;
        if (!servicesOk) {
            return PluginDiagnosticResult.failed("One or more WorldMapRuntime services failed to initialize");
        }
        String mapUri = runtime.getExtractedMapHtmlUri();
        String details = "Services: Map, Aviation, Satellite, Earthquake, FAA Registry"
                + "\nExtracted map.html URI: " + (mapUri != null ? mapUri : "(not extracted)");
        if (mapUri != null && !mapUri.isBlank()) {
            return PluginDiagnosticResult.passed("World Map runtime and Leaflet assets operational", details);
        }
        return PluginDiagnosticResult.warning("World Map services ready, but Leaflet map.html is not extracted yet", details);
    }

    /**
     * Reports configuration status of optional OpenSky, N2YO, and Windy API credentials.
     *
     * @param context host {@link NadiaPluginContext}
     * @return passed when credentials are configured, warning when running in keyless/limited mode
     */
    private PluginDiagnosticResult probeTelemetryCredentials(NadiaPluginContext context) {
        if (context == null) {
            return PluginDiagnosticResult.skipped("Host NadiaPluginContext unavailable");
        }
        List<String> configured = new ArrayList<>();
        List<String> missing = new ArrayList<>();

        checkKey(context, SatelliteService.PROP_N2YO_API_KEY, "N2YO Satellites", configured, missing);
        checkKey(context, AviationService.PROP_OPENSKY_USERNAME, "OpenSky Aviation", configured, missing);
        checkKey(context, MapService.PROP_WINDY_API_KEY, "Windy Weather", configured, missing);
        checkKey(context, MapService.PROP_WEBCAMS_WINDY_API_KEY, "Windy Webcams", configured, missing);

        String details = "Configured feeds (" + configured.size() + "): "
                + (configured.isEmpty() ? "none" : String.join(", ", configured))
                + "\nUnconfigured optional feeds (" + missing.size() + "): "
                + (missing.isEmpty() ? "none" : String.join(", ", missing));

        if (!configured.isEmpty()) {
            return PluginDiagnosticResult.passed(
                    "World Map telemetry feeds configured (" + configured.size() + "/4 optional keys set)",
                    details);
        }
        return PluginDiagnosticResult.warning(
                "World Map running in keyless mode (optional OpenSky/N2YO/Windy API keys unset)",
                details);
    }

    /**
     * Checks whether a single optional property key is populated and records it in {@code configured} or {@code missing}.
     */
    private static void checkKey(NadiaPluginContext context,
                                 String propKey,
                                 String label,
                                 List<String> configured,
                                 List<String> missing) {
        String val = context.getProperty(propKey, "");
        if (val != null && !val.isBlank()) {
            configured.add(label);
        } else {
            missing.add(label + " (" + propKey + ")");
        }
    }
}
