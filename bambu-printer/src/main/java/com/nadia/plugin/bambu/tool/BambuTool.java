package com.nadia.plugin.bambu.tool;

import com.nadia.app.annotation.NadiaTool;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaToolExtension;

import com.nadia.plugin.bambu.BambuRuntime;
import com.nadia.plugin.bambu.model.BambuErrorAnalysisEntity;
import com.nadia.plugin.bambu.service.BambuErrorAnalysisService;
import com.nadia.plugin.bambu.service.BambuService;
import org.pf4j.Extension;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Spring AI Tool enabling cognitive agents and 3D printing specialists to control and monitor Bambu Lab 3D printers.
 * <p>
 * Supports local network discovery (SSDP/MQTT), telemetry queries (nozzle/bed temperatures, fan speeds, print progress),
 * job control (start, pause, resume, cancel), and UI monitoring window management.
 * </p>
 */
@Extension
public class BambuTool implements NadiaToolExtension {
    /** SLF4J logger for tool invocations and printer communication diagnostics. */
    private static final Logger logger = LoggerFactory.getLogger(BambuTool.class);
    /** Service managing local Bambu Lab printer discovery, telemetry, and MQTT commands. */
    private final BambuService bambuService;
    /** Spring application event publisher for UI monitor windows and staff alert events. */
    private final NadiaPluginContext pluginContext;
    /** Jackson mapper used to serialize tool responses and error payloads as JSON strings. */
    private final ObjectMapper objectMapper;
    /** Optional service for querying and persisting printer HMS error analyses. */
    private final BambuErrorAnalysisService errorAnalysisService;

    /**
     * Constructs a new {@code BambuTool} with basic required services and JSON serializer.
     *
     * @param bambuService   the Bambu Lab MQTT and device management service
     * @param eventPublisher Spring event publisher for UI and staff alert events
     * @param objectMapper   Jackson object mapper for JSON responses
     */
    public BambuTool() { this((NadiaPluginContext) null); }
    public BambuTool(NadiaPluginContext context) {
        BambuRuntime rt = BambuRuntime.getOrCreate(context);
        this.bambuService = rt.getBambuService();
        this.objectMapper = new ObjectMapper();
        this.pluginContext = context;
        this.errorAnalysisService = rt.getErrorAnalysisService();
    }

