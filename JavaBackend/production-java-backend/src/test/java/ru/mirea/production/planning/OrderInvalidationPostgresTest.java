package ru.mirea.production.planning;

import java.lang.reflect.Proxy;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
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
import org.springframework.web.client.*;
import org.springframework.web.server.ResponseStatusException;
import ru.mirea.production.security.AppPrincipal;
import ru.mirea.production.user.entity.Role;
import ru.mirea.production.order.dto.*;
import ru.mirea.production.order.mapper.ProductionOrderMapper;
import ru.mirea.production.planning.client.GoPlanningClient;
import ru.mirea.production.planning.dto.enums.PlanStatus;
import ru.mirea.production.planning.dto.request.*;
import ru.mirea.production.planning.dto.response.*;
import ru.mirea.production.planning.exception.*;
import ru.mirea.production.planning.service.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named="JAVA_MIGRATION_TEST_URL",matches=".+")
class OrderInvalidationPostgresTest {
    @Autowired DataSource dataSource;
    @Autowired org.springframework.test.web.servlet.MockMvc mvc;
    @Autowired ru.mirea.production.security.TokenService tokens;
    @Autowired ru.mirea.production.notification.NotificationService notifications;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactionManager;
    @Autowired PlanningServiceImpl planning;
    @Autowired OrderPlanLinkService links;
    @Autowired OrderRouteService routes;
    @Autowired ProductionOrderMapper mapper;
    JdbcTemplate jdbc;
    Object original;
    int order,oldPlan;
    long manager;
    PlanObservation observation;
    PlanningRequest snapshot;
    List<Map<String,Object>> rows;
    GoRecalculateRequest firstCommand;
    AtomicInteger posts;
    boolean loseResponse,reject,wrongResult;
    java.util.concurrent.CyclicBarrier parallel;
    static final OffsetDateTime FINISH=OffsetDateTime.parse("2099-01-03T12:00:00Z");
    static final OffsetDateTime CHANGED=OffsetDateTime.parse("2026-12-13T10:00:00Z");
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r) {
        r.add("db.url",()->System.getenv("JAVA_MIGRATION_TEST_URL"));
        r.add("db.username",()->System.getenv().getOrDefault("JAVA_MIGRATION_TEST_USER","postgres"));
        r.add("db.password",()->System.getenv().getOrDefault("JAVA_MIGRATION_TEST_PASSWORD",""));
        r.add("JWT_SECRET_BASE64",()->Base64.getEncoder().encodeToString(new byte[32]));
    }
    @BeforeEach void setup() {
        jdbc=new JdbcTemplate(dataSource);
        manager=jdbc.queryForObject("INSERT INTO app_user(full_name,username,password_hash,role) VALUES ('Manager',?,'test-only','MANAGER') RETURNING id",Long.class,"invalidation-"+UUID.randomUUID());
        order=jdbc.queryForObject("INSERT INTO production_order(due_date,manager_id) VALUES ('2099-01-20',?) RETURNING id",Integer.class,manager);
        int product=jdbc.queryForObject("INSERT INTO product(article,title) VALUES ('TEST-'||gen_random_uuid(),?) RETURNING id",Integer.class,"Invalidation "+UUID.randomUUID());
        jdbc.update("INSERT INTO product_operation(product_id,sequence_number,operation_type,time_per_unit_seconds) VALUES (?,1,'CUTTING',45)",product);
        jdbc.update("INSERT INTO production_order_item(order_id,product_id,quantity) VALUES (?,?,2)",order,product);
        as(Role.PLANNER,1);
        snapshot=routes.preparePlan(order);rows=snapshotRows();oldPlan=6000000+order*10;
        jdbc.update("UPDATE production_order SET status='PLANNED',calculation_state='LINKED',go_plan_id=?,go_plan_status='ACCEPTED',planned_finish_at=?,proposal_plan_id=?,proposal_status='ACCEPTED',proposed_date='2099-01-03',agreed_date='2099-01-03',proposed_at=now(),responded_at=now() WHERE id=?",oldPlan,FINISH,oldPlan,order);
        observation=observe(oldPlan,PlanStatus.INVALIDATED,null);
        posts=new AtomicInteger();original=ReflectionTestUtils.getField(planning,"goPlanningClient");
        var fake=(GoPlanningClient) Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{GoPlanningClient.class},(p,m,a)->{
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive(),"HTTP must be outside Java transactions");
            return switch(m.getName()) {
                case "getPlanObservation" -> observation;
                case "getPlanChanges" -> List.of(new PlanChangeResponse("test-change",observation.planId(),order,"calendar-command","WORK_SCHEDULE_CHANGED",PlanStatus.ACCEPTED,PlanStatus.INVALIDATED,1,CHANGED));
                case "recalculatePlan" -> {
                    var command=(GoRecalculateRequest)a[1];posts.incrementAndGet();
                    if(firstCommand==null) firstCommand=command;
                    else assertEquals(firstCommand,command,"Retry must use the exact persisted request");
                    assertEquals(snapshot.items(),command.planningRequest().items());
                    if(loseResponse) throw new ResourceAccessException("Lost response");
                    if(reject) throw HttpClientErrorException.create(HttpStatus.CONFLICT,"No capacity",null,null,null);
                    if(parallel!=null) parallel.await(10,java.util.concurrent.TimeUnit.SECONDS);
                    yield result(wrongResult?order+1:order);
                }
                default -> throw new AssertionError("Unexpected Go method "+m.getName());
            };
        });
        ReflectionTestUtils.setField(planning,"goPlanningClient",fake);
    }
    @AfterEach void cleanup() {
        ReflectionTestUtils.setField(planning,"goPlanningClient",original);
        SecurityContextHolder.clearContext();
        assertEquals(rows,snapshotRows(),"Invalidation/recalculation must preserve the route snapshot");
    }
    @Test void invalidationClearsAgreementAndStaleObservationCannotRestoreIt() {
        links.observeStatus(new PlanStatusResponse(oldPlan,order,PlanStatus.INVALIDATED,null));
        var state=planning.synchronizeOrder(order);
        assertEquals("READY_FOR_PLANNING",state.getStatus().name());
        assertEquals("NOT_CALCULATED",state.getCalculationState().name());
        assertEquals("NONE",state.getProposalStatus().name());assertNull(state.getAgreedDate());
        assertEquals(FINISH.toInstant(),state.getPreviousPlannedFinishAt().toInstant());
        assertEquals(CHANGED.toInstant(),state.getInvalidatedAt().toInstant());
        assertEquals("WORK_SCHEDULE_CHANGED",state.getInvalidationReason());
        assertTrue(mapper.toResponse(state).canRecalculate());assertFalse(mapper.toResponse(state).canCalculate());
        observation=observe(oldPlan,PlanStatus.ACCEPTED,null);
        assertEquals(PlanStatus.INVALIDATED,planning.synchronizeOrder(order).getPlanStatus());
        links.observeStatus(new PlanStatusResponse(oldPlan,order,PlanStatus.ACCEPTED,null));
        assertEquals("INVALIDATED",column("go_plan_status"));
    }
    @Test void staleAgreementCannotBeProposedAnsweredOrApprovedAndOwnersAreIsolated() {
        assertThrows(ResponseStatusException.class,()->planning.acceptPlan(oldPlan));
        assertEquals(0,posts.get());assertEquals("NONE",column("proposal_status"));
        assertThrows(ResponseStatusException.class,()->planning.proposeDate(order,new DateProposalRequest(oldPlan,"")));
        as(Role.MANAGER,manager);
        assertFalse(mapper.toResponse(planning.synchronizeOrder(order)).canRecalculate());
        assertThrows(ResponseStatusException.class,()->planning.respondToDate(order,new DateResponseRequest(oldPlan,true,"")));
        assertThrows(org.springframework.security.access.AccessDeniedException.class,()->planning.recalculateOrder(order,command()));
        as(Role.MANAGER,manager+1000000);
        assertThrows(ru.mirea.production.order.exception.OrderNotFoundException.class,()->planning.synchronizeOrder(order));
    }
    @Test void lostResponseUsesFrozenCommandAndCannotStartAnotherCalculation() {
        var command=command();loseResponse=true;
        assertThrows(GoServiceUnavailableException.class,()->planning.recalculateOrder(order,command));
        assertEquals("UNKNOWN",column("calculation_state"));
        planning.synchronizeOrder(order);assertEquals("UNKNOWN",column("calculation_state"));
        assertThrows(ResponseStatusException.class,()->planning.recalculateOrder(order,command()));
        jdbc.update("UPDATE product_operation SET time_per_unit_seconds=time_per_unit_seconds+60 WHERE product_id IN (SELECT product_id FROM production_order_item WHERE order_id=?)",order);
        loseResponse=false;
        assertEquals(oldPlan+1,planning.recalculateOrder(order,command).planId());
        assertEquals(2,posts.get());assertEquals("LINKED",column("calculation_state"));
        assertEquals("NONE",column("proposal_status"));
        observation=observe(oldPlan+1,PlanStatus.PROPOSED,oldPlan);
        planning.proposeDate(order,new DateProposalRequest(oldPlan+1,"New date"));
        planning.recalculateOrder(order,command);
        assertEquals("PENDING",column("proposal_status"),"Idempotent retry must preserve the new proposal");
        assertEquals(3,posts.get());
    }
    @Test void getReconcilesCommittedReplacementWithoutDuplicatePostAndIgnoresDelayedObservation() {
        loseResponse=true;var command=command();
        assertThrows(GoServiceUnavailableException.class,()->planning.recalculateOrder(order,command));
        observation=observe(oldPlan+1,PlanStatus.PROPOSED,oldPlan);
        assertEquals(oldPlan+1,planning.synchronizeOrder(order).getPlanId());
        assertEquals("LINKED",column("calculation_state"));assertEquals(1,posts.get());
        links.observePlan(order,oldPlan,observe(oldPlan,PlanStatus.INVALIDATED,null),List.of());
        assertEquals(Integer.toString(oldPlan+1),column("go_plan_id"));
    }
    @Test void goConflictOrForeignReplacementNeverLinksNewPlan() {
        reject=true;
        assertThrows(GoConflictException.class,()->planning.recalculateOrder(order,command()));
        assertEquals("NOT_CALCULATED",column("calculation_state"));
        assertEquals("INVALIDATED",column("go_plan_status"));
        firstCommand=null;reject=false;wrongResult=true;
        assertThrows(IllegalStateException.class,()->planning.recalculateOrder(order,command()));
        assertEquals("UNKNOWN",column("calculation_state"));
        assertEquals(Integer.toString(oldPlan),column("go_plan_id"));
    }
    @Test void definitiveRetryFailureUnlocksAnotherCommandWithoutLosingInvalidation() {
        var command=command();loseResponse=true;
        assertThrows(GoServiceUnavailableException.class,()->planning.recalculateOrder(order,command));
        loseResponse=false;reject=true;
        assertThrows(GoConflictException.class,()->planning.recalculateOrder(order,command));
        assertEquals("NOT_CALCULATED",column("calculation_state"));
        reject=false;firstCommand=null;
        assertEquals(oldPlan+1,planning.recalculateOrder(order,command()).planId());
    }
    @Test void repeatingOldCommandAfterSecondInvalidationDoesNotClaimNewCalculation() {
        var command=command();planning.recalculateOrder(order,command);
        observation=observe(oldPlan+1,PlanStatus.INVALIDATED,oldPlan);
        planning.synchronizeOrder(order);
        assertEquals("NOT_CALCULATED",column("calculation_state"));
        planning.recalculateOrder(order,command);
        assertEquals("NOT_CALCULATED",column("calculation_state"));
        assertEquals("INVALIDATED",column("go_plan_status"));
    }

    @Test void simultaneousIdenticalCommandsReusePersistedBodyAndSameReplacement() throws Exception {
        parallel=new java.util.concurrent.CyclicBarrier(2);
        var command=command();
        try(var executor=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<Integer> call=()->{
                as(Role.PLANNER,1);
                try { return planning.recalculateOrder(order,command).planId(); }
                finally { SecurityContextHolder.clearContext(); }
            };
            var first=executor.submit(call);var second=executor.submit(call);
            assertEquals(oldPlan+1,first.get(20,java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(oldPlan+1,second.get(20,java.util.concurrent.TimeUnit.SECONDS));
        }
        assertEquals(2,posts.get());assertEquals("LINKED",column("calculation_state"));
        assertEquals(Integer.toString(oldPlan+1),column("go_plan_id"));
    }

    @Test void notificationsAreUniqueOwnedAndReadIdempotently() {
        planning.synchronizeOrder(order);planning.synchronizeOrder(order);
        var command=command();planning.recalculateOrder(order,command);
        observation=observe(oldPlan+1,PlanStatus.PROPOSED,oldPlan);
        planning.recalculateOrder(order,command);
        as(Role.MANAGER,manager);
        assertEquals(2,notifications.unreadCount());
        var all=notifications.list(false,100,0);
        assertEquals(Set.of("PLAN_INVALIDATED","ORDER_DATE_CHANGED"),all.stream().map(n->n.type()).collect(java.util.stream.Collectors.toSet()));
        var changed=all.stream().filter(n->n.type().equals("ORDER_DATE_CHANGED")).findFirst().orElseThrow();
        assertEquals(LocalDate.of(2099,1,3),changed.oldDate());assertEquals(LocalDate.of(2099,1,5),changed.newDate());
        notifications.read(changed.id());var readAt=notifications.list(false,100,0).get(0).readAt();
        notifications.read(changed.id());assertEquals(readAt,notifications.list(false,100,0).get(0).readAt());
        assertEquals(1,notifications.unreadCount());assertEquals(1,notifications.list(true,100,0).size());
        as(Role.MANAGER,manager+1000000);assertEquals(0,notifications.unreadCount());assertTrue(notifications.list(false,100,0).isEmpty());
        assertEquals(HttpStatus.NOT_FOUND,assertThrows(ResponseStatusException.class,()->notifications.read(changed.id())).getStatusCode());
        as(Role.PLANNER,1);assertThrows(org.springframework.security.access.AccessDeniedException.class,()->notifications.list(false,100,0));
    }
    @Test void notificationRollsBackTogetherWithOrder() {
        new org.springframework.transaction.support.TransactionTemplate(transactionManager).executeWithoutResult(tx->{
            links.observeStatus(new PlanStatusResponse(oldPlan,order,PlanStatus.INVALIDATED,null));
            assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM manager_notification WHERE order_id=?",Integer.class,order));
            tx.setRollbackOnly();
        });
        assertEquals("ACCEPTED",column("go_plan_status"));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM manager_notification WHERE order_id=?",Integer.class,order));
    }

    @Test void notificationHttpApiEnforcesRolesAndMarksOnlyOwnMessages() throws Exception {
        planning.synchronizeOrder(order);
        var actor=new AppPrincipal(manager,"Manager","manager","unused",Role.MANAGER,true);
        String token="Bearer "+tokens.issue(actor).accessToken();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/notifications").header("Authorization",token))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$[0].orderId").value(order));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/notifications/unread-count").header("Authorization",token))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.count").value(1));
        long id=jdbc.queryForObject("SELECT id FROM manager_notification WHERE order_id=?",Long.class,order);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/notifications/"+id+"/read").header("Authorization",token))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNoContent());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/notifications?limit=101").header("Authorization",token))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isBadRequest());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/notifications"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isUnauthorized());
        long planner=jdbc.queryForObject("INSERT INTO app_user(full_name,username,password_hash,role) VALUES ('Planner',?,'test-only','PLANNER') RETURNING id",Long.class,"notify-role-"+UUID.randomUUID());
        String plannerToken="Bearer "+tokens.issue(new AppPrincipal(planner,"Planner","planner","unused",Role.PLANNER,true)).accessToken();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/notifications").header("Authorization",plannerToken))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());
    }
    @Test void unchangedForecastDateDoesNotCreateDateChangeNotification() {
        var state=planning.synchronizeOrder(order);
        new org.springframework.transaction.support.TransactionTemplate(transactionManager).executeWithoutResult(tx->notifications.recalculated(state,oldPlan+1,FINISH.plusHours(1)));
        as(Role.MANAGER,manager);
        assertEquals(1,notifications.unreadCount());
        assertEquals("PLAN_INVALIDATED",notifications.list(false,100,0).get(0).type());
    }

    private RecalculateOrderRequest command() { return new RecalculateOrderRequest(oldPlan,UUID.randomUUID().toString()); }
    private RecalculatedPlanResponse result(int owner) { return new RecalculatedPlanResponse(oldPlan+1,owner,null,FINISH.plusDays(2),LocalDate.of(2099,1,20),true,PlanStatus.PROPOSED,List.of(),oldPlan); }
    private PlanObservation observe(int id,PlanStatus status,Integer previous) { return new PlanObservation(id,order,status,FINISH,previous); }
    private String column(String name) { return jdbc.queryForObject("SELECT "+name+" FROM production_order WHERE id=?",String.class,order); }
    private List<Map<String,Object>> snapshotRows() { return jdbc.queryForList("SELECT o.* FROM order_item_operation o JOIN production_order_item i ON i.id=o.order_item_id WHERE i.order_id=? ORDER BY o.id",order); }
    private void as(Role role,long id) {
        var actor=new AppPrincipal(id,"Test","test","unused",role,true);
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(actor,null,actor.getAuthorities()));
    }
}
