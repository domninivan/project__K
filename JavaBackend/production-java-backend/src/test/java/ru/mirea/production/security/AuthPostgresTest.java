package ru.mirea.production.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import com.fasterxml.jackson.databind.ObjectMapper;
import javax.sql.DataSource;
import java.util.UUID;
import ru.mirea.production.user.entity.Role;
import static org.junit.jupiter.api.Assertions.*;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "JAVA_MIGRATION_TEST_URL", matches = ".+")
class AuthPostgresTest {
    @Autowired ru.mirea.production.planning.service.PlanningServiceImpl planning;
    ru.mirea.production.planning.PlanObservationFixture observations;
    @org.junit.jupiter.api.BeforeEach void mockObservations() { observations=new ru.mirea.production.planning.PlanObservationFixture(planning,new JdbcTemplate(dataSource)); }
    @org.junit.jupiter.api.AfterEach void restoreObservations() { observations.close(); }
    @Autowired MockMvc mvc;
    @Autowired DataSource dataSource;
    @Autowired PasswordEncoder encoder;
    @Autowired ObjectMapper json;

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void invalidLoginDoesNotLogPassword(CapturedOutput output) throws Exception {
        String password = "do-not-log-this-password-".repeat(5);
        mvc.perform(post("/api/auth/login").contentType("application/json")
                        .content(json.writeValueAsString(java.util.Map.of("username", "test", "password", password))))
                .andExpect(status().isBadRequest());
        assertFalse(output.getAll().contains(password), "Login validation leaked password to logs");
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("db.url", () -> System.getenv("JAVA_MIGRATION_TEST_URL"));
        registry.add("db.username", () -> System.getenv().getOrDefault("JAVA_MIGRATION_TEST_USER", "postgres"));
        registry.add("db.password", () -> System.getenv().getOrDefault("JAVA_MIGRATION_TEST_PASSWORD", ""));
        registry.add("JWT_SECRET_BASE64", () -> java.util.Base64.getEncoder().encodeToString(new byte[32]));
    }

