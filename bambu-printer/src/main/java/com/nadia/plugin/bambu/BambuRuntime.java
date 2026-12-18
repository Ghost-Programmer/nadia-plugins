package com.nadia.plugin.bambu;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.plugin.bambu.service.BambuErrorAnalysisService;
import com.nadia.plugin.bambu.service.BambuErrorAnalysisServiceImpl;
import com.nadia.plugin.bambu.service.BambuPrintInspectionService;
import com.nadia.plugin.bambu.service.BambuPrintInspectionServiceImpl;
import com.nadia.plugin.bambu.service.BambuService;
import com.nadia.plugin.bambu.service.BambuServiceImpl;
import com.nadia.plugin.bambu.store.BambuErrorAnalysisStore;
import com.nadia.plugin.bambu.store.BambuPrinterStore;

/**
 * Shared singleton runtime holder for {@code bambu-printer}.
 */
public final class BambuRuntime {

    public static final String DOCKABLE_ID = "bambu-monitor";

    private static volatile BambuRuntime instance;

    private final NadiaPluginContext context;
    private final BambuPrinterStore printerStore;
    private final BambuErrorAnalysisStore errorAnalysisStore;
    private final BambuErrorAnalysisService errorAnalysisService;
    private final BambuService bambuService;
    private final BambuPrintInspectionService inspectionService;

    private BambuRuntime(NadiaPluginContext context) {
        this.context = context;
        this.printerStore = new BambuPrinterStore(context);
        this.errorAnalysisStore = new BambuErrorAnalysisStore(context);
        this.errorAnalysisService = new BambuErrorAnalysisServiceImpl(errorAnalysisStore);
        this.bambuService = new BambuServiceImpl(printerStore, errorAnalysisService, context);
        this.inspectionService = new BambuPrintInspectionServiceImpl(bambuService, context);
    }

    public static synchronized BambuRuntime getOrCreate(NadiaPluginContext context) {
        if (instance == null) {
            instance = new BambuRuntime(context);
        }
        return instance;
    }

    public static synchronized void shutdownCurrent() {
        if (instance != null) {
            try {
                if (instance.bambuService instanceof BambuServiceImpl impl) {
                    impl.disconnectAll();
                }
            } catch (Exception ignored) {}
            instance = null;
        }
    }

    public NadiaPluginContext getContext() { return context; }
    public BambuPrinterStore getPrinterStore() { return printerStore; }
    public BambuErrorAnalysisStore getErrorAnalysisStore() { return errorAnalysisStore; }
    public BambuErrorAnalysisService getErrorAnalysisService() { return errorAnalysisService; }
    public BambuService getBambuService() { return bambuService; }
    public BambuPrintInspectionService getInspectionService() { return inspectionService; }
}
