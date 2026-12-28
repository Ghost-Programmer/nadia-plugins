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
import java.util.Optional;

/**
 * PF4J {@link NadiaToolExtension} exposing WordPress site editorial profiles and MCP server bindings
 * for Journalist, Graphic Artist, and maintenance workflows.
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

    @NadiaTool(
            name = "getWordpressSitesList",
            description = "Retrieves all configured WordPress site profiles including name, URL, bound MCP server name, default post status (draft/publish), default categories, editorial voice, feature image spec (for Graphic Artist), auto-update maintenance policy, and notes (passwords masked)."
    )
    public String getWordpressSitesList() {
        try {
            WordpressConnectionService service = WordpressRuntime.getOrCreate(context).getConnectionService();
            List<Map<String, Object>> summaryList = new ArrayList<>();
            for (WordpressConnectionService.WordpressConnection entity : service.getAllConnections()) {
                summaryList.add(toProfileMap(entity, service));
            }
            return objectMapper.writeValueAsString(summaryList);
        } catch (Exception e) {
            logger.error("[WordpressConnectionTool] Error listing WordPress connections", e);
            return "{\"error\": \"Failed to retrieve WordPress connections list: " + e.getMessage() + "\"}";
        }
    }

    @NadiaTool(
            name = "getWordpressSiteProfile",
            description = "Retrieves the full editorial, publishing, MCP server binding, feature image spec, and maintenance policy profile for a specific WordPress site by name."
    )
    public String getWordpressSiteProfile(String siteName) {
        try {
            if (siteName == null || siteName.isBlank()) {
                return "{\"error\": \"siteName is required.\"}";
            }
            WordpressConnectionService service = WordpressRuntime.getOrCreate(context).getConnectionService();
            Optional<WordpressConnectionService.WordpressConnection> found = service.getConnectionByName(siteName);
            if (found.isEmpty()) {
                return "{\"error\": \"WordPress site not found: " + siteName + "\"}";
            }
            return objectMapper.writeValueAsString(toProfileMap(found.get(), service));
        } catch (Exception e) {
            logger.error("[WordpressConnectionTool] Error reading WordPress site profile", e);
            return "{\"error\": \"Failed to retrieve WordPress site profile: " + e.getMessage() + "\"}";
        }
    }

    private Map<String, Object> toProfileMap(WordpressConnectionService.WordpressConnection entity,
                                             WordpressConnectionService service) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("name", entity.name());
        map.put("url", entity.url());
        map.put("wpAdminUrl", entity.wpAdminUrl());
        map.put("mcpServerName", entity.mcpServerName() != null ? entity.mcpServerName() : "");
        if (entity.hasMcpBinding()) {
            var mcp = service.findMcpServer(entity.mcpServerName());
            map.put("mcpServerConfigured", mcp.isPresent());
            map.put("mcpServerEnabled", mcp.map(WordpressConnectionService.McpServerSummary::enabled).orElse(false));
        } else {
            map.put("mcpServerConfigured", false);
            map.put("mcpServerEnabled", false);
        }
        map.put("defaultStatus", entity.effectiveDefaultStatus());
        map.put("defaultCategories", entity.defaultCategories() != null ? entity.defaultCategories() : "");
        map.put("editorialVoice", entity.editorialVoice() != null ? entity.editorialVoice() : "");
        map.put("featureImageSpec", entity.effectiveFeatureImageSpec());
        map.put("autoUpdatePolicy", entity.effectiveAutoUpdatePolicy());
        map.put("note", entity.note() != null ? entity.note() : "");
        map.put("hasRestCredentials", entity.hasRestCredentials());
        map.put("password", entity.hasRestCredentials() ? "********" : "");
        return map;
    }
}
