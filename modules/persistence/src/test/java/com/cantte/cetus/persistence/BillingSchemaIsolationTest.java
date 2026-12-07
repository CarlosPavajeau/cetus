package com.cantte.cetus.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Better Auth owns the "auth" schema and Drizzle migrates it on its own schedule, so "billing" stores its IDs (such as
 * accounts.organization_id) without a foreign key into it.
 */
@Testcontainers
class BillingSchemaIsolationTest {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18");

    @Test
    void noBillingForeignKeyReachesAnotherSchema() throws SQLException {
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .schemas("billing")
                .load()
                .migrate();

        List<String> crossing = new ArrayList<>();
        try (Connection connection = DriverManager.getConnection(
                        POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
                Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("""
                        SELECT c.conname, target.nspname
                        FROM pg_constraint c
                        JOIN pg_namespace source ON source.oid = c.connamespace
                        JOIN pg_class referenced ON referenced.oid = c.confrelid
                        JOIN pg_namespace target ON target.oid = referenced.relnamespace
                        WHERE c.contype = 'f' AND source.nspname = 'billing' AND target.nspname <> 'billing'
                        """)) {
            while (rows.next()) {
                crossing.add(rows.getString(1) + " -> " + rows.getString(2));
            }
        }

        assertThat(crossing).as("foreign keys from billing into another schema").isEmpty();
    }
}
