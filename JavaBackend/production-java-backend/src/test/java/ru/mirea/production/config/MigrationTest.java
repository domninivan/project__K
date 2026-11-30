package ru.mirea.production.config;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import ru.mirea.production.user.entity.Role;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "JAVA_MIGRATION_TEST_URL", matches = ".+")
class MigrationTest {
    @Test
    void v11PreservesExistingDataAndSeedsValidUncalculatedOrders() throws Exception {
        inSchema((connection, schema) -> {
            Flyway.configure().dataSource(url(), user(), password()).schemas(schema).defaultSchema(schema)
                    .locations("classpath:db/migration").target("10").load().migrate();
            try (var statement = connection.createStatement()) {
                statement.executeUpdate("INSERT INTO app_user(full_name,username,password_hash,role) VALUES ('Existing Ivan','ivan','keep-password','CLIENT')");
                String before;
                try (var r = statement.executeQuery("SELECT jsonb_agg(to_jsonb(o) ORDER BY id)::text FROM production_order o")) {
                    assertTrue(r.next()); before = r.getString(1);
                }
                assertEquals(1, flyway(schema, false).migrate().migrationsExecuted);
                assertEquals(0, flyway(schema, false).migrate().migrationsExecuted);
                try (var r = statement.executeQuery("SELECT jsonb_agg(to_jsonb(o) ORDER BY id)::text FROM production_order o WHERE comment NOT LIKE 'Демо:%'")) {
                    assertTrue(r.next()); assertEquals(before, r.getString(1));
                }
                try (var r = statement.executeQuery("SELECT password_hash FROM app_user WHERE username='ivan'")) {
                    assertTrue(r.next()); assertEquals("keep-password", r.getString(1));
                }
                try (var r = statement.executeQuery("SELECT count(*) FROM production_order o JOIN app_user u ON u.id=o.client_id "
                        + "WHERE o.comment LIKE 'Демо:%' AND u.role='CLIENT' AND o.due_date>CURRENT_DATE AND o.priority='MEDIUM' "
                        + "AND o.status='NEW' AND o.calculation_state='NOT_CALCULATED' AND o.go_plan_id IS NULL "
                        + "AND (SELECT count(*) FROM production_order_item i WHERE i.order_id=o.id)=3")) {
                    assertTrue(r.next()); assertEquals(18, r.getInt(1));
                }
                try (var r = statement.executeQuery("SELECT password_hash FROM app_user WHERE username IN ('anna','mikhail','elena','sergey','olga','andrey')")) {
                    int count = 0;
                    while (r.next()) { assertTrue(new BCryptPasswordEncoder().matches("12345678", r.getString(1))); count++; }
                    assertEquals(6, count);
                }
                try (var r = statement.executeQuery("SELECT count(*) FROM product p WHERE p.title NOT IN ('Вал приводной','Втулка','Шестерня','Кронштейн') AND (SELECT count(*) FROM product_operation op WHERE op.product_id=p.id)=4")) {
                    assertTrue(r.next()); assertEquals(12, r.getInt(1));
                }
            }
        });
    }

