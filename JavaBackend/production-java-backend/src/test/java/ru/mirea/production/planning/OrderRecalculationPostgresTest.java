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
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.*;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.client.*;
import org.springframework.web.server.ResponseStatusException;
import ru.mirea.production.order.dto.*;
import ru.mirea.production.planning.client.GoPlanningClient;
import ru.mirea.production.planning.dto.enums.PlanStatus;
import ru.mirea.production.planning.dto.request.PlanningRequest;
import ru.mirea.production.planning.dto.response.*;
import ru.mirea.production.planning.exception.*;
import ru.mirea.production.planning.service.*;
import ru.mirea.production.security.AppPrincipal;
import ru.mirea.production.user.entity.Role;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@EnabledIfEnvironmentVariable(named = "JAVA_MIGRATION_TEST_URL", matches = ".+")
class OrderRecalculationPostgresTest {
    @Autowired DataSource dataSource;
    @Autowired PlanningServiceImpl planning;
    @Autowired OrderRouteService routes;
    JdbcTemplate jdbc;
    Object original;
    int order, oldPlan;
    long client;
    AtomicReference<ProductionPlanResponse> remote;
    AtomicInteger creates, rejects;
    Callable<ProductionPlanResponse> createAction;
    Callable<PlanStatusResponse> rejectAction;
    PlanningRequest frozenRequest;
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
        client = jdbc.queryForObject("INSERT INTO app_user(full_name,username,password_hash,role) VALUES "
                + "('Recalculation client',?,'test-only','CLIENT') RETURNING id", Long.class, "recalc-" + UUID.randomUUID());
        order = jdbc.queryForObject("INSERT INTO production_order(due_date,comment,client_id) VALUES "
                + "('2099-01-10','Recalculation test',?) RETURNING id", Integer.class, client);
        int product = jdbc.queryForObject("SELECT min(id) FROM product", Integer.class);
        jdbc.update("INSERT INTO production_order_item(order_id,product_id,quantity) VALUES (?,?,2)", order, product);
        oldPlan = 4000000 + order * 10;
        as(Role.PLANNER);
        frozenRequest = routes.preparePlan(order);
        snapshot = snapshot();
        jdbc.update("UPDATE production_order SET calculation_state='LINKED',go_plan_id=?,go_plan_status='PROPOSED', "
                + "planned_finish_at='2099-01-02T12:00:00Z',proposal_plan_id=?,proposed_date='2099-01-02', "
                + "proposal_status='PENDING',proposed_at=now(),proposal_comment='' WHERE id=?", oldPlan, oldPlan, order);
        remote = new AtomicReference<>(plan(oldPlan, PlanStatus.PROPOSED));
        creates = new AtomicInteger(); rejects = new AtomicInteger();
        createAction = () -> { remote.set(plan(oldPlan + 1, PlanStatus.PROPOSED)); return remote.get(); };
        rejectAction = () -> {
            remote.set(plan(oldPlan, PlanStatus.REJECTED));
            return new PlanStatusResponse(oldPlan, order, PlanStatus.REJECTED, OffsetDateTime.now());
        };
        var fake = (GoPlanningClient) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{GoPlanningClient.class},
                (proxy, method, args) -> {
                    assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
                    return switch (method.getName()) {
                        case "getOrderPlan" -> remote.get();
                        case "rejectPlan" -> { rejects.incrementAndGet(); yield rejectAction.call(); }
                        case "createPlan" -> {
                            creates.incrementAndGet();
                            assertEquals(frozenRequest.items(), ((PlanningRequest) args[0]).items());
                            yield createAction.call();
                        }
                        default -> throw new AssertionError("Unexpected Go method: " + method);
                    };
                });
        ReflectionTestUtils.setField(planning, "goPlanningClient", fake);
        as(Role.CLIENT);
    }

    @AfterEach void cleanup() {
        ReflectionTestUtils.setField(planning, "goPlanningClient", original);
        SecurityContextHolder.clearContext();
    }

    @Test void rejectionRetryRecalculationAndNewProposalKeepSnapshot() {
        reject();
        assertEquals("NOT_CALCULATED", state());
        reject();
        assertEquals(1, rejects.get());
        as(Role.PLANNER);
        assertEquals(oldPlan, planning.getOrderPlan(order).planId());
        assertEquals("NOT_CALCULATED", state());
        assertEquals(oldPlan + 1, planning.planOrder(order).planId());
        assertEquals(snapshot, snapshot());
        assertEquals(1, creates.get());
        assertThrows(ResponseStatusException.class, () -> planning.acceptPlan(oldPlan + 1));
        as(Role.CLIENT);
        assertThrows(ResponseStatusException.class, this::reject);
        as(Role.PLANNER);
        planning.proposeDate(order, new DateProposalRequest(oldPlan + 1, "New proposal"));
        as(Role.CLIENT);
        var accepted = planning.respondToDate(order, new DateResponseRequest(oldPlan + 1, true, "OK"));
        assertEquals(oldPlan + 1, accepted.getProposalPlanId());
    }

    @Test void rejectionOutagePreservesDecisionButBlocksCalculationUntilRetry() {
        rejectAction = () -> { throw new ResourceAccessException("Not delivered"); };
        assertThrows(GoServiceUnavailableException.class, this::reject);
        assertEquals("REJECTED", jdbc.queryForObject("SELECT proposal_status FROM production_order WHERE id=?", String.class, order));
        assertEquals("LINKED", state());
        as(Role.PLANNER);
        assertThrows(ResponseStatusException.class, () -> planning.planOrder(order));
        assertEquals(0, creates.get());
        remote.set(plan(oldPlan, PlanStatus.REJECTED));
        as(Role.CLIENT);
        reject();
        assertEquals("NOT_CALCULATED", state());
        assertEquals(1, rejects.get());
    }

    @Test void lostRejectionReplyIsRecoveredWithoutAnotherRejection() {
        rejectAction = () -> { remote.set(plan(oldPlan, PlanStatus.REJECTED)); throw new ResourceAccessException("Lost reply"); };
        reject(); reject();
        assertEquals("NOT_CALCULATED", state());
        assertEquals(1, rejects.get());
    }

    @Test void otherOrAcceptedGoPlanCannotUnlockRecalculation() {
        remote.set(plan(oldPlan + 1, PlanStatus.PROPOSED));
        assertThrows(GoConflictException.class, this::reject);
        remote.set(plan(oldPlan, PlanStatus.ACCEPTED));
        assertThrows(GoConflictException.class, this::reject);
        assertEquals("LINKED", state());
        assertEquals(0, rejects.get());
    }

    @Test void unknownRecalculationCannotAdoptOldRejectedPlanOrSendAnotherPost() {
        reject(); as(Role.PLANNER);
        createAction = () -> { throw new ResourceAccessException("Unknown result"); };
        assertThrows(GoServiceUnavailableException.class, () -> planning.planOrder(order));
        assertEquals("UNKNOWN", state());
        assertEquals(oldPlan, planning.getOrderPlan(order).planId());
        assertEquals("UNKNOWN", state());
        assertThrows(ResponseStatusException.class, () -> planning.planOrder(order));
        assertEquals(1, creates.get());
        remote.set(plan(oldPlan + 1, PlanStatus.PROPOSED));
        assertEquals(oldPlan + 1, planning.planOrder(order).planId());
        assertEquals("LINKED", state());
        assertEquals(1, creates.get());
    }

    @Test void lostNewPlanReplyAdoptsNewPlanAndKeepsSnapshot() {
        reject(); as(Role.PLANNER);
        createAction = () -> { remote.set(plan(oldPlan + 1, PlanStatus.PROPOSED)); throw new ResourceAccessException("Lost new plan reply"); };
        assertEquals(oldPlan + 1, planning.planOrder(order).planId());
        assertEquals("LINKED", state());
        assertEquals(snapshot, snapshot());
        assertEquals(1, creates.get());
    }

    @Test void definiteCreateRejectionAllowsRetryWithRetainedBaseline() {
        reject(); as(Role.PLANNER);
        createAction = () -> { throw HttpClientErrorException.create(HttpStatus.BAD_REQUEST, "Rejected", null, null, null); };
        assertThrows(GoBadRequestException.class, () -> planning.planOrder(order));
        assertEquals("NOT_CALCULATED", state());
        createAction = () -> { remote.set(plan(oldPlan + 1, PlanStatus.PROPOSED)); return remote.get(); };
        planning.planOrder(order);
        assertEquals(2, creates.get());
    }

    @Test void activePreviousGoPlanNeverAuthorizesNewPost() {
        reject(); as(Role.PLANNER);
        remote.set(plan(oldPlan, PlanStatus.ACCEPTED));
        assertThrows(GoConflictException.class, () -> planning.planOrder(order));
        assertEquals(0, creates.get());
    }

    @Test void invalidRejectionConfirmationCannotUnlockCalculation() {
        rejectAction = () -> new PlanStatusResponse(oldPlan + 1, order, PlanStatus.REJECTED, null);
        assertThrows(GoServiceException.class, this::reject);
        assertEquals("LINKED", state());
    }

    @Test void concurrentCalculationAndRepeatedRefusalCannotResetClaim() throws Exception {
        reject();
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1);
        createAction = () -> {
            entered.countDown(); assertTrue(release.await(10, TimeUnit.SECONDS));
            remote.set(plan(oldPlan + 1, PlanStatus.PROPOSED)); return remote.get();
        };
        try (var pool = Executors.newSingleThreadExecutor()) {
            var first = pool.submit(() -> {
                as(Role.PLANNER);
                try { return planning.planOrder(order); }
                finally { SecurityContextHolder.clearContext(); }
            });
            try {
                assertTrue(entered.await(10, TimeUnit.SECONDS));
                as(Role.CLIENT); reject();
                assertEquals("CALCULATING", state());
                as(Role.PLANNER);
                assertThrows(ResponseStatusException.class, () -> planning.planOrder(order));
            } finally { release.countDown(); }
            assertEquals(oldPlan + 1, first.get(15, TimeUnit.SECONDS).planId());
        }
        assertEquals(1, creates.get());
        assertEquals(snapshot, snapshot());
    }

    @Test void changedCatalogueDoesNotChangeRecalculationRequest() {
        reject(); as(Role.PLANNER);
        long source = ((Number) snapshot.get(0).get("source_operation_id")).longValue();
        Long seconds = jdbc.queryForObject("SELECT time_per_unit_seconds FROM product_operation WHERE id=?", Long.class, source);
        try {
            jdbc.update("UPDATE product_operation SET time_per_unit_seconds=? WHERE id=?", seconds + 100, source);
            planning.planOrder(order); // Fake Go compares all items/operations to the original frozen request.
            assertEquals(snapshot, snapshot());
        } finally { jdbc.update("UPDATE product_operation SET time_per_unit_seconds=? WHERE id=?", seconds, source); }
    }

    private void reject() { planning.respondToDate(order, new DateResponseRequest(oldPlan, false, "Other date needed")); }
    private String state() { return jdbc.queryForObject("SELECT calculation_state FROM production_order WHERE id=?", String.class, order); }
    private List<Map<String, Object>> snapshot() {
        return jdbc.queryForList("SELECT o.* FROM order_item_operation o JOIN production_order_item i ON i.id=o.order_item_id "
                + "WHERE i.order_id=? ORDER BY o.id", order);
    }
    private ProductionPlanResponse plan(int id, PlanStatus status) {
        return new ProductionPlanResponse(id, order, null, OffsetDateTime.parse("2099-01-02T12:00:00Z"),
                LocalDate.of(2099, 1, 10), true, status, List.of());
    }
    private void as(Role role) {
        var actor = new AppPrincipal(role == Role.CLIENT ? client : 1L, "Recalc user", "recalc", "unused", role, true);
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(actor, null, actor.getAuthorities()));
    }
}
