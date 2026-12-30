package com.nadia.plugin.databasequery;

import com.nadia.app.plugin.api.NadiaHelpExtension;
import org.pf4j.Extension;

/**
 * PF4J {@link NadiaHelpExtension} contributing versioned Markdown documentation and
 * diagrams for the {@code database-query} plugin into {@code ~/.nadia/help/database-query/}.
 */
@Extension
public class DatabaseQueryHelpExtension implements NadiaHelpExtension {

    @Override
    public String getHelpTitle() {
        return "Database Query";
    }

    @Override
    public String getHelpSummary() {
        return "External relational database connection manager (PostgreSQL, MySQL, MariaDB, SQLite, H2), schema introspection, SQL query tool with safety guardrails, and Se...";
    }

    @Override
    public String getHelpCategory() {
        return "Operations & Monitoring";
    }
}