    @Test
    void v10PreservesAccountsAndActualOrdersAndRecreatesMissingDemoOrders() throws Exception {
        inSchema((connection, schema) -> {
            Flyway.configure().dataSource(url(), user(), password()).schemas(schema).defaultSchema(schema)
                    .locations("classpath:db/migration").target("9").load().migrate();
            try (var statement = connection.createStatement()) {
                statement.executeUpdate("INSERT INTO app_user(full_name,username,password_hash,role) "
                        + "VALUES ('Existing client','demo_client','keep-my-password','CLIENT')");
                statement.executeUpdate("UPDATE production_order SET due_date='2099-01-01', "
                        + "calculation_state='LINKED',go_plan_id=123,go_plan_status='PROPOSED' "
                        + "WHERE comment='DEMO_ORDER_001'");
                statement.executeUpdate("DELETE FROM production_order WHERE comment='DEMO_ORDER_002'");
                String before;
                try (var rows = statement.executeQuery("SELECT to_jsonb(o)::text FROM production_order o")) {
                    assertTrue(rows.next()); before = rows.getString(1);
                }
                Flyway throughV10 = Flyway.configure().dataSource(url(), user(), password()).schemas(schema).defaultSchema(schema)
                        .locations("classpath:db/migration").target("10").load();
                assertEquals(1, throughV10.migrate().migrationsExecuted);
                assertEquals(0, throughV10.migrate().migrationsExecuted);
                try (var rows = statement.executeQuery("SELECT to_jsonb(o)::text FROM production_order o WHERE comment='DEMO_ORDER_001'")) {
                    assertTrue(rows.next()); assertEquals(before, rows.getString(1));
                }
                try (var rows = statement.executeQuery("SELECT password_hash FROM app_user WHERE username='demo_client'")) {
                    assertTrue(rows.next()); assertEquals("keep-my-password", rows.getString(1));
                }
                try (var rows = statement.executeQuery("SELECT count(*) FROM production_order o JOIN app_user u ON u.id=o.client_id "
                        + "WHERE o.comment='DEMO_ORDER_002' AND u.username='demo_client' AND o.due_date=CURRENT_DATE+30 "
                        + "AND o.calculation_state='NOT_CALCULATED' AND o.go_plan_id IS NULL "
                        + "AND (SELECT count(*) FROM production_order_item i WHERE i.order_id=o.id)=2")) {
                    assertTrue(rows.next()); assertEquals(1, rows.getInt(1));
                }
            }
        });
    }

    @Test
    void v9PreservesV8OrdersAndEnforcesCancellationState() throws Exception {
        inSchema((connection, schema) -> {
            Flyway.configure().dataSource(url(), user(), password()).schemas(schema).defaultSchema(schema)
                    .locations("classpath:db/migration").target("8").load().migrate();
            try (var statement = connection.createStatement()) {
                String before;
                try (var rows = statement.executeQuery("SELECT jsonb_agg(to_jsonb(po) ORDER BY id)::text FROM production_order po")) {
                    assertTrue(rows.next()); before = rows.getString(1);
                }
                Flyway throughV9 = Flyway.configure().dataSource(url(), user(), password()).schemas(schema).defaultSchema(schema)
                        .locations("classpath:db/migration").target("9").load();
                assertEquals(1, throughV9.migrate().migrationsExecuted);
                assertEquals(0, throughV9.migrate().migrationsExecuted);
                try (var rows = statement.executeQuery("SELECT jsonb_agg(to_jsonb(po)-'cancellation_state' ORDER BY id)::text FROM production_order po")) {
                    assertTrue(rows.next()); assertEquals(before, rows.getString(1));
                }
                assertThrows(SQLException.class, () -> statement.executeUpdate("UPDATE production_order SET cancellation_state='INVALID'"));
                assertThrows(SQLException.class, () -> statement.executeUpdate("UPDATE production_order SET cancellation_state='COMPLETED'"));
                statement.executeUpdate("UPDATE production_order SET cancellation_state='PENDING'");
                statement.executeUpdate("UPDATE production_order SET status='CANCELLED', cancellation_state='COMPLETED'");
            }
        });
    }

