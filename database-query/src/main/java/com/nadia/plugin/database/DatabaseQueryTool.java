package com.nadia.plugin.database;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nadia.app.annotation.NadiaTool;
import com.nadia.app.annotation.ToolRiskLevel;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaToolExtension;
import org.pf4j.Extension;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * PF4J {@link NadiaToolExtension} exposing external database profile lookup, schema inspection,
 * and guardrail-protected SQL execution tools.
 */
@Extension
public class DatabaseQueryTool implements NadiaToolExtension {

    private static final Logger logger = LoggerFactory.getLogger(DatabaseQueryTool.class);

    private static final Pattern DESTRUCTIVE_SQL_PATTERN = Pattern.compile(
            "(?i)(?:^|[;\\s])(?:DROP|TRUNCATE|GRANT|REVOKE)\\b"
    );
    private static final Pattern WRITE_SQL_PATTERN = Pattern.compile(
            "(?i)(?:^|[;\\s])(?:INSERT|UPDATE|DELETE|ALTER|CREATE|MERGE|REPLACE|EXEC|EXECUTE|CALL)\\b"
    );
    private static final Pattern DELETE_WITHOUT_WHERE_PATTERN = Pattern.compile(
            "(?is)(?:^|[;\\s])DELETE\\s+FROM\\s+[^;]+$"
    );

    private final NadiaPluginContext context;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private volatile boolean readOnlyMode = Boolean.parseBoolean(System.getProperty("nadia.db.readonly", "false"));

    public DatabaseQueryTool() {
        this(null);
    }

    public DatabaseQueryTool(NadiaPluginContext context) {
        this.context = context;
    }

    public void setReadOnlyMode(boolean readOnlyMode) {
        this.readOnlyMode = readOnlyMode;
    }

    public boolean isReadOnlyMode() {
        return readOnlyMode;
    }

    @NadiaTool(name = "getDatabaseConnectionsList", description = "Retrieves the list of all configured database connections including their names and notes explaining their contents. Use this to identify which connection name to query.")
    public String getDatabaseConnectionsList() {
        try {
            DatabaseConnectionService svc = DatabaseQueryRuntime.getOrCreate(context).getConnectionService();
            List<Map<String, String>> summaryList = new ArrayList<>();
            for (DatabaseConnectionService.DatabaseConnection entity : svc.getAllConnections()) {
                Map<String, String> map = new LinkedHashMap<>();
                map.put("name", entity.name());
                map.put("driver", entity.driver());
                map.put("note", entity.note() != null ? entity.note() : "");
                summaryList.add(map);
            }
            return objectMapper.writeValueAsString(summaryList);
        } catch (Exception e) {
            logger.error("[DatabaseQueryTool] Error listing database connections", e);
            return "{\"error\": \"Failed to retrieve connections list: " + e.getMessage() + "\"}";
        }
    }

    @NadiaTool(name = "getDatabaseSchema", description = "Retrieves the database schema listing all user table names and column metadata (names, types, nullability) for the specified connection name. Use this to understand the schema before running SQL queries.")
    public String getDatabaseSchema(String connectionName) {
        if (connectionName == null || connectionName.trim().isEmpty()) {
            return "{\"error\": \"connectionName cannot be empty.\"}";
        }
        try {
            return DatabaseQueryRuntime.getOrCreate(context).getConnectionService().getDatabaseSchema(connectionName);
        } catch (Exception e) {
            logger.error("[DatabaseQueryTool] Error retrieving schema for {}", connectionName, e);
            return "{\"error\": \"Failed to retrieve schema: " + e.getMessage() + "\"}";
        }
    }

    @NadiaTool(
            name = "executeDatabaseQuery",
            description = "Executes a SQL query string on the specified database connection by name. Returns query results as a formatted JSON array (capped at 100 rows) or status message.",
            riskLevel = ToolRiskLevel.EXTERNAL_SIDE_EFFECT
    )
    public String executeDatabaseQuery(String connectionName, String sql) {
        if (connectionName == null || connectionName.trim().isEmpty()) {
            return "{\"error\": \"connectionName cannot be empty.\"}";
        }
        if (sql == null || sql.trim().isEmpty()) {
            return "{\"error\": \"SQL query cannot be empty.\"}";
        }
        String trimmedSql = sql.trim();
        if (DESTRUCTIVE_SQL_PATTERN.matcher(trimmedSql).find()) {
            return "{\"error\": \"Guardrail: destructive SQL statements (DROP, TRUNCATE, GRANT, REVOKE) are blocked.\"}";
        }
        if (DELETE_WITHOUT_WHERE_PATTERN.matcher(trimmedSql).find() && !trimmedSql.toUpperCase(Locale.ROOT).contains("WHERE")) {
            return "{\"error\": \"Guardrail: DELETE without a WHERE clause is blocked.\"}";
        }
        if (readOnlyMode && WRITE_SQL_PATTERN.matcher(trimmedSql).find()) {
            return "{\"error\": \"Guardrail: database tool is in read-only mode; write SQL statements are blocked.\"}";
        }
        try {
            return DatabaseQueryRuntime.getOrCreate(context).getConnectionService().executeDatabaseQuery(connectionName, sql);
        } catch (Exception e) {
            logger.error("[DatabaseQueryTool] Error executing SQL on {}", connectionName, e);
            return "{\"error\": \"SQL execution failed: " + e.getMessage() + "\"}";
        }
    }
}
