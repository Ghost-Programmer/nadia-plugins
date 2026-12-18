package com.nadia.plugin.database;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nadia.app.plugin.api.NadiaPluginContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Blob;
import java.sql.Clob;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Plugin-local JSON-backed service managing external JDBC database profiles, schema introspection,
 * and SQL query execution.
 */
public class DatabaseConnectionService {

    private static final Logger logger = LoggerFactory.getLogger(DatabaseConnectionService.class);

    public record DatabaseConnection(
            String name,
            String driver,
            String host,
            String port,
            String dbName,
            String username,
            String password,
            String note
    ) {}

    private final NadiaPluginContext context;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public DatabaseConnectionService(NadiaPluginContext context) {
        this.context = context;
    }

    private Path storageFile() {
        Path dir = context != null
                ? context.getPluginDataDir(DatabaseQueryPlugin.PLUGIN_ID)
                : Path.of(System.getProperty("java.io.tmpdir"), "nadia-database-query");
        return dir.resolve("connections.json");
    }

    private synchronized Map<String, DatabaseConnection> loadAllMap() {
        Path file = storageFile();
        Map<String, DatabaseConnection> map = new LinkedHashMap<>();
        if (Files.exists(file)) {
            try {
                List<DatabaseConnection> list = objectMapper.readValue(file.toFile(), new TypeReference<>() {});
                for (DatabaseConnection c : list) {
                    if (c.name() != null && !c.name().isBlank()) {
                        map.put(c.name(), c);
                    }
                }
            } catch (Exception e) {
                logger.warn("[DatabaseConnectionService] Failed to read connections.json: {}", e.getMessage());
            }
        }
        return map;
    }