    @Test
    void v8PreservesV7RowsAndOnlyAllowsConfirmedRejectedBaseline() throws Exception {
        inSchema((connection, schema) -> {
            Flyway.configure().dataSource(url(), user(), password()).schemas(schema).defaultSchema(schema)
                    .locations("classpath:db/migration").target("7").load().migrate();
            try (var statement = connection.createStatement()) {
                String before;
                try (var rows = statement.executeQuery("SELECT jsonb_agg(to_jsonb(po) ORDER BY id)::text FROM production_order po")) {
                    assertTrue(rows.next()); before = rows.getString(1);
                }
                Flyway throughV8 = Flyway.configure().dataSource(url(), user(), password()).schemas(schema).defaultSchema(schema)
                        .locations("classpath:db/migration").target("8").load();
                assertEquals(1, throughV8.migrate().migrationsExecuted);
                assertEquals(0, throughV8.migrate().migrationsExecuted);
                try (var rows = statement.executeQuery("SELECT jsonb_agg(to_jsonb(po) ORDER BY id)::text FROM production_order po")) {
                    assertTrue(rows.next()); assertEquals(before, rows.getString(1));
                }
                for (String status : new String[]{"'PROPOSED'", "'ACCEPTED'", "NULL", "'REJECTED'"}) {
                    assertThrows(SQLException.class, () -> statement.executeUpdate(
                            "UPDATE production_order SET go_plan_id=id,go_plan_status=" + status));
                }
                statement.executeUpdate("UPDATE production_order SET go_plan_id=id,go_plan_status='REJECTED', "
                        + "proposal_plan_id=id,proposal_status='REJECTED',proposed_date='2099-01-01',proposed_at=now(),responded_at=now()");
                statement.executeUpdate("UPDATE production_order SET calculation_state='CALCULATING'");
                statement.executeUpdate("UPDATE production_order SET calculation_state='UNKNOWN'");
            }
        });
    }

    @Test
    void v7AddsAgreementWithoutChangingV6Orders() throws Exception {
        inSchema((connection, schema) -> {
            Flyway.configure().dataSource(url(), user(), password()).schemas(schema).defaultSchema(schema)
                    .locations("classpath:db/migration").target("6").load().migrate();
            try (var statement = connection.createStatement()) {
                String before;
                try (var rows = statement.executeQuery("SELECT jsonb_agg(to_jsonb(po) ORDER BY id)::text FROM production_order po")) {
                    assertTrue(rows.next()); before = rows.getString(1);
                }
                Flyway throughV7 = Flyway.configure().dataSource(url(), user(), password()).schemas(schema).defaultSchema(schema)
                        .locations("classpath:db/migration").target("7").load();
                assertEquals(1, throughV7.migrate().migrationsExecuted);
                assertEquals(0, throughV7.migrate().migrationsExecuted);
                try (var rows = statement.executeQuery("SELECT jsonb_agg(to_jsonb(po) - ARRAY['proposal_plan_id', 'proposed_date', "
                        + "'proposal_status', 'proposal_comment', 'client_response', 'proposed_at', 'responded_at', 'agreed_date'] "
                        + "ORDER BY id)::text FROM production_order po")) {
                    assertTrue(rows.next()); assertEquals(before, rows.getString(1));
                }
                try (var rows = statement.executeQuery("SELECT count(*) FROM production_order WHERE proposal_status <> 'NONE' "
                        + "OR proposed_date IS NOT NULL OR agreed_date IS NOT NULL")) {
                    assertTrue(rows.next()); assertEquals(0, rows.getInt(1));
                }
                SQLException invalid = assertThrows(SQLException.class, () -> statement.executeUpdate(
                        "UPDATE production_order SET proposal_status='PENDING'"));
                assertEquals("23514", invalid.getSQLState());
            }
        });
    }

