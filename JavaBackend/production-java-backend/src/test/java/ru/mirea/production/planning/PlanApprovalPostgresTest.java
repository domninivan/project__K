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
import ru.mirea.production.planning.client.GoPlanningClient;
import ru.mirea.production.planning.dto.enums.PlanStatus;
import ru.mirea.production.planning.dto.response.*;
import ru.mirea.production.planning.exception.*;
import ru.mirea.production.planning.service.PlanningServiceImpl;
import ru.mirea.production.security.AppPrincipal;
import ru.mirea.production.user.entity.Role;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@EnabledIfEnvironmentVariable(named = "JAVA_MIGRATION_TEST_URL", matches = ".+")
class PlanApprovalPostgresTest {
    @Autowired DataSource dataSource;
    @Autowired PlanningServiceImpl planning;
    JdbcTemplate jdbc;
    Object original;
    int orderId;
    int planId;
    AtomicInteger posts;
    AtomicInteger reads;
    AtomicReference<PlanStatus> remote;
    static final OffsetDateTime FINISH = OffsetDateTime.parse("2099-01-01T22:30:00Z");

    @DynamicPropertySource static void properties(DynamicPropertyRegistry r) {
        r.add("db.url", () -> System.getenv("JAVA_MIGRATION_TEST_URL"));
        r.add("db.username", () -> System.getenv().getOrDefault("JAVA_MIGRATION_TEST_USER", "postgres"));
        r.add("db.password", () -> System.getenv().getOrDefault("JAVA_MIGRATION_TEST_PASSWORD", ""));
        r.add("JWT_SECRET_BASE64", () -> Base64.getEncoder().encodeToString(new byte[32]));
    }

    @BeforeEach void setup() {
        jdbc = new JdbcTemplate(dataSource);
        original = ReflectionTestUtils.getField(planning, "goPlanningClient");
        orderId = jdbc.queryForObject("INSERT INTO production_order(due_date, comment) VALUES "
                + "('2099-01-01', 'Approval test') RETURNING id", Integer.class);
        planId = 3000000 + orderId;
        jdbc.update("UPDATE production_order SET calculation_state='LINKED', go_plan_id=?, go_plan_status='PROPOSED', "
                + "planned_finish_at=?, proposal_plan_id=?, proposed_date='2099-01-02', proposal_status='ACCEPTED', "
                + "proposed_at=now(), responded_at=now(), agreed_date='2099-01-02' WHERE id=?",
                planId, FINISH, planId, orderId);
        posts = new AtomicInteger();
        reads = new AtomicInteger();
        remote = new AtomicReference<>(PlanStatus.PROPOSED);
        asPlanner();
        fake(() -> accept(), null);
    }

    @AfterEach void cleanup() {
        ReflectionTestUtils.setField(planning, "goPlanningClient", original);
        SecurityContextHolder.clearContext();
    }

    @Test void acceptsAndRepeatedCommandDoesNotPostAgain() {
        assertEquals(PlanStatus.ACCEPTED, planning.acceptPlan(planId).status());
        assertPlanned();
        assertEquals(PlanStatus.ACCEPTED, planning.acceptPlan(planId).status());
        assertEquals(1, posts.get());
        assertPlanned();
    }

    @Test void noConsentOrConsentForAnotherPlanNeverCallsGo() {
        jdbc.update("UPDATE production_order SET proposal_status='PENDING', responded_at=NULL, agreed_date=NULL WHERE id=?", orderId);
        conflict();
        jdbc.update("UPDATE production_order SET proposal_status='ACCEPTED', responded_at=now(), "
                + "agreed_date=proposed_date, proposal_plan_id=? WHERE id=?", planId + 1, orderId);
        conflict();
        assertEquals(0, posts.get());
        assertEquals(0, reads.get());
        assertEquals("NEW", state("status"));
    }

    @Test void rejectedConsentAndCancelledOrderCannotBeApproved() {
        jdbc.update("UPDATE production_order SET proposal_status='REJECTED' WHERE id=?", orderId);
        conflict();
        jdbc.update("UPDATE production_order SET proposal_status='ACCEPTED', status='CANCELLED' WHERE id=?", orderId);
        conflict();
        assertEquals(0, posts.get());
    }

    @Test void otherGoPlanOrChangedFinishDateBlocksApproval() {
        fake(() -> accept(), () -> new ProductionPlanResponse(planId + 1, orderId, null, FINISH,
                LocalDate.of(2099, 1, 1), true, remote.get(), List.of()));
        assertThrows(GoConflictException.class, () -> planning.acceptPlan(planId));
        fake(() -> accept(), () -> new ProductionPlanResponse(planId, orderId, null, FINISH.plusDays(1),
                LocalDate.of(2099, 1, 1), true, remote.get(), List.of()));
        assertThrows(GoConflictException.class, () -> planning.acceptPlan(planId));
        assertEquals(0, posts.get());
        assertEquals("NEW", state("status"));
    }

    @Test void remotelyRejectedPlanIsNotApproved() {
        remote.set(PlanStatus.REJECTED);
        assertThrows(GoConflictException.class, () -> planning.acceptPlan(planId));
        assertEquals("REJECTED", state("go_plan_status"));
        assertEquals("NEW", state("status"));
        assertEquals(0, posts.get());
    }

