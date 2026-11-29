package ru.mirea.production.planning;

import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.sql.DataSource;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.*;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.*;
import org.springframework.web.server.ResponseStatusException;
import ru.mirea.production.planning.client.GoPlanningClient;
import ru.mirea.production.planning.dto.enums.PlanStatus;
import ru.mirea.production.planning.dto.response.ProductionPlanResponse;
import ru.mirea.production.planning.service.*;
import ru.mirea.production.planning.exception.*;
import ru.mirea.production.security.AppPrincipal;
import ru.mirea.production.user.entity.Role;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@EnabledIfEnvironmentVariable(named = "JAVA_MIGRATION_TEST_URL", matches = ".+")
class OrderPlanLinkPostgresTest {
    @Autowired DataSource dataSource;
    @Autowired PlanningServiceImpl planning;
    @Autowired OrderPlanLinkService links;
    @Autowired OrderRouteService routes;
    @Autowired SessionFactory sessions;
    @Autowired PlatformTransactionManager transactions;
    JdbcTemplate jdbc;
    Object original;
    AtomicInteger posts;
    AtomicReference<ProductionPlanResponse> remote;

    @DynamicPropertySource static void properties(DynamicPropertyRegistry r) {
        r.add("db.url", () -> System.getenv("JAVA_MIGRATION_TEST_URL"));
        r.add("db.username", () -> System.getenv().getOrDefault("JAVA_MIGRATION_TEST_USER", "postgres"));
        r.add("db.password", () -> System.getenv().getOrDefault("JAVA_MIGRATION_TEST_PASSWORD", ""));
        r.add("JWT_SECRET_BASE64", () -> Base64.getEncoder().encodeToString(new byte[32]));
    }
    @BeforeEach void setup() {
        jdbc = new JdbcTemplate(dataSource);
        original = ReflectionTestUtils.getField(planning, "goPlanningClient");
        posts = new AtomicInteger(); remote = new AtomicReference<>(); asPlanner();
    }
    @AfterEach void cleanup() {
        ReflectionTestUtils.setField(planning, "goPlanningClient", original);
        SecurityContextHolder.clearContext();
    }

    @Test void storesLinkAndBlocksSecondPost() {
        int order = order();
        fake(() -> { remote.set(plan(order)); return remote.get(); });
        var result = planning.planOrder(order);
        assertEquals(result.planId(), jdbc.queryForObject(
                "SELECT go_plan_id FROM production_order WHERE id=?", Integer.class, order));
        assertThrows(ResponseStatusException.class, () -> planning.planOrder(order));
        assertEquals(1, posts.get());
        assertEquals("LINKED", jdbc.queryForObject(
                "SELECT calculation_state FROM production_order WHERE id=?", String.class, order));
    }

    @Test void planAlreadyLinkedToAnotherOrderReturnsConflictWithoutChangingEitherOrder() {
        int existingOrder = order();
        int requestedOrder = order();
        var existing = plan(existingOrder);
        links.link(existingOrder, existing);
        remote.set(new ProductionPlanResponse(existing.planId(), requestedOrder, null,
                existing.plannedFinishAt(), existing.dueDate(), existing.onTime(), existing.status(), List.of()));
        fake(() -> { fail("Reading must not create a plan"); return null; });
        var error = assertThrows(ResponseStatusException.class, () -> planning.getOrderPlan(requestedOrder));
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        assertEquals(existing.planId(), jdbc.queryForObject("SELECT go_plan_id FROM production_order WHERE id=?", Integer.class, existingOrder));
        assertNull(jdbc.queryForObject("SELECT go_plan_id FROM production_order WHERE id=?", Integer.class, requestedOrder));
        assertEquals(0, posts.get());
    }

    @Test void adoptsPreexistingGoPlanWithoutPost() {
        int order = order(); remote.set(plan(order));
        fake(() -> { fail("Existing Go plan must not be recreated"); return null; });
        assertEquals(remote.get(), planning.planOrder(order));
        assertEquals(0, posts.get());
    }

    @Test void plannedOrderWithExistingSnapshotCannotStartAnotherCalculation() {
        int order = order();
        routes.preparePlan(order);
        jdbc.update("UPDATE production_order SET status='PLANNED' WHERE id=?", order);
        fake(() -> { fail("A planned order must never trigger a new POST"); return null; });
        var failure = assertThrows(ResponseStatusException.class, () -> planning.planOrder(order));
        assertEquals(HttpStatus.CONFLICT, failure.getStatusCode());
        assertEquals(0, posts.get());
        assertEquals("NOT_CALCULATED", jdbc.queryForObject(
                "SELECT calculation_state FROM production_order WHERE id=?", String.class, order));
    }

    @Test void recoversCommittedPlanAfterLostResponse() {
        int order = order();
        fake(() -> { remote.set(plan(order)); throw new ResourceAccessException("Lost response"); });
        var recovered = planning.planOrder(order);
        assertEquals(remote.get(), recovered);
        assertEquals(1, posts.get());
    }

    @Test void unknown404NeverAuthorizesAnotherPostAndLaterGetReconciles() {
        int order = order();
        fake(() -> { throw new ResourceAccessException("Still running remotely"); });
        assertThrows(GoServiceUnavailableException.class, () -> planning.planOrder(order));
        assertEquals("UNKNOWN", jdbc.queryForObject(
                "SELECT calculation_state FROM production_order WHERE id=?", String.class, order));
        assertThrows(ResponseStatusException.class, () -> planning.planOrder(order));
        assertEquals(1, posts.get());
        remote.set(plan(order));
        assertEquals(remote.get(), planning.planOrder(order));
        assertEquals(1, posts.get());
    }

