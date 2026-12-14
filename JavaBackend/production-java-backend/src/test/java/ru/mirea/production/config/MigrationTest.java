package ru.mirea.production.config;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.sql.Connection;
import java.sql.DriverManager;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "JAVA_MIGRATION_TEST_URL", matches = ".+")
class MigrationTest {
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
                var migration=Flyway.configure().dataSource(url(),user(),password()).schemas(schema).defaultSchema(schema).locations("classpath:db/migration").target("16").load();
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

    @Test void v17DeletesOnlyUnreferencedLegacyFixturesAndPreservesBusinessData() throws Exception {
        inSchema((connection,schema)->{
            Flyway.configure().dataSource(url(),user(),password()).schemas(schema).defaultSchema(schema).locations("classpath:db/migration").target("16").load().migrate();
            try(var q=connection.createStatement()) {
                q.executeUpdate("INSERT INTO app_user(full_name,username,password_hash,role,active) VALUES "
                    + "('New User','SHOP_MANAGER-00000000-0000-0000-0000-000000000001','test-only','SHOP_MANAGER',true),"
                    + "('New User','WORKER-00000000-0000-0000-0000-000000000002','test-only','WORKER',false),"
                    + "('New User','REPORTING-00000000-0000-0000-0000-000000000003','test-only','REPORTING',true),"
                    + "('Normal employee','WORKER-00000000-0000-0000-0000-000000000004','test-only','WORKER',true),"
                    + "('New User','WORKER-regular-login','test-only','WORKER',true),"
                    + "('New User','WORKER-00000000-0000-0000-0000-000000000005','test-only','MANAGER',true),"
                    + "('New User','PLANNER-00000000-0000-0000-0000-000000000006','test-only','PLANNER',true),"
                    + "('Administrator','admin','test-only','ADMIN',true),"
                    + "('New User','SHOP_MANAGER-00000000-0000-0000-0000-000000000007','test-only','SHOP_MANAGER',true),"
                    + "('New User','REPORTING-00000000-0000-0000-0000-000000000008','test-only','REPORTING',true)");
                q.executeUpdate("INSERT INTO production_order(manager_id,due_date,comment) SELECT id,'2099-01-01','Preserve linked test account' FROM app_user WHERE username='SHOP_MANAGER-00000000-0000-0000-0000-000000000007'");
                q.executeUpdate("INSERT INTO manager_notification(manager_id,order_id,plan_id,type) SELECT u.id,(SELECT min(id) FROM production_order),123456,'PLAN_INVALIDATED' FROM app_user u WHERE username='REPORTING-00000000-0000-0000-0000-000000000008'");
                String deleted="'SHOP_MANAGER-00000000-0000-0000-0000-000000000001','WORKER-00000000-0000-0000-0000-000000000002','REPORTING-00000000-0000-0000-0000-000000000003'";
                String accounts;
                try(var r=q.executeQuery("SELECT jsonb_agg(to_jsonb(u) ORDER BY id)::text FROM app_user u WHERE username NOT IN ("+deleted+")")) { r.next();accounts=r.getString(1); }
                var before=new java.util.HashMap<String,String>();
                for(String table:java.util.List.of("production_order","production_order_item","order_item_operation","product","product_operation","manager_notification"))
                    try(var r=q.executeQuery("SELECT jsonb_agg(to_jsonb(t) ORDER BY id)::text FROM "+table+" t")) { r.next();before.put(table,r.getString(1)); }
                var latest=Flyway.configure().dataSource(url(),user(),password()).schemas(schema).defaultSchema(schema).locations("classpath:db/migration").load();
                assertEquals(1,latest.migrate().migrationsExecuted);assertEquals(0,latest.migrate().migrationsExecuted);
                try(var r=q.executeQuery("SELECT count(*) FROM app_user WHERE username IN ("+deleted+")")) { r.next();assertEquals(0,r.getInt(1)); }
                try(var r=q.executeQuery("SELECT jsonb_agg(to_jsonb(u) ORDER BY id)::text FROM app_user u")) { r.next();assertEquals(accounts,r.getString(1)); }
                for(var entry:before.entrySet()) try(var r=q.executeQuery("SELECT jsonb_agg(to_jsonb(t) ORDER BY id)::text FROM "+entry.getKey()+" t")) { r.next();assertEquals(entry.getValue(),r.getString(1),entry.getKey()); }
            }
        });
    }

    @Test void v17AlsoWorksOnCleanDatabaseWithoutLegacyTestAccounts() throws Exception {
        inSchema((connection,schema)->{
            var latest=Flyway.configure().dataSource(url(),user(),password()).schemas(schema).defaultSchema(schema).locations("classpath:db/migration").load();
            assertEquals(17,latest.migrate().migrationsExecuted);assertEquals(0,latest.migrate().migrationsExecuted);
            try(var q=connection.createStatement();var r=q.executeQuery("SELECT count(*) FROM app_user WHERE username IN ('ivan','andrey')")) { r.next();assertEquals(2,r.getInt(1)); }
            try(var q=connection.createStatement();var r=q.executeQuery("SELECT count(*) FROM product WHERE material IS NOT NULL AND length_mm>0 AND width_mm>0 AND height_mm>0 AND image_url LIKE '/images/demo-products/%.svg' AND length(description)>150 AND version=1")) { r.next();assertEquals(16,r.getInt(1)); }
            try(var q=connection.createStatement();var r=q.executeQuery("SELECT length_mm,diameter_mm,material FROM product WHERE title='Вал приводной'")) { r.next();assertEquals(240,r.getInt(1));assertEquals(40,r.getInt(2));assertEquals("Сталь 40Х",r.getString(3)); }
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
