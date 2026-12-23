package com.nadia.plugin.ical;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaUiExtension;
import com.nadia.app.plugin.api.PluginDockableDescriptor;
import com.nadia.app.plugin.api.PluginFileHandlerDescriptor;
import com.nadia.plugin.ical.service.IcsFileService;
import com.nadia.plugin.ical.ui.IcsCalendarWindowView;
import org.pf4j.Extension;

import java.util.List;
import java.util.Optional;

/**
 * PF4J UI extension wiring for the {@code ical-calendar} plugin:
 * <ul>
 *   <li>Registers {@link PluginFileHandlerDescriptor} for {@code .ics} / {@code .ical} files so they can be
 *       created in Project Files directories and opened into the Day/Week/Month/Year calendar view.</li>
 *   <li>Contributes a standalone dockable {@code iCal Calendar} window in the View menu.</li>
 * </ul>
 */
@Extension
public final class IcsCalendarExtensions implements NadiaUiExtension {

    @Override
    public Optional<PluginDockableDescriptor> createDockableWindow(NadiaPluginContext context) {
        IcsFileService fileService = IcsCalendarPlugin.getOrCreateFileService(context);
        return Optional.of(new PluginDockableDescriptor(
                "ical-calendar",
                "📅 iCal Calendar",
                "left-top",
                () -> new IcsCalendarWindowView(fileService, null)
        ));
    }

    @Override
    public List<PluginFileHandlerDescriptor> createFileHandlers(NadiaPluginContext context) {
        IcsFileService fileService = IcsCalendarPlugin.getOrCreateFileService(context);
        return List.of(new PluginFileHandlerDescriptor(
                "ical-calendar-file",
                "Calendar (.ics)",
                "📅",
                List.of(".ics", ".ical"),
                "Schedule",
                ".ics",
                file -> new IcsCalendarWindowView(fileService, file),
                fileService::createCalendarFile
        ));
    }
}