    @Test void definiteRejectionAllowsRetry() {
        int order = order();
        fake(() -> { throw HttpClientErrorException.create(HttpStatus.BAD_REQUEST, "Rejected", null, null, null); });
        assertThrows(GoBadRequestException.class, () -> planning.planOrder(order));
        assertEquals("NOT_CALCULATED", jdbc.queryForObject(
                "SELECT calculation_state FROM production_order WHERE id=?", String.class, order));
        fake(() -> { remote.set(plan(order)); return remote.get(); });
        assertNotNull(planning.planOrder(order).planId());
        assertEquals(2, posts.get());
    }

    @Test void proxyTimeoutAndInvalidIdentityStayBlocked() {
        int timedOut = order();
        fake(() -> { throw HttpClientErrorException.create(HttpStatus.REQUEST_TIMEOUT, "Proxy timeout", null, null, null); });
        assertThrows(GoServiceException.class, () -> planning.planOrder(timedOut));
        assertEquals("UNKNOWN", jdbc.queryForObject(
                "SELECT calculation_state FROM production_order WHERE id=?", String.class, timedOut));
        int invalid = order();
        fake(() -> plan(invalid + 99999));
        assertThrows(IllegalStateException.class, () -> planning.planOrder(invalid));
        assertEquals("UNKNOWN", jdbc.queryForObject(
                "SELECT calculation_state FROM production_order WHERE id=?", String.class, invalid));
        assertNull(jdbc.queryForObject("SELECT go_plan_id FROM production_order WHERE id=?", Integer.class, invalid));
    }

    @Test void concurrentRequestsSendOnlyOnePost() throws Exception {
        int order = order();
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1);
        fake(() -> {
            entered.countDown();
            assertTrue(release.await(10, TimeUnit.SECONDS));
            remote.set(plan(order)); return remote.get();
        });
        try (var executor = Executors.newSingleThreadExecutor()) {
            var first = executor.submit(() -> {
                asPlanner();
                try { return planning.planOrder(order); }
                finally { SecurityContextHolder.clearContext(); }
            });
            try {
                assertTrue(entered.await(10, TimeUnit.SECONDS));
                assertThrows(ResponseStatusException.class, () -> planning.planOrder(order));
                assertEquals(1, posts.get());
            } finally { release.countDown(); }
            assertNotNull(first.get(10, TimeUnit.SECONDS));
        }
    }

    @Test void restartedCalculatingAttemptCanOnlyBeRecoveredByReadingGo() {
        int order = order(); assertTrue(links.begin(order));
        fake(() -> { fail("Never repeat an interrupted POST automatically"); return null; });
        assertThrows(ResponseStatusException.class, () -> planning.planOrder(order));
        remote.set(plan(order));
        assertNotNull(planning.getOrderPlan(order));
        assertEquals(0, posts.get());
    }

    @Test void unrelatedOrderUpdateCannotOverwriteConcurrentCalculationClaim() throws Exception {
        int id = order();
        try (var executor = Executors.newSingleThreadExecutor()) {
            new TransactionTemplate(transactions).executeWithoutResult(ignored -> {
                var stale = sessions.getCurrentSession().find(
                        ru.mirea.production.order.entity.ProductionOrder.class, id);
                try {
                    assertTrue(executor.submit(() -> {
                        asPlanner();
                        try { return links.begin(id); }
                        finally { SecurityContextHolder.clearContext(); }
                    }).get(10, TimeUnit.SECONDS));
                } catch (Exception failure) { throw new AssertionError(failure); }
                stale.setComment("Unrelated update after another transaction claimed calculation");
            });
        }
        assertEquals("CALCULATING", jdbc.queryForObject(
                "SELECT calculation_state FROM production_order WHERE id=?", String.class, id));
    }

    private void fake(Callable<ProductionPlanResponse> create) {
        GoPlanningClient fake = (GoPlanningClient) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{GoPlanningClient.class}, (proxy, method, args) -> {
                    assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
                    if (method.getName().equals("getOrderPlan")) {
                        if (remote.get() == null) throw HttpClientErrorException.create(
                                HttpStatus.NOT_FOUND, "Missing", null, null, null);
                        return remote.get();
                    }
                    posts.incrementAndGet(); return create.call();
                });
        ReflectionTestUtils.setField(planning, "goPlanningClient", fake);
    }
    private ProductionPlanResponse plan(int order) {
        return new ProductionPlanResponse(1000000 + order, order, null,
                java.time.OffsetDateTime.parse("2099-01-01T12:00:00+03:00"),
                java.time.LocalDate.of(2099, 1, 1), true, PlanStatus.PROPOSED, List.of());
    }
    private int order() {
        int product = jdbc.queryForObject("SELECT min(id) FROM product", Integer.class);
        int id = jdbc.queryForObject("INSERT INTO production_order(due_date, comment) VALUES "
                + "('2099-01-01', 'Plan link test') RETURNING id", Integer.class);
        jdbc.update("INSERT INTO production_order_item(order_id, product_id, quantity) VALUES (?, ?, 1)", id, product);
        return id;
    }
    private void asPlanner() {
        var user = new AppPrincipal(1L, "Planner", "planner", "unused", Role.PLANNER, true);
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(user, null, user.getAuthorities()));
    }
}