    @Test
    void v6AddsPlanningFieldsWithoutChangingExistingOrders() throws Exception {
        inSchema((connection, schema) -> {
            Flyway.configure().dataSource(url(), user(), password()).schemas(schema).defaultSchema(schema)
                    .locations("classpath:db/migration").target("5").load().migrate();
            try (var statement = connection.createStatement()) {
                statement.executeUpdate("INSERT INTO production_order(due_date, comment) VALUES ('2099-01-01', 'preserve-v5-order')");
                String before;
                try (var rows = statement.executeQuery("SELECT jsonb_agg(to_jsonb(po) ORDER BY id)::text FROM production_order po")) {
                    assertTrue(rows.next()); before = rows.getString(1);
                }
                Flyway throughV6 = Flyway.configure().dataSource(url(), user(), password()).schemas(schema).defaultSchema(schema)
                        .locations("classpath:db/migration").target("6").load();
                assertEquals(1, throughV6.migrate().migrationsExecuted);
                assertEquals(0, throughV6.migrate().migrationsExecuted);
                try (var rows = statement.executeQuery("SELECT jsonb_agg(to_jsonb(po) - ARRAY['calculation_state', "
                        + "'go_plan_id', 'go_plan_status', 'planned_finish_at'] ORDER BY id)::text FROM production_order po")) {
                    assertTrue(rows.next()); assertEquals(before, rows.getString(1));
                }
                try (var rows = statement.executeQuery("SELECT count(*) FROM production_order WHERE calculation_state <> "
                        + "'NOT_CALCULATED' OR go_plan_id IS NOT NULL OR go_plan_status IS NOT NULL OR planned_finish_at IS NOT NULL")) {
                    assertTrue(rows.next()); assertEquals(0, rows.getInt(1));
                }
                try (var rows = statement.executeQuery("SELECT count(*) FROM information_schema.tables "
                        + "WHERE table_schema='" + schema + "' AND table_name='order_planning_state'")) {
                    assertTrue(rows.next()); assertEquals(0, rows.getInt(1));
                }
                SQLException invalid = assertThrows(SQLException.class, () -> statement.executeUpdate(
                        "UPDATE production_order SET calculation_state='LINKED' WHERE comment='preserve-v5-order'"));
                assertEquals("23514", invalid.getSQLState());
            }
        });
    }

    @Test
    void emptyDatabaseMigratesAndEnforcesRoles() throws Exception {
        inSchema((connection, schema) -> {
            Flyway flyway = flyway(schema, false);
            assertEquals(11, flyway.migrate().migrationsExecuted);
            assertEquals(0, flyway.migrate().migrationsExecuted);
            try (var statement = connection.createStatement()) {
                try (var result = statement.executeQuery("SELECT count(*) FROM product")) {
                    assertTrue(result.next());
                    assertEquals(16, result.getInt(1));
                }
                try (var result = statement.executeQuery("SELECT count(*) FROM production_order")) {
                    assertTrue(result.next());
                    assertEquals(20, result.getInt(1));
                }
                try (var result = statement.executeQuery("SELECT count(*) FROM production_order o JOIN app_user u ON u.id=o.client_id "
                        + "WHERE u.username='demo_client' AND o.due_date=CURRENT_DATE+30 AND o.priority='MEDIUM' "
                        + "AND o.calculation_state='NOT_CALCULATED' AND o.go_plan_id IS NULL")) {
                    assertTrue(result.next()); assertEquals(2, result.getInt(1));
                }
                try (var result = statement.executeQuery("SELECT username,password_hash,role FROM app_user WHERE username IN ('demo_client','demo_planner') ORDER BY username")) {
                    var encoder = new BCryptPasswordEncoder();
                    assertTrue(result.next()); assertEquals("demo_client", result.getString(1));
                    assertTrue(encoder.matches("DemoClient123!", result.getString(2))); assertEquals("CLIENT", result.getString(3));
                    assertTrue(result.next()); assertEquals("demo_planner", result.getString(1));
                    assertTrue(encoder.matches("DemoPlanner123!", result.getString(2))); assertEquals("PLANNER", result.getString(3));
                    assertFalse(result.next());
                }
                for (Role role : Role.values()) {
                    statement.executeUpdate("INSERT INTO app_user(full_name, username, password_hash, role) "
                            + "VALUES ('Test', '" + role.name() + "', 'test-only-placeholder', '" + role.name() + "')");
                }
                try (var result = statement.executeQuery("SELECT count(*) FROM app_user WHERE active")) {
                    assertTrue(result.next());
                    assertEquals(14, result.getInt(1));
                }
                SQLException invalidRole = assertThrows(SQLException.class, () -> statement.executeUpdate(
                        "INSERT INTO app_user(full_name, username, password_hash, role) "
                                + "VALUES ('Test', 'invalid', 'test-only-placeholder', 'ADMIN')"));
                assertEquals("23514", invalidRole.getSQLState());
                SQLException duplicate = assertThrows(SQLException.class, () -> statement.executeUpdate(
                        "INSERT INTO app_user(full_name, username, password_hash, role) "
                                + "VALUES ('Test', 'CLIENT', 'test-only-placeholder', 'CLIENT')"));
                assertEquals("23505", duplicate.getSQLState());
            }
        });
    }

