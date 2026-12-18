package com.nadia.plugin.bambu.service;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.plugin.bambu.BambuPlugin;
import com.nadia.plugin.bambu.model.BambuPrinterEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import pl.grzeslowski.jbambuapi.camera.TlsCamera;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Plugin-native Bambu Lab 3D print visual inspection service capturing live chamber camera snapshots
 * over TLS and delegating defect checks to the 3D Printer specialist via {@link NadiaPluginContext}.
 */
public class BambuPrintInspectionServiceImpl implements BambuPrintInspectionService {

    private static final Logger logger = LoggerFactory.getLogger(BambuPrintInspectionServiceImpl.class);

    private final BambuService bambuService;
    private final NadiaPluginContext context;
    private final Map<String, Long> lastInspectionByIp = new ConcurrentHashMap<>();

    public BambuPrintInspectionServiceImpl(BambuService bambuService, NadiaPluginContext context) {
        this.bambuService = bambuService;
        this.context = context;
    }

    @Override
    public void inspectActivePrints() {
        if (bambuService == null || context == null) return;
        try {
            List<BambuPrinterEntity> printers = bambuService.getAllConfiguredPrinters();
            for (BambuPrinterEntity printer : printers) {
                if (printer == null || printer.isIgnored() || printer.getHostname() == null) continue;
                String ip = printer.getHostname();
                Map<String, Object> stats = bambuService.getPrinterStats(ip);
                if (stats == null) continue;
                String gcodeState = String.valueOf(stats.getOrDefault("gcode_state", "")).toUpperCase();
                if (!"RUNNING".equals(gcodeState)) continue;

                long now = System.currentTimeMillis();
                long last = lastInspectionByIp.getOrDefault(ip, 0L);
                if (now - last < 55_000L) continue;
                lastInspectionByIp.put(ip, now);

                inspectSinglePrinter(printer, stats);
            }
        } catch (Exception e) {
            logger.debug("[BambuPrintInspection] Inspection pass skipped: {}", e.getMessage());
        }
    }

    private void inspectSinglePrinter(BambuPrinterEntity printer, Map<String, Object> stats) {
        String ip = printer.getHostname();
        try (TlsCamera cam = bambuService.createCamera(ip, 6000)) {
            if (cam == null) return;
            cam.connect();
            byte[] jpeg = null;
            for (byte[] frame : cam) {
                if (frame != null && frame.length > 0) {
                    jpeg = frame;
                    break;
                }
            }
            if (jpeg == null) return;

            Path snapDir = context.getPluginDataDir(BambuPlugin.PLUGIN_ID).resolve("snapshots");
            Files.createDirectories(snapDir);
            File snapFile = snapDir.resolve("bambu_" + ip.replace('.', '_') + "_" + System.currentTimeMillis() + ".jpg").toFile();
            Files.write(snapFile.toPath(), jpeg);

            String prompt = "Inspect this 3D print chamber snapshot from Bambu printer '" + printer.getName()
                    + "' (" + ip + ", progress=" + stats.getOrDefault("mc_percent", "?")
                    + "%). Report any spaghetti, warping, bed detachment, or clogs; reply OK if print looks healthy.";
            context.submitChatQuery("bambu-inspection-" + ip, prompt, List.of(snapFile), "3D Printer", null);
        } catch (Exception e) {
            logger.debug("[BambuPrintInspection] Snapshot inspection skipped for {}: {}", ip, e.getMessage());
        }
    }
}