    /**
     * Discovers and lists all local Bambu 3D printers on the local network.
     *
     * @return JSON string array of discovered printer objects
     */
    @NadiaTool(name = "listPrinters", description = "Discovers and lists all local Bambu 3D printers on the local network.")
    public String listPrinters() {
        logger.info("[BambuTool] listPrinters called");
        try {
            // Query SSDP/MQTT discovery cache and serialize the resulting printer descriptors.
            List<Map<String, Object>> printers = bambuService.discoverPrinters();
            return objectMapper.writeValueAsString(printers);
        } catch (Exception e) {
            logger.error("[BambuTool] Error listing printers", e);
            return "{\"error\": \"Failed to list printers: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Retrieves live statistics and metrics for a specific Bambu 3D printer by its IP address.
     *
     * @param ip the IPv4 address of the printer
     * @return JSON object containing temperatures, job name, progress, HMS codes, and status
     */
    @NadiaTool(name = "getPrinterStats", description = "Retrieves live statistics and metrics for a specific Bambu 3D printer by its IP address.")
    public String getPrinterStats(String ip) {
        logger.debug("[BambuTool] getPrinterStats called for IP: {}", ip);
        // Guard against missing or blank target IP before querying device telemetry.
        if (ip == null || ip.trim().isEmpty()) {
            return "{\"error\": \"IP address parameter 'ip' is required.\"}";
        }
        try {
            Map<String, Object> stats = bambuService.getPrinterStats(ip);
            return objectMapper.writeValueAsString(stats);
        } catch (Exception e) {
            logger.error("[BambuTool] Error fetching printer stats", e);
            return "{\"error\": \"Failed to get printer stats: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Launches a graphical monitoring dashboard window in the workspace for the printer at the specified IP address.
     *
     * @param ip the IPv4 address of the target printer
     * @return JSON result confirming launch event publication
     */
    @NadiaTool(name = "startPrinterMonitor", description = "Launches a graphical monitoring dashboard window in the workspace for the printer at the specified IP address.")
    public String startPrinterMonitor(String ip) {
        logger.info("[BambuTool] startPrinterMonitor called for IP: {}", ip);
        if (ip == null || ip.trim().isEmpty()) {
            return "{\"error\": \"IP address parameter 'ip' is required.\"}";
        }
        try {
            // Publish the event to notify StageListener to open the UI window
            if (pluginContext != null) { pluginContext.openDockable(BambuRuntime.DOCKABLE_ID); }
            return "{\"success\": true, \"message\": \"Successfully opened monitoring window for printer at " + ip + "\"}";
        } catch (Exception e) {
            logger.error("[BambuTool] Error starting printer monitor", e);
            return "{\"error\": \"Failed to start printer monitor: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Starts a 3D print job on the specified printer IP with an optional model/gcode filename.
     *
     * @param ip       the IPv4 address of the printer
     * @param filename the 3mf or gcode file path or name
     * @return JSON response detailing command submission status
     */
    @NadiaTool(name = "startPrintJob", description = "Starts a 3D print job on the specified printer IP with an optional model/gcode filename.", riskLevel = com.nadia.app.annotation.ToolRiskLevel.EXTERNAL_SIDE_EFFECT)
    public String startPrintJob(String ip, String filename) {
        logger.info("[BambuTool] startPrintJob called for IP: {}, filename: {}", ip, filename);
        if (ip == null || ip.trim().isEmpty()) {
            return "{\"error\": \"IP address parameter 'ip' is required.\"}";
        }
        try {
            Map<String, Object> res = bambuService.startPrintJob(ip, filename);
            // Emit a staff array notification only after the printer confirms the job started.
            if (pluginContext != null && Boolean.TRUE.equals(res.get("success"))) {
                if (pluginContext != null) { String[] _e = new String[]{"printer", "job_started", ip, filename != null ? filename : "Active Job"}; pluginContext.publishEvent(_e[0], _e[1], _e[2], _e[3]); }
            }
            return objectMapper.writeValueAsString(res);
        } catch (Exception e) {
            logger.error("[BambuTool] Error starting print job", e);
            return "{\"error\": \"Failed to start print job: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Stops or cancels an active 3D print job on the specified printer IP.
     *
     * @param ip the IPv4 address of the printer
     * @return JSON response detailing cancellation result
     */
    @NadiaTool(name = "stopPrintJob", description = "Stops or cancels an active 3D print job on the specified printer IP.", riskLevel = com.nadia.app.annotation.ToolRiskLevel.EXTERNAL_SIDE_EFFECT)
    public String stopPrintJob(String ip) {
        logger.info("[BambuTool] stopPrintJob called for IP: {}", ip);
        if (ip == null || ip.trim().isEmpty()) {
            return "{\"error\": \"IP address parameter 'ip' is required.\"}";
        }
        try {
            Map<String, Object> res = bambuService.stopPrintJob(ip);
            // Broadcast cancellation state to staff listeners when stop succeeds.
            if (pluginContext != null && Boolean.TRUE.equals(res.get("success"))) {
                if (pluginContext != null) { String[] _e = new String[]{"printer", "print_failed", ip, "Print cancelled/stopped by operator"}; pluginContext.publishEvent(_e[0], _e[1], _e[2], _e[3]); }
            }
            return objectMapper.writeValueAsString(res);
        } catch (Exception e) {
            logger.error("[BambuTool] Error stopping print job", e);
            return "{\"error\": \"Failed to stop print job: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Pauses an active 3D print job on the specified printer IP.
     *
     * @param ip the IPv4 address of the printer
     * @return JSON response detailing pause result
     */
    @NadiaTool(name = "pausePrintJob", description = "Pauses an active 3D print job on the specified printer IP.")
    public String pausePrintJob(String ip) {
        logger.info("[BambuTool] pausePrintJob called for IP: {}", ip);
        if (ip == null || ip.trim().isEmpty()) {
            return "{\"error\": \"IP address parameter 'ip' is required.\"}";
        }
        try {
            Map<String, Object> res = bambuService.pausePrintJob(ip);
            // Notify staff listeners only when the pause command is acknowledged as successful.
            if (pluginContext != null && Boolean.TRUE.equals(res.get("success"))) {
                if (pluginContext != null) { String[] _e = new String[]{"printer", "job_paused", ip, "Print paused by operator"}; pluginContext.publishEvent(_e[0], _e[1], _e[2], _e[3]); }
            }
            return objectMapper.writeValueAsString(res);
        } catch (Exception e) {
            logger.error("[BambuTool] Error pausing print job", e);
            return "{\"error\": \"Failed to pause print job: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Resumes a paused 3D print job on the specified printer IP.
     *
     * @param ip the IPv4 address of the printer
     * @return JSON response detailing resume result
     */
    @NadiaTool(name = "resumePrintJob", description = "Resumes a paused 3D print job on the specified printer IP.")
    public String resumePrintJob(String ip) {
        logger.info("[BambuTool] resumePrintJob called for IP: {}", ip);
        if (ip == null || ip.trim().isEmpty()) {
            return "{\"error\": \"IP address parameter 'ip' is required.\"}";
        }
        try {
            Map<String, Object> res = bambuService.resumePrintJob(ip);
            // Notify staff listeners only when the resume command is acknowledged as successful.
            if (pluginContext != null && Boolean.TRUE.equals(res.get("success"))) {
                if (pluginContext != null) { String[] _e = new String[]{"printer", "job_resumed", ip, "Print resumed by operator"}; pluginContext.publishEvent(_e[0], _e[1], _e[2], _e[3]); }
            }
            return objectMapper.writeValueAsString(res);
        } catch (Exception e) {
            logger.error("[BambuTool] Error resuming print job", e);
            return "{\"error\": \"Failed to resume print job: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Retrieves previous error analyses and troubleshooting reports for a Bambu 3D printer.
     *
     * @param ip the IPv4 address of the printer
     * @return JSON response containing error summary and stored diagnoses
     */
    @NadiaTool(name = "getPrinterErrorAnalyses", description = "Retrieves previously diagnosed and stored error analyses for 3D printer error codes.")
    public String getPrinterErrorAnalyses(String ip) {
        logger.info("[BambuTool] getPrinterErrorAnalyses called for IP: {}", ip);
        if (ip == null || ip.trim().isEmpty()) {
            return "{\"error\": \"IP address parameter 'ip' is required.\"}";
        }
        try {
            // errorAnalysisService is optional (injected with required=false), so check availability first.
            if (errorAnalysisService != null) {
                Map<String, Object> summary = errorAnalysisService.getErrorSummary(ip);
                return objectMapper.writeValueAsString(summary);
            }
            return "{\"error\": \"BambuErrorAnalysisService is not available in current runtime context.\"}";
        } catch (Exception e) {
            logger.error("[BambuTool] Error fetching printer error analyses", e);
            return "{\"error\": \"Failed to get printer error analyses: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Stores or updates a diagnostic analysis and resolution instructions for a 3D printer error code.
     *
     * @param ip the IPv4 address of the printer
     * @param errorCode the HMS error code or error identifier
     * @param analysisText the diagnostic and remediation markdown text
     * @return JSON result confirming storage
     */
    @NadiaTool(name = "storePrinterErrorAnalysis", description = "Stores a diagnostic analysis and resolution instructions for a 3D printer error code.")
    public String storePrinterErrorAnalysis(String ip, String errorCode, String analysisText) {
        logger.info("[BambuTool] storePrinterErrorAnalysis called for IP: {}, code: {}", ip, errorCode);
        // Require all three identifiers/payload fields before persisting a diagnostic entry.
        if (ip == null || ip.trim().isEmpty() || errorCode == null || errorCode.trim().isEmpty() || analysisText == null || analysisText.trim().isEmpty()) {
            return "{\"error\": \"Parameters 'ip', 'errorCode', and 'analysisText' are required.\"}";
        }
        try {
            if (errorAnalysisService != null) {
                com.nadia.plugin.bambu.model.BambuErrorAnalysisEntity saved = errorAnalysisService.saveAnalysisResponse(ip, errorCode, analysisText);
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("success", true);
                result.put("ip", ip);
                result.put("error_code", errorCode);
                // Fall back to -1L if the persistence layer returns a null entity or unassigned primary key.
                result.put("recorded_id", (saved != null && saved.getId() != null) ? saved.getId() : -1L);
                return objectMapper.writeValueAsString(result);
            }
            return "{\"error\": \"BambuErrorAnalysisService is not available in current runtime context.\"}";
        } catch (Exception e) {
            logger.error("[BambuTool] Error storing printer error analysis", e);
            return "{\"error\": \"Failed to store printer error analysis: " + e.getMessage() + "\"}";
        }
    }
}