    @Test
    void baselinePreservesExistingOrders() throws Exception {
        inSchema((connection, schema) -> {
            Flyway.configure().dataSource(url(), user(), password()).schemas(schema).defaultSchema(schema)
                    .locations("classpath:db/migration").target("1").load().migrate();
            try (var statement = connection.createStatement()) {
                // Simulate the old Docker-created schema without Flyway history.
                statement.execute("DROP TABLE flyway_schema_history");
                statement.executeUpdate("INSERT INTO production_order(due_date, comment) "
                        + "VALUES ('2026-11-23', 'preserve-me')");
            }
            assertThrows(org.flywaydb.core.api.FlywayException.class,
                    () -> flyway(schema, false).migrate());
            assertEquals(10, flyway(schema, true).migrate().migrationsExecuted);
            try (var statement = connection.createStatement();
                 var result = statement.executeQuery("SELECT comment, client_id FROM production_order WHERE comment = 'preserve-me'")) {
                assertTrue(result.next());
                assertEquals("preserve-me", result.getString(1));
                assertNull(result.getObject(2));
            }
        });
    }

    private Flyway flyway(String schema, boolean baseline) {
        return Flyway.configure().dataSource(url(), user(), password())
                .schemas(schema).defaultSchema(schema).locations("classpath:db/migration")
                .baselineVersion("1").baselineOnMigrate(baseline).cleanDisabled(true).load();
    }

    @Test
    void upgradingExistingSeedDoesNotDuplicateOrOverwriteData() throws Exception {
        inSchema((connection, schema) -> {
            Flyway.configure().dataSource(url(), user(), password()).schemas(schema).defaultSchema(schema)
                    .locations("classpath:db/migration").target("3").load().migrate();
            // Existing installations already have the former Docker seed.
            try (var input = getClass().getResourceAsStream("/db/migration/V4__seed_demo_data.sql");
                 var statement = connection.createStatement()) {
                assertNotNull(input);
                statement.execute(new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
                statement.executeUpdate("UPDATE product SET description = 'keep-existing-description'");
            }
            assertEquals(8, flyway(schema, false).migrate().migrationsExecuted);
            assertEquals(0, flyway(schema, false).migrate().migrationsExecuted);
            String[] tables = {"product", "product_operation", "product_material_requirement",
                    "production_order", "production_order_item"};
            int[] counts = {16, 64, 20, 20, 58};
            try (var statement = connection.createStatement()) {
                for (int i = 0; i < tables.length; i++) {
                    try (var result = statement.executeQuery("SELECT count(*) FROM " + tables[i])) {
                        assertTrue(result.next());
                        assertEquals(counts[i], result.getInt(1), tables[i]);
                    }
                }
                try (var result = statement.executeQuery(
                        "SELECT count(*) FROM product WHERE description = 'keep-existing-description'")) {
                    assertTrue(result.next());
                    assertEquals(4, result.getInt(1));
                }
            }
        });
    }

    private void inSchema(SchemaCheck check) throws Exception {
        String schema = "migration_test_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection connection = DriverManager.getConnection(url(), user(), password());
             var statement = connection.createStatement()) {
            statement.execute("CREATE SCHEMA " + schema);
            try {
                statement.execute("SET search_path TO " + schema);
                check.run(connection, schema);
            } finally {
                statement.execute("DROP SCHEMA " + schema + " CASCADE");
            }
        }
    }

    private String url() { return System.getenv("JAVA_MIGRATION_TEST_URL"); }
    private String user() { return System.getenv().getOrDefault("JAVA_MIGRATION_TEST_USER", "postgres"); }
    private String password() { return System.getenv().getOrDefault("JAVA_MIGRATION_TEST_PASSWORD", ""); }

    @FunctionalInterface
    private interface SchemaCheck {
        void run(Connection connection, String schema) throws Exception;
    }
}