    @Test void readOutageNeverSendsApproval() {
        fake(() -> accept(), () -> { throw new ResourceAccessException("Go unavailable"); });
        assertThrows(GoServiceUnavailableException.class, () -> planning.acceptPlan(planId));
        assertEquals(0, posts.get());
        assertEquals("NEW", state("status"));
    }

    @Test void invalidPostResponseCannotMarkOrderPlanned() {
        fake(() -> new PlanStatusResponse(planId + 1, orderId, PlanStatus.ACCEPTED, OffsetDateTime.now()), null);
        assertThrows(GoServiceException.class, () -> planning.acceptPlan(planId));
        assertEquals("NEW", state("status"));
        assertEquals("PROPOSED", state("go_plan_status"));
    }

    @Test void lostResponseIsRecoveredByReadingGo() {
        fake(() -> { accept(); throw new ResourceAccessException("Lost reply after commit"); }, null);
        assertEquals(PlanStatus.ACCEPTED, planning.acceptPlan(planId).status());
        assertPlanned();
        assertEquals(1, posts.get());
    }

    @Test void acceptedGoPlanCompletesPreviouslyInterruptedJavaUpdate() {
        remote.set(PlanStatus.ACCEPTED);
        assertEquals(PlanStatus.ACCEPTED, planning.acceptPlan(planId).status());
        assertPlanned();
        assertEquals(0, posts.get());
    }

    @Test void outageDoesNotMarkOrderAsPlannedAndAllowsRetry() {
        fake(() -> { throw new ResourceAccessException("Not delivered"); }, null);
        assertThrows(GoServiceUnavailableException.class, () -> planning.acceptPlan(planId));
        assertEquals("NEW", state("status"));
        assertEquals("PROPOSED", state("go_plan_status"));
        fake(() -> accept(), null);
        planning.acceptPlan(planId);
        assertPlanned();
    }

    @Test void concurrentApprovalReconcilesGoConflict() throws Exception {
        var barrier = new CyclicBarrier(2);
        AtomicInteger synchronizedReads = new AtomicInteger();
        fake(() -> accept(), () -> {
            var snapshot = plan();
            if (synchronizedReads.incrementAndGet() <= 2) barrier.await(10, TimeUnit.SECONDS);
            return snapshot;
        });
        try (var pool = Executors.newFixedThreadPool(2)) {
            Callable<PlanStatusResponse> command = () -> {
                asPlanner();
                try { return planning.acceptPlan(planId); }
                finally { SecurityContextHolder.clearContext(); }
            };
            var first = pool.submit(command);
            var second = pool.submit(command);
            assertEquals(PlanStatus.ACCEPTED, first.get(15, TimeUnit.SECONDS).status());
            assertEquals(PlanStatus.ACCEPTED, second.get(15, TimeUnit.SECONDS).status());
        }
        assertEquals(2, posts.get());
        assertPlanned();
    }

    private PlanStatusResponse accept() {
        if (!remote.compareAndSet(PlanStatus.PROPOSED, PlanStatus.ACCEPTED)) {
            throw HttpClientErrorException.create(HttpStatus.CONFLICT, "Already accepted", null, null, null);
        }
        return new PlanStatusResponse(planId, orderId, PlanStatus.ACCEPTED, OffsetDateTime.now());
    }
    private ProductionPlanResponse plan() {
        return new ProductionPlanResponse(planId, orderId, null, FINISH, LocalDate.of(2099, 1, 1),
                true, remote.get(), List.of());
    }
    private void fake(Callable<PlanStatusResponse> accept, Callable<ProductionPlanResponse> read) {
        var fake = (GoPlanningClient) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{GoPlanningClient.class}, (proxy, method, args) -> {
                    assertFalse(TransactionSynchronizationManager.isActualTransactionActive(), "HTTP inside a DB transaction");
                    return switch (method.getName()) {
                        case "getOrderPlan" -> { reads.incrementAndGet(); yield read == null ? plan() : read.call(); }
                        case "acceptPlan" -> { posts.incrementAndGet(); yield accept.call(); }
                        default -> throw new AssertionError("Unexpected Go method: " + method);
                    };
                });
        ReflectionTestUtils.setField(planning, "goPlanningClient", fake);
    }
    private void conflict() {
        var error = assertThrows(ResponseStatusException.class, () -> planning.acceptPlan(planId));
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
    }
    private String state(String column) {
        return jdbc.queryForObject("SELECT " + column + " FROM production_order WHERE id=?", String.class, orderId);
    }
    private void assertPlanned() {
        assertEquals("PLANNED", state("status"));
        assertEquals("ACCEPTED", state("go_plan_status"));
        assertEquals("ACCEPTED", state("proposal_status"));
        assertEquals(LocalDate.of(2099, 1, 2), jdbc.queryForObject(
                "SELECT agreed_date FROM production_order WHERE id=?", LocalDate.class, orderId));
    }
    private void asPlanner() {
        var actor = new AppPrincipal(1L, "Planner", "planner", "unused", Role.PLANNER, true);
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(actor, null, actor.getAuthorities()));
    }
}
