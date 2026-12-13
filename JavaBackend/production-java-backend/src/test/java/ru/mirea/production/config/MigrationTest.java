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
                for (String role : java.util.List.of("CLIENT","PLANNER","SHOP_MANAGER","WORKER","REPORTING")) {
                    statement.executeUpdate("INSERT INTO app_user(full_name, username, password_hash, role) "
                            + "VALUES ('Test', '" + role + "', 'test-only-placeholder', '" + role + "')");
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
                .schemas(schema).defaultSchema(schema).locations("classpath:db/migration").target("11")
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

    @Test
    void v12PreservesPasswordsOwnershipAndPlansAndRenamesRole() throws Exception {
        inSchema((connection,schema)-> {
            flyway(schema,false).migrate();
            String accountsBefore;
            try(var q=connection.createStatement();var r=q.executeQuery("SELECT jsonb_agg(to_jsonb(u)-'role' ORDER BY id)::text FROM app_user u")) { r.next();accountsBefore=r.getString(1); }
            String before;
            try(var q=connection.createStatement();var r=q.executeQuery("SELECT jsonb_agg(to_jsonb(o)-'client_id' ORDER BY id)::text FROM production_order o")) { r.next();before=r.getString(1); }
            String owners;
            try(var q=connection.createStatement();var r=q.executeQuery("SELECT jsonb_agg(jsonb_build_array(id,client_id) ORDER BY id)::text FROM production_order")) { r.next();owners=r.getString(1); }
            var f=Flyway.configure().dataSource(url(),user(),password()).schemas(schema).defaultSchema(schema).locations("classpath:db/migration").target("12").load();
            assertEquals(1,f.migrate().migrationsExecuted);assertEquals(0,f.migrate().migrationsExecuted);
            try(var q=connection.createStatement();var r=q.executeQuery("SELECT jsonb_agg(to_jsonb(o)-'manager_id'-'customer_name'-'contact_person'-'customer_phone'-'customer_email' ORDER BY id)::text FROM production_order o")) { r.next();assertEquals(before,r.getString(1)); }
            try(var q=connection.createStatement();var r=q.executeQuery("SELECT jsonb_agg(jsonb_build_array(id,manager_id) ORDER BY id)::text FROM production_order")) { r.next();assertEquals(owners,r.getString(1)); }
            try(var q=connection.createStatement();var r=q.executeQuery("SELECT count(*) FROM app_user WHERE role='CLIENT'")) { r.next();assertEquals(0,r.getInt(1)); }
            try(var q=connection.createStatement();var r=q.executeQuery("SELECT jsonb_agg(to_jsonb(u)-'role' ORDER BY id)::text FROM app_user u")) { r.next();assertEquals(accountsBefore,r.getString(1)); }
            var ds=new org.springframework.jdbc.datasource.DriverManagerDataSource(url()+(url().contains("?")?"&":"?")+"currentSchema="+schema,user(),password());
            var encoder=new BCryptPasswordEncoder();
            new ru.mirea.production.user.service.AdminBootstrap(ds,encoder,false,"","","").initialize();
            try(var q=connection.createStatement();var r=q.executeQuery("SELECT count(*) FROM app_user WHERE role='ADMIN'")) { r.next();assertEquals(0,r.getInt(1)); }
            assertThrows(IllegalStateException.class, () -> new ru.mirea.production.user.service.AdminBootstrap(ds,encoder,true,"demo_client","test-password","Admin").initialize());
            try(var q=connection.createStatement();var r=q.executeQuery("SELECT role FROM app_user WHERE username='demo_client'")) { r.next();assertEquals("MANAGER",r.getString(1)); }
            new ru.mirea.production.user.service.AdminBootstrap(ds,encoder,true,"firstadmin","test-password","Administrator").initialize();
            // Repeated bootstrap must not reset the password or create another admin.
            new ru.mirea.production.user.service.AdminBootstrap(ds,encoder,true,"secondadmin","different-password","Other").initialize();
            try(var q=connection.createStatement();var r=q.executeQuery("SELECT username,password_hash FROM app_user WHERE role='ADMIN'")) { assertTrue(r.next());assertEquals("firstadmin",r.getString(1));assertTrue(encoder.matches("test-password",r.getString(2)));assertFalse(r.next()); }
        });
    }

    @Test void v14PreservesOrdersAndSupportsPendingInvalidatedCalculation() throws Exception {
        inSchema((connection,schema) -> {
            Flyway.configure().dataSource(url(),user(),password()).schemas(schema).defaultSchema(schema)
                    .locations("classpath:db/migration").target("13").load().migrate();
            String before;
            try(var q=connection.createStatement();var r=q.executeQuery("SELECT jsonb_agg(to_jsonb(o) ORDER BY id)::text FROM production_order o")) { r.next();before=r.getString(1); }
            var latest=Flyway.configure().dataSource(url(),user(),password()).schemas(schema).defaultSchema(schema)
                    .locations("classpath:db/migration").target("14").load();
            assertEquals(1,latest.migrate().migrationsExecuted);assertEquals(0,latest.migrate().migrationsExecuted);
            try(var q=connection.createStatement();var r=q.executeQuery("SELECT jsonb_agg(to_jsonb(o)-'invalidation_reason'-'invalidated_at'-'previous_planned_finish_at'-'recalculation_command_id'-'recalculation_previous_plan_id'-'recalculation_request' ORDER BY id)::text FROM production_order o")) { r.next();assertEquals(before,r.getString(1)); }
            try(var q=connection.createStatement()) {
                q.executeUpdate("UPDATE production_order SET go_plan_id=12345678,go_plan_status='INVALIDATED',calculation_state='UNKNOWN' WHERE id=(SELECT min(id) FROM production_order)");
                assertThrows(java.sql.SQLException.class,()->q.executeUpdate("UPDATE production_order SET go_plan_status=NULL WHERE id=(SELECT min(id) FROM production_order)"));
                assertThrows(java.sql.SQLException.class,()->q.executeUpdate("UPDATE production_order SET recalculation_command_id='partial' WHERE id=(SELECT min(id) FROM production_order)"));
                q.executeUpdate("UPDATE production_order SET recalculation_command_id='00000000-0000-0000-0000-000000000001',recalculation_previous_plan_id=12345678,recalculation_request='{}' WHERE id=(SELECT min(id) FROM production_order)");
            }
        });
    }

    @Test
    void v13AddsCatalogFieldsWithoutChangingOrdersRoutesOrExistingProducts() throws Exception {
        inSchema((connection,schema) -> {
            Flyway.configure().dataSource(url(),user(),password()).schemas(schema).defaultSchema(schema)
                    .locations("classpath:db/migration").target("12").load().migrate();
            try(var q=connection.createStatement()) {
                q.executeUpdate("INSERT INTO order_item_operation(order_item_id,source_operation_id,sequence_number,operation_type,title,time_per_unit_seconds) "
                        + "SELECT i.id,op.id,op.sequence_number,op.operation_type,'Frozen operation',op.time_per_unit_seconds "
                        + "FROM production_order_item i JOIN product_operation op ON op.product_id=i.product_id");
                String productsBefore, ordersBefore, snapshotsBefore;
                try(var r=q.executeQuery("SELECT jsonb_agg(to_jsonb(p) ORDER BY id)::text FROM product p")) { r.next();productsBefore=r.getString(1); }
                try(var r=q.executeQuery("SELECT jsonb_agg(to_jsonb(o) ORDER BY id)::text FROM production_order o")) { r.next();ordersBefore=r.getString(1); }
                try(var r=q.executeQuery("SELECT jsonb_agg(to_jsonb(o) ORDER BY id)::text FROM order_item_operation o")) { r.next();snapshotsBefore=r.getString(1); }
                var f=Flyway.configure().dataSource(url(),user(),password()).schemas(schema).defaultSchema(schema).locations("classpath:db/migration").target("13").load();
                assertEquals(1,f.migrate().migrationsExecuted);assertEquals(0,f.migrate().migrationsExecuted);
                try(var r=q.executeQuery("SELECT jsonb_agg(jsonb_build_object('id',id,'title',title,'description',description) ORDER BY id)::text FROM product")) { r.next();assertEquals(productsBefore,r.getString(1)); }
                try(var r=q.executeQuery("SELECT jsonb_agg(to_jsonb(o) ORDER BY id)::text FROM production_order o")) { r.next();assertEquals(ordersBefore,r.getString(1)); }
                try(var r=q.executeQuery("SELECT jsonb_agg(to_jsonb(o) ORDER BY id)::text FROM order_item_operation o")) { r.next();assertEquals(snapshotsBefore,r.getString(1)); }
                try(var r=q.executeQuery("SELECT count(*) FROM product WHERE article='PRD-'||id AND unit='PCS' AND active AND version=0")) { r.next();assertEquals(16,r.getInt(1)); }
                assertEquals("23514",assertThrows(SQLException.class,()->q.executeUpdate("UPDATE product SET length_mm=0")).getSQLState());
                assertEquals("23514",assertThrows(SQLException.class,()->q.executeUpdate("UPDATE product SET unit='KG'")).getSQLState());
                assertEquals("23505",assertThrows(SQLException.class,()->q.executeUpdate("UPDATE product SET article='SAME'")).getSQLState());
            }
        });
    }

    @Test void v15PreservesExistingOrdersAndAppliesOnlyOnce() throws Exception {
        inSchema((connection,schema)->{
            Flyway.configure().dataSource(url(),user(),password()).schemas(schema).defaultSchema(schema).locations("classpath:db/migration").target("14").load().migrate();
            String before;
            try(var q=connection.createStatement();var r=q.executeQuery("SELECT jsonb_agg(to_jsonb(o) ORDER BY id)::text FROM production_order o")) { r.next();before=r.getString(1); }
            var latest=Flyway.configure().dataSource(url(),user(),password()).schemas(schema).defaultSchema(schema).locations("classpath:db/migration").target("15").load();
            assertEquals(1,latest.migrate().migrationsExecuted);assertEquals(0,latest.migrate().migrationsExecuted);
            try(var q=connection.createStatement();var r=q.executeQuery("SELECT jsonb_agg(to_jsonb(o) ORDER BY id)::text FROM production_order o")) { r.next();assertEquals(before,r.getString(1)); }
            try(var q=connection.createStatement();var r=q.executeQuery("SELECT count(*) FROM manager_notification")) { r.next();assertEquals(0,r.getInt(1)); }
        });
    }

    @Test void v16EnrichesFreshDemoCatalogAndDoesNotRunTwice() throws Exception {
        inSchema((connection,schema)->{
            var latest=Flyway.configure().dataSource(url(),user(),password()).schemas(schema).defaultSchema(schema).locations("classpath:db/migration").load();
            assertEquals(16,latest.migrate().migrationsExecuted);assertEquals(0,latest.migrate().migrationsExecuted);
            try(var q=connection.createStatement();var r=q.executeQuery("SELECT count(*) FROM product WHERE material IS NOT NULL AND length_mm>0 AND width_mm>0 AND height_mm>0 AND image_url LIKE '/images/demo-products/%.svg' AND length(description)>150 AND version=1")) { r.next();assertEquals(16,r.getInt(1)); }
            try(var q=connection.createStatement();var r=q.executeQuery("SELECT length_mm,diameter_mm,material FROM product WHERE title='Вал приводной'")) { r.next();assertEquals(240,r.getInt(1));assertEquals(40,r.getInt(2));assertEquals("Сталь 40Х",r.getString(3)); }
        });
    }

    @Test void v16PreservesEditedProductsOrdersNormsAndCapturedRoutes() throws Exception {
        inSchema((connection,schema)->{
            Flyway.configure().dataSource(url(),user(),password()).schemas(schema).defaultSchema(schema).locations("classpath:db/migration").target("15").load().migrate();
            try(var q=connection.createStatement()) {
                q.executeUpdate("INSERT INTO order_item_operation(order_item_id,source_operation_id,sequence_number,operation_type,title,time_per_unit_seconds) SELECT i.id,op.id,op.sequence_number,op.operation_type,'Frozen operation',op.time_per_unit_seconds FROM production_order_item i JOIN product_operation op ON op.product_id=i.product_id");
                q.executeUpdate("UPDATE product SET version=2,description='Edited by admin' WHERE title='Вал приводной'");
                q.executeUpdate("UPDATE product SET material='  Custom bronze  ',description='Custom description',image_url='/custom/bush.svg' WHERE title='Втулка'");
                q.executeUpdate("UPDATE product SET article='CUSTOM-GEAR' WHERE title='Шестерня'");
                q.executeUpdate("UPDATE product SET length_mm=333 WHERE title='Фланец'");
                q.executeUpdate("UPDATE product SET active=false WHERE title='Крышка корпуса'");
                var before=new java.util.HashMap<String,String>();
                for(String table:java.util.List.of("production_order","production_order_item","order_item_operation","product_operation","product_material_requirement"))
                    try(var r=q.executeQuery("SELECT jsonb_agg(to_jsonb(t) ORDER BY id)::text FROM "+table+" t")) { r.next();before.put(table,r.getString(1)); }
                var migration=Flyway.configure().dataSource(url(),user(),password()).schemas(schema).defaultSchema(schema).locations("classpath:db/migration").load();
                assertEquals(1,migration.migrate().migrationsExecuted);assertEquals(0,migration.migrate().migrationsExecuted);
                for(var entry:before.entrySet()) try(var r=q.executeQuery("SELECT jsonb_agg(to_jsonb(t) ORDER BY id)::text FROM "+entry.getKey()+" t")) { r.next();assertEquals(entry.getValue(),r.getString(1),entry.getKey()); }
                try(var r=q.executeQuery("SELECT description,material,version FROM product WHERE title='Вал приводной'")) { r.next();assertEquals("Edited by admin",r.getString(1));assertNull(r.getString(2));assertEquals(2,r.getInt(3)); }
                try(var r=q.executeQuery("SELECT description,material,image_url FROM product WHERE title='Втулка'")) { r.next();assertEquals("Custom description",r.getString(1));assertEquals("  Custom bronze  ",r.getString(2));assertEquals("/custom/bush.svg",r.getString(3)); }
                try(var r=q.executeQuery("SELECT material,version FROM product WHERE article='CUSTOM-GEAR'")) { r.next();assertNull(r.getString(1));assertEquals(0,r.getInt(2)); }
                try(var r=q.executeQuery("SELECT length_mm FROM product WHERE title='Фланец'")) { r.next();assertEquals(333,r.getInt(1)); }
                try(var r=q.executeQuery("SELECT material,image_url,version FROM product WHERE title='Крышка корпуса'")) { r.next();assertNull(r.getString(1));assertNull(r.getString(2));assertEquals(0,r.getInt(3)); }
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
