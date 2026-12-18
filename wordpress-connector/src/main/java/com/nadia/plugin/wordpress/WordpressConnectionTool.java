package com.nadia.plugin.wordpress;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nadia.app.annotation.NadiaTool;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaToolExtension;
import org.pf4j.Extension;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * PF4J {@link NadiaToolExtension} exposing WordPress site connection lookup tools.
 */
@Extension
public class WordpressConnectionTool implements NadiaToolExtension {

    private static final Logger logger = LoggerFactory.getLogger(WordpressConnectionTool.class);

    private final NadiaPluginContext context;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public WordpressConnectionTool() {
        this(null);
    }

    public WordpressConnectionTool(NadiaPluginContext context) {
        this.context = context;
    }

    @NadiaTool(name = "getWordpressSitesList", description = "Retrieves the list of all configured WordPress sites including their names, descriptions/notes, and URLs (passwords are masked for security). Use this to identify connection details.")
    public String getWordpressSitesList() {
        try {
            WordpressConnectionService service = WordpressRuntime.getOrCreate(context).getConnectionService();
            List<Map<String, String>> summaryList = new ArrayList<>();
            for (WordpressConnectionService.WordpressConnection entity : service.getAllConnections()) {
                Map<String, String> map = new LinkedHashMap<>();
                map.put("name", entity.name());
                map.put("note", entity.note() != null ? entity.note() : "");
                boolean hasPassword = entity.password() != null && !entity.password().isBlank();
                map.put("password", hasPassword ? "********" : "");
                map.put("url", entity.url());
                summaryList.add(map);
            }
            return objectMapper.writeValueAsString(summaryList);
        } catch (Exception e) {
            logger.error("[WordpressConnectionTool] Error listing WordPress connections", e);
            return "{\"error\": \"Failed to retrieve WordPress connections list: " + e.getMessage() + "\"}";
        }
    }
}
