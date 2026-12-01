package ru.mirea.production.planning;

import java.lang.reflect.Proxy;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.*;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.client.*;
import org.springframework.web.server.ResponseStatusException;
import ru.mirea.production.order.dto.*;
import ru.mirea.production.order.entity.enums.*;
import ru.mirea.production.planning.client.GoPlanningClient;
import ru.mirea.production.planning.dto.enums.PlanStatus;
import ru.mirea.production.planning.dto.response.*;
import ru.mirea.production.planning.exception.*;
import ru.mirea.production.planning.service.*;
import ru.mirea.production.security.*;
import ru.mirea.production.user.entity.Role;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "JAVA_MIGRATION_TEST_URL", matches = ".+")
class OrderCancellationPostgresTest {
    @Autowired DataSource dataSource;
    @Autowired PlanningServiceImpl planning;
    @Autowired OrderRouteService routes;
    @Autowired OrderPlanLinkService links;
    @Autowired TokenService tokens;
    @Autowired MockMvc mvc;
    JdbcTemplate jdbc;
    Object original;
    int order, planId;
    Account client, other, planner;
    AtomicReference<ProductionPlanResponse> remote;
    AtomicInteger posts, reads;
    Callable<PlanStatusResponse> cancelAction;
    Callable<ProductionPlanResponse> readAction;
    List<Map<String, Object>> snapshot;

    @DynamicPropertySource static void properties(DynamicPropertyRegistry r) {
        r.add("db.url", () -> System.getenv("JAVA_MIGRATION_TEST_URL"));
        r.add("db.username", () -> System.getenv().getOrDefault("JAVA_MIGRATION_TEST_USER", "postgres"));
        r.add("db.password", () -> System.getenv().getOrDefault("JAVA_MIGRATION_TEST_PASSWORD", ""));
        r.add("JWT_SECRET_BASE64", () -> Base64.getEncoder().encodeToString(new byte[32]));
    }

