package ru.mirea.production.planning;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.lang.reflect.Proxy;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import javax.sql.DataSource;
import com.fasterxml.jackson.databind.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import ru.mirea.production.order.dto.DateResponseRequest;
import ru.mirea.production.order.service.ProductionOrderService;
import ru.mirea.production.security.*;
import ru.mirea.production.user.entity.Role;
import ru.mirea.production.planning.client.GoPlanningClient;
import ru.mirea.production.planning.dto.enums.PlanStatus;
import ru.mirea.production.planning.dto.response.ProductionPlanResponse;
import ru.mirea.production.planning.dto.response.PlanStatusResponse;
import ru.mirea.production.planning.service.PlanningServiceImpl;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "JAVA_MIGRATION_TEST_URL", matches = ".+")
class OrderDateAgreementPostgresTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired DataSource dataSource;
    @Autowired TokenService tokens;
    @Autowired ProductionOrderService orders;
    @Autowired PlanningServiceImpl planning;
    JdbcTemplate jdbc;
    Account client, other, planner;
    int order, plan;

    @DynamicPropertySource static void properties(DynamicPropertyRegistry r) {
        r.add("db.url", () -> System.getenv("JAVA_MIGRATION_TEST_URL"));
        r.add("db.username", () -> System.getenv().getOrDefault("JAVA_MIGRATION_TEST_USER", "postgres"));
        r.add("db.password", () -> System.getenv().getOrDefault("JAVA_MIGRATION_TEST_PASSWORD", ""));
        r.add("JWT_SECRET_BASE64", () -> Base64.getEncoder().encodeToString(new byte[32]));
    }

    @BeforeEach void setup() throws Exception {
        jdbc = new JdbcTemplate(dataSource);
        client = account(Role.CLIENT); other = account(Role.CLIENT); planner = account(Role.PLANNER);
        int product = jdbc.queryForObject("SELECT min(id) FROM product", Integer.class);
        order = read(mvc.perform(post("/api/orders").header("Authorization", client.token())
                .contentType("application/json").content(json.writeValueAsString(Map.of(
                        "dueDate", "2099-01-10", "comment", "Date agreement test",
                        "items", List.of(Map.of("productId", product, "quantity", 20))))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.proposalStatus").value("NONE"))).get("id").asInt();
        plan = 2000000 + order;
        jdbc.update("UPDATE production_order SET calculation_state='LINKED', go_plan_id=?, go_plan_status='PROPOSED', "
                + "planned_finish_at='2099-01-01T22:30:00Z' WHERE id=?", plan, order);
    }
    @AfterEach void cleanup() { SecurityContextHolder.clearContext(); }

    @Test void proposalAndAcceptancePersistWithMoscowDateAndSafeRetries() throws Exception {
        var first = read(propose(planner.token(), plan, "  Срок по расчёту  ").andExpect(status().isOk())
                .andExpect(jsonPath("$.proposedDate").value("2099-01-02"))
                .andExpect(jsonPath("$.proposalStatus").value("PENDING"))
                .andExpect(jsonPath("$.proposalComment").value("Срок по расчёту")));
        var repeated = read(propose(planner.token(), plan, "Срок по расчёту").andExpect(status().isOk()));
        assertEquals(first.get("proposedAt"), repeated.get("proposedAt"));
        propose(planner.token(), plan, "Изменённое предложение").andExpect(status().isConflict());
        var accepted = read(respond(client.token(), plan, true, "  Подходит  ").andExpect(status().isOk())
                .andExpect(jsonPath("$.proposalStatus").value("ACCEPTED"))
                .andExpect(jsonPath("$.agreedDate").value("2099-01-02"))
                .andExpect(jsonPath("$.dueDate").value("2099-01-10"))
                .andExpect(jsonPath("$.status").value("NEW"))
                .andExpect(jsonPath("$.planStatus").value("PROPOSED")));
        var again = read(respond(client.token(), plan, true, "Подходит").andExpect(status().isOk()));
        assertEquals(accepted.get("respondedAt"), again.get("respondedAt"));
        respond(client.token(), plan, false, "Передумал").andExpect(status().isConflict());
        mvc.perform(get("/api/orders/" + order).header("Authorization", planner.token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.clientResponse").value("Подходит"))
                .andExpect(jsonPath("$.proposalStatus").value("ACCEPTED"));
    }

    @Test void rejectionReleasesGoPlanAndAllowsPlannerToRecalculate() throws Exception {
        Object original = ReflectionTestUtils.getField(planning, "goPlanningClient");
        var remote = new AtomicReference<>(PlanStatus.PROPOSED);
        var unavailable = new AtomicBoolean(true);
        var fake = (GoPlanningClient) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{GoPlanningClient.class},
                (proxy, method, args) -> {
                    assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
                    if (unavailable.get()) throw new ResourceAccessException("Go unavailable");
                    if (method.getName().equals("getOrderPlan")) return new ProductionPlanResponse(
                            plan, order, null, OffsetDateTime.parse("2099-01-01T22:30:00Z"),
                            LocalDate.of(2099, 1, 10), true, remote.get(), List.of());
                    if (method.getName().equals("rejectPlan")) {
                        remote.set(PlanStatus.REJECTED);
                        return new PlanStatusResponse(plan, order, remote.get(), null);
                    }
                    throw new AssertionError("Unexpected Go method: " + method);
                });
        ReflectionTestUtils.setField(planning, "goPlanningClient", fake);
        try {
            propose(planner.token(), plan, "").andExpect(status().isOk());
            respond(client.token(), plan, false, "Нужен другой срок").andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.status").value(503));
            assertEquals("REJECTED", jdbc.queryForObject("SELECT proposal_status FROM production_order WHERE id=?", String.class, order));
            assertEquals("LINKED", jdbc.queryForObject("SELECT calculation_state FROM production_order WHERE id=?", String.class, order));
            unavailable.set(false);
            var rejected = read(respond(client.token(), plan, false, "Нужен другой срок").andExpect(status().isOk())
                    .andExpect(jsonPath("$.proposalStatus").value("REJECTED"))
                    .andExpect(jsonPath("$.calculationState").value("NOT_CALCULATED"))
                    .andExpect(jsonPath("$.planStatus").value("REJECTED")));
            assertTrue(rejected.get("agreedDate").isNull());
            respond(client.token(), plan, false, "Нужен другой срок").andExpect(status().isOk());
            respond(client.token(), plan, true, "").andExpect(status().isConflict());
            mvc.perform(get("/api/orders/" + order).header("Authorization", planner.token()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.canCalculate").value(true));
        } finally { ReflectionTestUtils.setField(planning, "goPlanningClient", original); }
    }

    @Test void roleAndOwnerChecksProtectBothCommands() throws Exception {
        propose(client.token(), plan, "").andExpect(status().isForbidden());
        mvc.perform(post(proposalUrl()).contentType("application/json").content("{}"))
                .andExpect(status().isUnauthorized());
        propose(planner.token(), plan, "").andExpect(status().isOk());
        respond(planner.token(), plan, true, "").andExpect(status().isForbidden());
        respond(other.token(), plan, true, "").andExpect(status().isNotFound());
        mvc.perform(post(responseUrl()).contentType("application/json").content("{}"))
                .andExpect(status().isUnauthorized());
        assertEquals("PENDING", jdbc.queryForObject("SELECT proposal_status FROM production_order WHERE id=?", String.class, order));
    }

    @Test void missingStaleAndInactiveProposalsCannotBeAnswered() throws Exception {
        respond(client.token(), plan, true, "").andExpect(status().isConflict());
        propose(planner.token(), plan + 1, "").andExpect(status().isConflict());
        propose(planner.token(), plan, "").andExpect(status().isOk());
        respond(client.token(), plan + 1, true, "").andExpect(status().isConflict());
        jdbc.update("UPDATE production_order SET go_plan_id=? WHERE id=?", plan + 1, order);
        respond(client.token(), plan, true, "").andExpect(status().isConflict());
        respond(client.token(), plan + 1, true, "").andExpect(status().isConflict());
        jdbc.update("UPDATE production_order SET go_plan_id=?, go_plan_status='ACCEPTED' WHERE id=?", plan, order);
        respond(client.token(), plan, true, "").andExpect(status().isConflict());
        jdbc.update("UPDATE production_order SET go_plan_status='PROPOSED', status='CANCELLED' WHERE id=?", order);
        respond(client.token(), plan, true, "").andExpect(status().isConflict());
        propose(planner.token(), plan, "").andExpect(status().isConflict());
    }

    @Test void noClientNoForecastAndUncertainCalculationBlockProposals() throws Exception {
        jdbc.update("UPDATE production_order SET client_id=NULL WHERE id=?", order);
        propose(planner.token(), plan, "").andExpect(status().isConflict());
        jdbc.update("UPDATE production_order SET client_id=?, planned_finish_at=NULL WHERE id=?", client.id(), order);
        propose(planner.token(), plan, "").andExpect(status().isConflict());
        jdbc.update("UPDATE production_order SET calculation_state='UNKNOWN', go_plan_id=NULL, go_plan_status=NULL WHERE id=?", order);
        propose(planner.token(), plan, "").andExpect(status().isConflict());
    }

    @Test void validatesBodyBeforeChangingOrder() throws Exception {
        for (String body : List.of("{}", "{", "{\"planId\":0}", json.writeValueAsString(Map.of("planId", plan, "comment", "x".repeat(501))))) {
            mvc.perform(post(proposalUrl()).header("Authorization", planner.token()).contentType("application/json").content(body))
                    .andExpect(status().isBadRequest());
        }
        for (String body : List.of("{}", "{\"planId\":1}", json.writeValueAsString(Map.of("planId", plan, "accepted", true, "comment", "x".repeat(501))))) {
            mvc.perform(post(responseUrl()).header("Authorization", client.token()).contentType("application/json").content(body))
                    .andExpect(status().isBadRequest());
        }
        assertEquals("NONE", jdbc.queryForObject("SELECT proposal_status FROM production_order WHERE id=?", String.class, order));
    }

    @Test void concurrentOppositeAnswersSaveOnlyOneDecision() throws Exception {
        propose(planner.token(), plan, "").andExpect(status().isOk());
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var yes = executor.submit(() -> answer(start, true));
            var no = executor.submit(() -> answer(start, false));
            start.countDown();
            assertNotEquals(yes.get(20, TimeUnit.SECONDS), no.get(20, TimeUnit.SECONDS));
        }
        String state = jdbc.queryForObject("SELECT proposal_status FROM production_order WHERE id=?", String.class, order);
        assertTrue(Set.of("ACCEPTED", "REJECTED").contains(state));
        assertNotNull(jdbc.queryForObject("SELECT responded_at FROM production_order WHERE id=?", java.sql.Timestamp.class, order));
    }

    private boolean answer(CountDownLatch start, boolean accepted) throws Exception {
        start.await(10, TimeUnit.SECONDS);
        var principal = new AppPrincipal(client.id(), "Client", "client", "unused", Role.CLIENT, true);
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));
        try { orders.respondToDate(order, new DateResponseRequest(plan, accepted, "Concurrent answer")); return true; }
        catch (ResponseStatusException conflict) { assertEquals(409, conflict.getStatusCode().value()); return false; }
        finally { SecurityContextHolder.clearContext(); }
    }
    private ResultActions propose(String token, int planId, String comment) throws Exception {
        return mvc.perform(post(proposalUrl()).header("Authorization", token).contentType("application/json")
                .content(json.writeValueAsString(Map.of("planId", planId, "comment", comment))));
    }
    private ResultActions respond(String token, int planId, boolean accepted, String comment) throws Exception {
        return mvc.perform(post(responseUrl()).header("Authorization", token).contentType("application/json")
                .content(json.writeValueAsString(Map.of("planId", planId, "accepted", accepted, "comment", comment))));
    }
    private String proposalUrl() { return "/api/planner/orders/" + order + "/date-proposal"; }
    private String responseUrl() { return "/api/orders/" + order + "/date-response"; }
    private JsonNode read(ResultActions result) throws Exception { return json.readTree(result.andReturn().getResponse().getContentAsString()); }
    private Account account(Role role) {
        String username = "agreement-" + UUID.randomUUID();
        long id = jdbc.queryForObject("INSERT INTO app_user(full_name, username, password_hash, role) VALUES (?, ?, ?, ?) RETURNING id",
                Long.class, "Agreement user", username, "test-only-not-a-password", role.name());
        String token = tokens.issue(new AppPrincipal(id, "Agreement user", username, "unused", role, true)).accessToken();
        return new Account(id, "Bearer " + token);
    }
    record Account(long id, String token) {}
}