    @Test
    void realLoginCreationQueriesAndOwnerIsolation() throws Exception {
        var jdbc = new JdbcTemplate(dataSource);
        String suffix = UUID.randomUUID().toString();
        String first = "first-" + suffix;
        String second = "second-" + suffix;
        String planner = "planner-" + suffix;
        register(planner, Role.PLANNER);
        String plannerToken = login(planner);
        long firstManagerId = register(first, Role.MANAGER);
        register(second, Role.MANAGER);
        Integer product = jdbc.queryForObject("INSERT INTO product(title,article) VALUES (?, gen_random_uuid()::text) RETURNING id",
                Integer.class, "Test " + suffix);
        String firstToken = login(first);
        String secondToken = login(second);
        mvc.perform(get("/api/me").header("Authorization", firstToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("MANAGER"));
        var created = mvc.perform(post("/api/orders").header("Authorization", firstToken)
                        .contentType("application/json").content("{\"dueDate\":\"2099-01-01\",\"comment\":\"Test\","
                                + "\"customer\":{\"customerName\":\"Test customer\",\"email\":\"test@example.org\"},\"managerId\":999999,\"items\":[{\"productId\":" + product + ",\"quantity\":2}]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.managerId").value(firstManagerId))
                .andExpect(jsonPath("$.managerName").value("Test Client"))
                .andExpect(jsonPath("$.customer.customerName").value("Test customer")).andReturn();
        int order = json.readTree(created.getResponse().getContentAsString()).get("id").asInt();
        assertEquals(firstManagerId, jdbc.queryForObject(
                "SELECT manager_id FROM production_order WHERE id = ?", Long.class, order));
        mvc.perform(get("/api/orders/" + order).header("Authorization", firstToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(order))
                .andExpect(jsonPath("$.status").value("NEW"))
                .andExpect(jsonPath("$.items[0].productId").value(product))
                .andExpect(jsonPath("$.items[0].quantity").value(2));
        mvc.perform(get("/api/orders/" + order).header("Authorization", secondToken)).andExpect(status().isNotFound());
        mvc.perform(delete("/api/orders/" + order).header("Authorization", secondToken)).andExpect(status().isNotFound());
        mvc.perform(get("/api/orders").header("Authorization", secondToken))
                .andExpect(status().isOk()).andExpect(content().json("[]"));
        mvc.perform(get("/api/orders").header("Authorization", firstToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(order));
        mvc.perform(get("/api/orders/" + order)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/orders/" + order).header("Authorization", plannerToken)).andExpect(status().isOk());
        jdbc.update("UPDATE app_user SET full_name=? WHERE id=?", "Updated client name", firstManagerId);
        mvc.perform(get("/api/orders/" + order).header("Authorization", plannerToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.managerId").value(firstManagerId))
                .andExpect(jsonPath("$.managerName").value("Updated client name"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
        mvc.perform(get("/api/orders").header("Authorization", plannerToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.id == " + order + ")].managerName")
                        .value(org.hamcrest.Matchers.contains("Updated client name")));
        jdbc.update("UPDATE production_order SET manager_id=NULL WHERE id=?", order);
        mvc.perform(get("/api/orders/" + order).header("Authorization", plannerToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.managerName").isEmpty());
        mvc.perform(get("/api/orders/" + order).header("Authorization", firstToken)).andExpect(status().isNotFound());
        mvc.perform(post("/api/orders").header("Authorization", plannerToken).contentType("application/json").content("{}"))
                .andExpect(status().isForbidden());
        jdbc.update("UPDATE app_user SET active = false WHERE username = ?", first);
        mvc.perform(get("/api/me").header("Authorization", firstToken)).andExpect(status().isUnauthorized());
    }

    @Test
    void onlyAdminCanCreateEmployeesAndReadDirectory() throws Exception {
        String admin=adminToken();
        for(Role role:Role.values()) {
            String username=role.name()+UUID.randomUUID();
            String body=json.writeValueAsString(java.util.Map.of("fullName","Employee","username",username,"password","test-password","role",role.name()));
            mvc.perform(post("/api/admin/users").contentType("application/json").content(body)).andExpect(status().isUnauthorized());
            mvc.perform(post("/api/admin/users").header("Authorization",admin).contentType("application/json").content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.role").value(role.name()))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
            assertTrue(encoder.matches("test-password",new JdbcTemplate(dataSource).queryForObject("SELECT password_hash FROM app_user WHERE username=?",String.class,username)));
            String token=login(username);
            if(role!=Role.ADMIN) {
                mvc.perform(get("/api/admin/users").header("Authorization",token)).andExpect(status().isForbidden());
                mvc.perform(post("/api/users").header("Authorization",token).contentType("application/json").content(body)).andExpect(status().isForbidden());
                mvc.perform(post("/api/admin/users").header("Authorization",token).contentType("application/json").content(body)).andExpect(status().isForbidden());
            }
            mvc.perform(post("/api/admin/users").header("Authorization",admin).contentType("application/json").content(body)).andExpect(status().isConflict());
        }
        mvc.perform(get("/api/admin/users").header("Authorization",admin)).andExpect(status().isOk()).andExpect(jsonPath("$[0].passwordHash").doesNotExist());
        mvc.perform(get("/api/orders").header("Authorization",admin)).andExpect(status().isForbidden());
        mvc.perform(post("/api/users").contentType("application/json").content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/admin/users").header("Authorization",admin).contentType("application/json").content("{}")).andExpect(status().isBadRequest());
    }

    @Test
    void customerIsRequiredAndValidated() throws Exception {
        String u="validation-"+UUID.randomUUID(); register(u,Role.MANAGER);String token=login(u);
        int product=new JdbcTemplate(dataSource).queryForObject("SELECT min(id) FROM product",Integer.class);
        for(Object customer:java.util.List.of(java.util.Map.of(),java.util.Map.of("customerName","Factory"),java.util.Map.of("customerName","Factory","email","bad-address"))) {
            String body=json.writeValueAsString(java.util.Map.of("dueDate","2099-01-01","items",java.util.List.of(java.util.Map.of("productId",product,"quantity",1)),"customer",customer));
            mvc.perform(post("/api/orders").header("Authorization",token).contentType("application/json").content(body)).andExpect(status().isBadRequest());
        }
        mvc.perform(post("/api/orders").header("Authorization",token).contentType("application/json").content("{\"dueDate\":\"2099-01-01\",\"items\":[{\"productId\":"+product+",\"quantity\":1}]}"))
            .andExpect(status().isBadRequest());
    }

    private String adminToken() throws Exception {
        String username="admin-"+UUID.randomUUID();
        new JdbcTemplate(dataSource).update("INSERT INTO app_user(full_name,username,password_hash,role) VALUES ('Test Admin',?,?,'ADMIN')",username,encoder.encode("test-password"));
        return login(username);
    }

    private long register(String username, Role role) throws Exception {
        var result = mvc.perform(post("/api/admin/users").header("Authorization",adminToken())
                        .contentType("application/json").content(json.writeValueAsString(java.util.Map.of(
                                "fullName", "Test Client", "username", username,
                                "password", "test-password", "role", role.name()))))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.role").value(role.name()))
                .andReturn();
        return json.readTree(result.getResponse().getContentAsString()).get("id").asLong();
    }

    private String login(String username) throws Exception {
        var result = mvc.perform(post("/api/auth/login").contentType("application/json")
                        .content(json.writeValueAsString(java.util.Map.of("username", username, "password", "test-password"))))
                .andExpect(status().isOk()).andReturn();
        return "Bearer " + json.readTree(result.getResponse().getContentAsString()).get("accessToken").asText();
    }
}