    private synchronized void persistAllMap(Map<String, DatabaseConnection> map) {
        try {
            Path file = storageFile();
            Files.createDirectories(file.getParent());
            List<DatabaseConnection> list = new ArrayList<>(map.values());
            list.sort(Comparator.comparing(DatabaseConnection::name, String.CASE_INSENSITIVE_ORDER));
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), list);
        } catch (Exception e) {
            logger.error("[DatabaseConnectionService] Failed to save connections.json", e);
        }
    }

    public List<DatabaseConnection> getAllConnections() {
        List<DatabaseConnection> list = new ArrayList<>(loadAllMap().values());
        list.sort(Comparator.comparing(DatabaseConnection::name, String.CASE_INSENSITIVE_ORDER));
        return list;
    }

    public Optional<DatabaseConnection> getConnectionByName(String name) {
        if (name == null) return Optional.empty();
        return Optional.ofNullable(loadAllMap().get(name));
    }

    public synchronized DatabaseConnection saveConnection(DatabaseConnection conn) {
        if (conn == null || conn.name() == null || conn.name().isBlank()) {
            throw new IllegalArgumentException("Database connection name is required.");
        }
        Map<String, DatabaseConnection> map = loadAllMap();
        map.put(conn.name().trim(), conn);
        persistAllMap(map);
        return conn;
    }

    public synchronized void deleteConnection(String name) {
        if (name == null) return;
        Map<String, DatabaseConnection> map = loadAllMap();
        if (map.remove(name) != null) {
            persistAllMap(map);
        }
    }

    public boolean testConnection(DatabaseConnection conn) throws Exception {
        try (Connection jdbc = connect(conn)) {
            return jdbc != null && !jdbc.isClosed();
        }
    }

    public Connection connect(DatabaseConnection entity) throws Exception {
        return connect(entity.driver(), entity.host(), entity.port(), entity.dbName(), entity.username(), entity.password());
    }

    public static Connection connect(String driver, String host, String port, String dbName, String user, String password) throws Exception {
        if (driver == null || driver.trim().isEmpty()) {
            throw new IllegalStateException("Database driver type is not configured.");
        }
        String url;
        String driverClass;
        switch (driver.toLowerCase()) {
            case "postgresql" -> {
                driverClass = "org.postgresql.Driver";
                String p = (port == null || port.trim().isEmpty()) ? "5432" : port.trim();
                url = "jdbc:postgresql://" + host + ":" + p + "/" + dbName;
            }
            case "mysql" -> {
                driverClass = "com.mysql.cj.jdbc.Driver";
                String p = (port == null || port.trim().isEmpty()) ? "3306" : port.trim();
                url = "jdbc:mysql://" + host + ":" + p + "/" + dbName + "?useSSL=false&serverTimezone=UTC&allowPublicKeyRetrieval=true";
            }
            case "mariadb" -> {
                driverClass = "org.mariadb.jdbc.Driver";
                String p = (port == null || port.trim().isEmpty()) ? "3306" : port.trim();
                url = "jdbc:mariadb://" + host + ":" + p + "/" + dbName;
            }
            case "sqlite" -> {
                driverClass = "org.sqlite.JDBC";
                url = "jdbc:sqlite:" + dbName;
            }
            case "h2" -> {
                driverClass = "org.h2.Driver";
                url = "jdbc:h2:" + dbName;
            }
            default -> throw new IllegalArgumentException("Unsupported database driver: " + driver);
        }
        Class.forName(driverClass);
        if (driver.equalsIgnoreCase("sqlite")) {
            return DriverManager.getConnection(url);
        }
        return DriverManager.getConnection(url, user, password);
    }

    public String getDatabaseSchema(String connectionName) throws Exception {
        DatabaseConnection entity = getConnectionByName(connectionName)
                .orElseThrow(() -> new IllegalArgumentException("Database connection not found: " + connectionName));
        try (Connection conn = connect(entity)) {
            DatabaseMetaData meta = conn.getMetaData();
            List<Map<String, Object>> schema = new ArrayList<>();
            try (ResultSet rsTables = meta.getTables(null, null, "%", new String[]{"TABLE"})) {
                while (rsTables.next()) {
                    String tableName = rsTables.getString("TABLE_NAME");
                    String tableSchem = rsTables.getString("TABLE_SCHEM");
                    if (tableSchem != null) {
                        String lower = tableSchem.toLowerCase();
                        if (lower.equals("information_schema") || lower.equals("pg_catalog")
                                || lower.equals("performance_schema") || lower.equals("mysql") || lower.equals("sys")) {
                            continue;
                        }
                    }
                    Map<String, Object> tableInfo = new LinkedHashMap<>();
                    tableInfo.put("table", tableName);
                    List<Map<String, String>> colsList = new ArrayList<>();
                    try (ResultSet rsCols = meta.getColumns(null, null, tableName, "%")) {
                        while (rsCols.next()) {
                            Map<String, String> col = new LinkedHashMap<>();
                            col.put("column", rsCols.getString("COLUMN_NAME"));
                            col.put("type", rsCols.getString("TYPE_NAME"));
                            col.put("nullable", rsCols.getString("IS_NULLABLE"));
                            colsList.add(col);
                        }
                    }
                    tableInfo.put("columns", colsList);
                    schema.add(tableInfo);
                }
            }
            return objectMapper.writeValueAsString(schema);
        }
    }

    public String executeDatabaseQuery(String connectionName, String sql) throws Exception {
        if (sql == null || sql.trim().isEmpty()) {
            return "{\"error\": \"SQL query cannot be empty.\"}";
        }
        DatabaseConnection entity = getConnectionByName(connectionName)
                .orElseThrow(() -> new IllegalArgumentException("Database connection not found: " + connectionName));
        try (Connection conn = connect(entity);
             Statement stmt = conn.createStatement()) {
            boolean hasResultSet = stmt.execute(sql);
            if (hasResultSet) {
                try (ResultSet rs = stmt.getResultSet()) {
                    return objectMapper.writeValueAsString(resultSetToList(rs));
                }
            }
            return String.format("{\"status\": \"success\", \"rowsAffected\": %d}", stmt.getUpdateCount());
        }
    }

    private List<Map<String, Object>> resultSetToList(ResultSet rs) throws SQLException {
        List<Map<String, Object>> list = new ArrayList<>();
        ResultSetMetaData md = rs.getMetaData();
        int columns = md.getColumnCount();
        int rowCount = 0;
        while (rs.next() && rowCount < 100) {
            Map<String, Object> row = new LinkedHashMap<>();
            for (int i = 1; i <= columns; i++) {
                String colName = md.getColumnLabel(i);
                Object val = rs.getObject(i);
                if (val instanceof Blob) val = "[Blob data]";
                else if (val instanceof Clob) val = "[Clob data]";
                row.put(colName, val);
            }
            list.add(row);
            rowCount++;
        }
        return list;
    }
}