    @BeforeEach void setup() {
        jdbc = new JdbcTemplate(dataSource);
        original = ReflectionTestUtils.getField(planning, "goPlanningClient");
        client = account(Role.CLIENT); other = account(Role.CLIENT); planner = account(Role.PLANNER);
        order = jdbc.queryForObject("INSERT INTO production_order(due_date,comment,client_id) VALUES "
                + "('2099-01-10','Cancellation test',?) RETURNING id", Integer.class, client.principal().getId());
        int product = jdbc.queryForObject("SELECT min(id) FROM product", Integer.class);
        jdbc.update("INSERT INTO production_order_item(order_id,product_id,quantity) VALUES (?,?,2)", order, product);
        as(planner); routes.preparePlan(order); snapshot = snapshot();
        planId = 5000000 + order;
        jdbc.update("UPDATE production_order SET calculation_state='LINKED',go_plan_id=?,go_plan_status='PROPOSED', "
                + "planned_finish_at='2099-01-02T12:00:00Z' WHERE id=?", planId, order);
        remote = new AtomicReference<>(plan(PlanStatus.PROPOSED));
        posts = new AtomicInteger(); reads = new AtomicInteger();
        cancelAction = () -> cancel();
        readAction = () -> {
            if (remote.get() == null) throw HttpClientErrorException.create(HttpStatus.NOT_FOUND, "No plan", null, null, null);
            return remote.get();
        };
        var fake = (GoPlanningClient) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{GoPlanningClient.class},
                (proxy, method, args) -> {
                    assertFalse(TransactionSynchronizationManager.isActualTransactionActive(), "Go request inside transaction");
                    return switch (method.getName()) {
                        case "getOrderPlan" -> { reads.incrementAndGet(); yield readAction.call(); }
                        case "cancelOrderPlan" -> { posts.incrementAndGet(); yield cancelAction.call(); }
                        default -> throw new AssertionError("Unexpected Go method: " + method);
                    };
                });
        ReflectionTestUtils.setField(planning, "goPlanningClient", fake);
        as(client);
    }

    @AfterEach void cleanup() {
        ReflectionTestUtils.setField(planning, "goPlanningClient", original);
        SecurityContextHolder.clearContext();
        assertEquals(snapshot, snapshot(), "Cancellation must preserve the route snapshot");
    }

    @Test void clientCanCancelProposedPlanAndRepeatWithoutAnotherGoRequest() throws Exception {
        mvc.perform(delete(url()).header("Authorization", client.token())).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.cancellationState").value("COMPLETED"))
                .andExpect(jsonPath("$.planStatus").value("CANCELLED"));
        mvc.perform(delete(url()).header("Authorization", client.token())).andExpect(status().isOk());
        assertEquals(1, posts.get()); assertEquals(1, reads.get());
        as(planner);
        assertThrows(ResponseStatusException.class, () -> planning.planOrder(order));
        assertThrows(ResponseStatusException.class, () -> planning.acceptPlan(planId));
    }

    @Test void acceptedPlanCanBeCancelledThroughPlannerEndpoint() throws Exception {
        jdbc.update("UPDATE production_order SET status='PLANNED',go_plan_status='ACCEPTED' WHERE id=?", order);
        remote.set(plan(PlanStatus.ACCEPTED));
        mvc.perform(post("/api/planner/orders/" + order + "/cancel-plan").header("Authorization", planner.token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        assertCancelled();
    }

    @Test void clientCannotCancelAfterAgreementBeforeOrAfterPlanApproval() throws Exception {
        jdbc.update("UPDATE production_order SET proposal_status='ACCEPTED',proposal_plan_id=?, "
                + "proposed_date='2099-01-02',proposed_at=now(),responded_at=now(),agreed_date='2099-01-02' WHERE id=?",
                planId, order);
        for (String lifecycle : List.of("NEW", "PLANNED")) {
            jdbc.update("UPDATE production_order SET status=?,go_plan_status=? WHERE id=?", lifecycle,
                    lifecycle.equals("PLANNED") ? "ACCEPTED" : "PROPOSED", order);
            mvc.perform(delete(url()).header("Authorization", client.token())).andExpect(status().isConflict());
            assertEquals(lifecycle, state("status"));
            assertEquals("NONE", state("cancellation_state"));
            assertEquals("2099-01-02", state("agreed_date"));
        }
        assertEquals(0, posts.get()); assertEquals(0, reads.get());
    }

    @Test void rejectedBaselineCanBeCancelledInsteadOfRecalculated() {
        jdbc.update("UPDATE production_order SET calculation_state='NOT_CALCULATED',go_plan_status='REJECTED', "
                + "proposal_status='REJECTED',proposal_plan_id=?,proposed_date='2099-01-02', "
                + "proposed_at=now(),responded_at=now() WHERE id=?", planId, order);
        remote.set(plan(PlanStatus.REJECTED));
        planning.cancelOrder(order);
        assertCancelled(); assertEquals("REJECTED", state("go_plan_status"));
        assertEquals(0, posts.get());
    }

    @Test void completionRechecksLifecycleAfterNetworkCall() {
        readAction = () -> { throw new ResourceAccessException("Go unavailable"); };
        assertThrows(GoServiceUnavailableException.class, () -> planning.cancelOrder(order));
        jdbc.update("UPDATE production_order SET status='IN_PRODUCTION' WHERE id=?", order);
        assertThrows(ResponseStatusException.class, () -> links.completeCancellation(order,
                new PlanStatusResponse(planId, order, PlanStatus.CANCELLED, null), remote.get().plannedFinishAt()));
        assertEquals("IN_PRODUCTION", state("status"));
    }

    @Test void uncalculatedOrderWithNoGoPlanCanBeCancelled() {
        jdbc.update("UPDATE production_order SET calculation_state='NOT_CALCULATED',go_plan_id=NULL,go_plan_status=NULL WHERE id=?", order);
        remote.set(null);
        assertEquals(StatusEnum.CANCELLED, planning.cancelOrder(order).getStatus());
        assertEquals(0, posts.get());
        assertCancelled();
    }

    @Test void legacyGoPlanIsDiscoveredAndCancelledBeforeLocalCompletion() {
        jdbc.update("UPDATE production_order SET calculation_state='NOT_CALCULATED',go_plan_id=NULL,go_plan_status=NULL WHERE id=?", order);
        var result = planning.cancelOrder(order);
        assertEquals(planId, result.getPlanId());
        assertEquals(PlanStatus.CANCELLED, result.getPlanStatus());
        assertCancelled();
    }

    @Test void rejectedPlanDoesNotNeedAnotherGoTransition() {
        remote.set(plan(PlanStatus.REJECTED));
        var result = planning.cancelOrder(order);
        assertEquals(PlanStatus.REJECTED, result.getPlanStatus());
        assertEquals(0, posts.get());
        assertCancelled();
    }

    @Test void lostCancellationResponseIsRecoveredByGet() {
        cancelAction = () -> { cancel(); throw new ResourceAccessException("Lost response after commit"); };
        planning.cancelOrder(order);
        assertCancelled(); assertEquals(1, posts.get());
    }

    @Test void outageLeavesDurablePendingStateAndBlocksOtherCommandsUntilRetry() throws Exception {
        readAction = () -> { throw new ResourceAccessException("Go unavailable"); };
        mvc.perform(delete(url()).header("Authorization", client.token())).andExpect(status().isServiceUnavailable());
        assertEquals("PENDING", state("cancellation_state")); assertEquals("NEW", state("status"));
        mvc.perform(get(url()).header("Authorization", planner.token())).andExpect(status().isOk())
                .andExpect(jsonPath("$.canCalculate").value(false));
        as(planner);
        assertThrows(ResponseStatusException.class, () -> planning.planOrder(order));
        assertThrows(ResponseStatusException.class, () -> planning.proposeDate(order, new DateProposalRequest(planId, "")));
        as(client);
        assertThrows(ResponseStatusException.class, () -> planning.respondToDate(order, new DateResponseRequest(planId, true, "")));
        readAction = () -> remote.get();
        planning.cancelOrder(order); assertCancelled();
    }

    @Test void restartAfterLostReplyCompletesFromRemoteCancelledWithoutAnotherPost() {
        cancelAction = () -> { cancel(); throw new ResourceAccessException("Lost response"); };
        readAction = () -> {
            if (reads.get() > 1) throw new ResourceAccessException("Recovery temporarily unavailable");
            return remote.get();
        };
        assertThrows(GoServiceUnavailableException.class, () -> planning.cancelOrder(order));
        assertEquals("PENDING", state("cancellation_state"));
        readAction = () -> remote.get();
        planning.cancelOrder(order);
        assertCancelled(); assertEquals(1, posts.get());
    }

    @Test void missingOrDifferentKnownPlanCannotProduceFalseCompletion() {
        remote.set(null);
        assertThrows(GoConflictException.class, () -> planning.cancelOrder(order));
        remote.set(new ProductionPlanResponse(planId + 1, order, null, OffsetDateTime.now(), null, true, PlanStatus.PROPOSED, List.of()));
        assertThrows(GoConflictException.class, () -> planning.cancelOrder(order));
        assertEquals("PENDING", state("cancellation_state")); assertEquals("NEW", state("status"));
        assertEquals(0, posts.get());
    }

    @Test void invalidGoResponseDoesNotMarkOrderCancelled() {
        cancelAction = () -> new PlanStatusResponse(planId + 1, order, PlanStatus.CANCELLED, null);
        assertThrows(GoServiceException.class, () -> planning.cancelOrder(order));
        assertEquals("PENDING", state("cancellation_state")); assertEquals("NEW", state("status"));
    }

    @Test void ownershipAndXmlRoleRulesApplyBeforeContactingGo() throws Exception {
        mvc.perform(delete(url()).header("Authorization", other.token())).andExpect(status().isNotFound());
        mvc.perform(delete(url()).header("Authorization", planner.token())).andExpect(status().isForbidden());
        mvc.perform(post("/api/planner/orders/" + order + "/cancel-plan").header("Authorization", client.token()))
                .andExpect(status().isForbidden());
        mvc.perform(delete(url())).andExpect(status().isUnauthorized());
        assertEquals(0, posts.get()); assertEquals(0, reads.get());
        assertEquals("NONE", state("cancellation_state"));
    }

    @Test void productionAndUnresolvedCalculationsCannotBeCancelled() {
        for (String status : List.of("IN_PRODUCTION", "COMPLETED")) {
            jdbc.update("UPDATE production_order SET status=? WHERE id=?", status, order);
            assertThrows(ResponseStatusException.class, () -> planning.cancelOrder(order));
        }
        jdbc.update("UPDATE production_order SET status='NEW',calculation_state='NOT_CALCULATED',go_plan_id=NULL,go_plan_status=NULL WHERE id=?", order);
        for (String calculation : List.of("CALCULATING", "UNKNOWN")) {
            jdbc.update("UPDATE production_order SET calculation_state=? WHERE id=?", calculation, order);
            assertThrows(ResponseStatusException.class, () -> planning.cancelOrder(order));
        }
        assertEquals(0, reads.get()); assertEquals("NONE", state("cancellation_state"));
    }

    @Test void delayedApprovalAndPlanReadsCannotResurrectCancelledOrder() {
        jdbc.update("UPDATE production_order SET proposal_status='ACCEPTED',proposal_plan_id=?,proposed_date='2099-01-02', "
                + "proposed_at=now(),responded_at=now(),agreed_date='2099-01-02' WHERE id=?", planId, order);
        as(planner); var context = links.prepareAcceptance(planId);
        as(planner); planning.cancelOrder(order);
        as(planner);
        assertThrows(ResponseStatusException.class, () -> links.completeAcceptance(context,
                new PlanStatusResponse(planId, order, PlanStatus.ACCEPTED, null)));
        links.link(order, plan(PlanStatus.PROPOSED));
        links.observeStatus(new PlanStatusResponse(planId, order, PlanStatus.ACCEPTED, null));
        assertCancelled(); assertEquals("CANCELLED", state("go_plan_status"));
    }

    @Test void simultaneousCancellationsRecoverGoNotFoundAfterFirstCommit() throws Exception {
        var barrier = new CyclicBarrier(2);
        readAction = () -> {
            var result = remote.get();
            if (reads.get() <= 2) barrier.await(10, TimeUnit.SECONDS);
            return result;
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            Callable<StatusEnum> command = () -> {
                as(client);
                try { return planning.cancelOrder(order).getStatus(); }
                finally { SecurityContextHolder.clearContext(); }
            };
            var first = pool.submit(command); var second = pool.submit(command);
            assertEquals(StatusEnum.CANCELLED, first.get(15, TimeUnit.SECONDS));
            assertEquals(StatusEnum.CANCELLED, second.get(15, TimeUnit.SECONDS));
        }
        assertCancelled();
    }

    private PlanStatusResponse cancel() {
        var current = remote.get();
        if (current.status() != PlanStatus.PROPOSED && current.status() != PlanStatus.ACCEPTED
                || !remote.compareAndSet(current, plan(PlanStatus.CANCELLED))) {
            throw HttpClientErrorException.create(HttpStatus.NOT_FOUND, "No active plan", null, null, null);
        }
        return new PlanStatusResponse(planId, order, PlanStatus.CANCELLED, OffsetDateTime.now());
    }
    private ProductionPlanResponse plan(PlanStatus status) {
        return new ProductionPlanResponse(planId, order, null, OffsetDateTime.parse("2099-01-02T12:00:00Z"), null, true, status, List.of());
    }
    private List<Map<String, Object>> snapshot() {
        return jdbc.queryForList("SELECT o.* FROM order_item_operation o JOIN production_order_item i ON i.id=o.order_item_id "
                + "WHERE i.order_id=? ORDER BY o.id", order);
    }
    private String url() { return "/api/orders/" + order; }
    private String state(String column) { return jdbc.queryForObject("SELECT " + column + " FROM production_order WHERE id=?", String.class, order); }
    private void assertCancelled() { assertEquals("CANCELLED", state("status")); assertEquals("COMPLETED", state("cancellation_state")); }
    private Account account(Role role) {
        String username = "cancel-" + UUID.randomUUID();
        long id = jdbc.queryForObject("INSERT INTO app_user(full_name,username,password_hash,role) VALUES ('Cancel user',?,'test-only',?) RETURNING id",
                Long.class, username, role.name());
        var actor = new AppPrincipal(id, "Cancel user", username, "unused", role, true);
        return new Account(actor, "Bearer " + tokens.issue(actor).accessToken());
    }
    private void as(Account account) {
        var actor = account.principal();
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(actor, null, actor.getAuthorities()));
    }
    record Account(AppPrincipal principal, String token) {}
}
