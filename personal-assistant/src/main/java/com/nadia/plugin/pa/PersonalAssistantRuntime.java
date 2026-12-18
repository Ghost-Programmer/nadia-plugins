package com.nadia.plugin.pa;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.plugin.pa.service.CalendarAlarmSchedulerService;
import com.nadia.plugin.pa.service.CalendarAlarmSchedulerServiceImpl;
import com.nadia.plugin.pa.service.GmailPushListenerService;
import com.nadia.plugin.pa.service.GmailPushListenerServiceImpl;
import com.nadia.plugin.pa.service.GoogleDriveService;
import com.nadia.plugin.pa.service.GoogleDriveServiceImpl;
import com.nadia.plugin.pa.service.PersonalAssistantService;
import com.nadia.plugin.pa.service.PersonalAssistantServiceImpl;

/**
 * Shared singleton runtime for {@code personal-assistant}.
 */
public final class PersonalAssistantRuntime {

    public static final String DOCKABLE_ID = "personal-assistant";

    private static volatile PersonalAssistantRuntime instance;

    private final NadiaPluginContext context;
    private final GoogleDriveService googleDriveService;
    private final PersonalAssistantService personalAssistantService;
    private final GmailPushListenerService gmailPushListenerService;
    private final CalendarAlarmSchedulerService calendarAlarmSchedulerService;

    private PersonalAssistantRuntime(NadiaPluginContext context) {
        this.context = context;
        this.googleDriveService = new GoogleDriveServiceImpl(context);
        this.personalAssistantService = new PersonalAssistantServiceImpl(context, googleDriveService);
        this.gmailPushListenerService = new GmailPushListenerServiceImpl(context, googleDriveService);
        this.calendarAlarmSchedulerService = new CalendarAlarmSchedulerServiceImpl(context, googleDriveService);
    }

    public static synchronized PersonalAssistantRuntime getOrCreate(NadiaPluginContext context) {
        if (instance == null) {
            instance = new PersonalAssistantRuntime(context);
        }
        return instance;
    }

    public static synchronized void shutdownCurrent() {
        if (instance != null) {
            try {
                if (instance.gmailPushListenerService instanceof GmailPushListenerServiceImpl impl) {
                    impl.stop();
                }
            } catch (Exception ignored) {}
            try {
                if (instance.calendarAlarmSchedulerService instanceof CalendarAlarmSchedulerServiceImpl impl) {
                    impl.stop();
                }
            } catch (Exception ignored) {}
            instance = null;
        }
    }

    public NadiaPluginContext getContext() {
        return context;
    }

    public GoogleDriveService getGoogleDriveService() {
        return googleDriveService;
    }

    public PersonalAssistantService getPersonalAssistantService() {
        return personalAssistantService;
    }

    public GmailPushListenerService getGmailPushListenerService() {
        return gmailPushListenerService;
    }

    public CalendarAlarmSchedulerService getCalendarAlarmSchedulerService() {
        return calendarAlarmSchedulerService;
    }
}
