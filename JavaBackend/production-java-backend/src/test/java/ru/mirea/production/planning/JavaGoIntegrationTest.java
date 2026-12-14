package ru.mirea.production.planning;

import com.fasterxml.jackson.databind.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Requires isolated migrated Go DB + real Go server and an isolated Java DB. */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "JAVA_GO_TEST_URL", matches = ".+")
class JavaGoIntegrationTest {
    @Autowired javax.sql.DataSource dataSource;
    @Autowired ru.mirea.production.security.TokenService tokens;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r) {
        String testDatabase = Objects.requireNonNull(System.getenv("JAVA_MIGRATION_TEST_URL"),
                "Set JAVA_MIGRATION_TEST_URL to an isolated Java test database");
        r.add("db.url", () -> testDatabase);
        r.add("db.username", () -> System.getenv().getOrDefault("JAVA_MIGRATION_TEST_USER", "postgres"));
        r.add("db.password", () -> System.getenv().getOrDefault("JAVA_MIGRATION_TEST_PASSWORD", ""));
        r.add("go.base-url", () -> System.getenv("JAVA_GO_TEST_URL"));
        r.add("JWT_SECRET_BASE64", () -> Base64.getEncoder().encodeToString(new byte[32]));
    }

    @Test void allExistingPlanningMethodsCommunicateWithRealGo() throws Exception {
        String planner = user("PLANNER");
        String client = user("MANAGER");
        var centers = read(mvc.perform(get("/api/planner/work-centers").header("Authorization", planner))
                .andExpect(status().isOk()));
        assertFalse(centers.isEmpty());
        int center = centers.get(0).get("id").asInt();
        var date = LocalDate.now(ZoneId.of("Europe/Moscow"));
        mvc.perform(get("/api/planner/work-centers/" + center + "/availability").header("Authorization", planner)
                        .param("from", date.toString()).param("to", date.plusDays(14).toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.intervals[0].startAt").exists());
        var products = read(mvc.perform(get("/api/products").header("Authorization", client)).andExpect(status().isOk()));
        int order = order(client, products.get(0).get("id").asInt(), date.plusDays(30));
        mvc.perform(get("/api/orders/" + order).header("Authorization", planner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.calculationState").value("NOT_CALCULATED"))
                .andExpect(jsonPath("$.canCalculate").value(true));
        mvc.perform(get("/api/orders/" + order).header("Authorization", client))
                .andExpect(status().isOk()).andExpect(jsonPath("$.canCalculate").value(false));
        mvc.perform(get("/api/orders/" + order + "/planning-state").header("Authorization", planner))
                .andExpect(status().isNotFound());
        var plan = read(mvc.perform(post("/api/planner/orders/" + order).header("Authorization", planner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PROPOSED"))
                .andExpect(jsonPath("$.dueDate").value(date.plusDays(30).toString()))
                .andExpect(jsonPath("$.items[0].operations[0].operationId").isNumber()));
        int planId = plan.get("planId").asInt();
        mvc.perform(post("/api/planner/plans/" + planId + "/accept").header("Authorization", planner))
                .andExpect(status().isConflict());
        mvc.perform(get("/api/orders/" + order).header("Authorization", planner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.planId").value(planId))
                .andExpect(jsonPath("$.calculationState").value("LINKED"))
                .andExpect(jsonPath("$.canCalculate").value(false));
        mvc.perform(post("/api/planner/orders/" + order).header("Authorization", planner))
                .andExpect(status().isConflict());
        mvc.perform(get("/api/orders/" + order).header("Authorization", client))
                .andExpect(status().isOk()).andExpect(jsonPath("$.planId").value(planId));
        mvc.perform(get("/api/orders/" + order).header("Authorization", user("MANAGER")))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/orders/" + order))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/planner/orders/" + order).header("Authorization", planner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.planId").value(planId));
        // Explicit +03:00 catches incorrect '+' encoding in query parameters.
        mvc.perform(get("/api/planner/schedule").header("Authorization", planner)
                        .param("from", date + "T00:00:00+03:00")
                        .param("to", date.plusDays(30) + "T00:00:00+03:00"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.workCenters[0].operations[0]").exists());
        String proposedDate = OffsetDateTime.parse(plan.get("plannedFinishAt").asText())
                .atZoneSameInstant(ZoneId.of("Europe/Moscow")).toLocalDate().toString();
        mvc.perform(post("/api/planner/orders/" + order + "/date-proposal").header("Authorization", planner)
                        .contentType("application/json").content(json.writeValueAsString(Map.of("planId", planId, "comment", "Real plan proposal"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.proposedDate").value(proposedDate))
                .andExpect(jsonPath("$.proposalStatus").value("PENDING"));
        mvc.perform(post("/api/orders/" + order + "/date-response").header("Authorization", client)
                        .contentType("application/json").content(json.writeValueAsString(Map.of("planId", planId, "accepted", true))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.agreedDate").value(proposedDate))
                .andExpect(jsonPath("$.proposalStatus").value("ACCEPTED"));
        mvc.perform(post("/api/planner/plans/" + planId + "/accept").header("Authorization", planner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACCEPTED"));
        mvc.perform(post("/api/planner/plans/" + planId + "/accept").header("Authorization", planner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACCEPTED"));
        mvc.perform(post("/api/planner/plans/" + planId + "/accept").header("Authorization", client))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/orders/" + order).header("Authorization", client))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PLANNED"))
                .andExpect(jsonPath("$.planStatus").value("ACCEPTED"))
                .andExpect(jsonPath("$.agreedDate").value(proposedDate));
        mvc.perform(post("/api/planner/plans/" + planId + "/reject").header("Authorization", planner))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/planner/orders/" + order + "/cancel-plan").header("Authorization", planner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        mvc.perform(get("/api/orders/" + order).header("Authorization", planner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.planStatus").value("CANCELLED"))
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.cancellationState").value("COMPLETED"))
                .andExpect(jsonPath("$.canCalculate").value(false));
        int second = order(client, products.get(0).get("id").asInt(), date.plusDays(30));
        int draft = read(mvc.perform(post("/api/planner/orders/" + second).header("Authorization", planner))
                .andExpect(status().isOk())).get("planId").asInt();
        mvc.perform(post("/api/planner/orders/" + second + "/date-proposal").header("Authorization", planner)
                        .contentType("application/json").content(json.writeValueAsString(Map.of("planId", draft))))
                .andExpect(status().isOk());
        mvc.perform(post("/api/orders/" + second + "/date-response").header("Authorization", client)
                        .contentType("application/json").content(json.writeValueAsString(Map.of("planId", draft, "accepted", false))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.planStatus").value("REJECTED"))
                .andExpect(jsonPath("$.calculationState").value("NOT_CALCULATED"));
        mvc.perform(get("/api/planner/orders/" + second).header("Authorization", planner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED"));
        int replacement = read(mvc.perform(post("/api/planner/orders/" + second).header("Authorization", planner))
                .andExpect(status().isOk())).get("planId").asInt();
        assertNotEquals(draft, replacement);
        mvc.perform(post("/api/planner/plans/" + replacement + "/accept").header("Authorization", planner))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/planner/orders/" + second + "/date-proposal").header("Authorization", planner)
                        .contentType("application/json").content(json.writeValueAsString(Map.of("planId", replacement))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.proposalStatus").value("PENDING"));
        mvc.perform(delete("/api/orders/" + second).header("Authorization", client))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.planStatus").value("CANCELLED"));
        mvc.perform(delete("/api/orders/" + second).header("Authorization", client)).andExpect(status().isOk());
        mvc.perform(post("/api/planner/orders/" + second).header("Authorization", planner)).andExpect(status().isConflict());
        var afterCancellation = read(mvc.perform(get("/api/planner/schedule").header("Authorization", planner)
                        .param("from", date + "T00:00:00+03:00")
                        .param("to", date.plusDays(30) + "T00:00:00+03:00"))
                .andExpect(status().isOk()));
        for (var workCenter : afterCancellation.get("workCenters")) {
            for (var operation : workCenter.get("operations")) {
                assertNotEquals(order, operation.get("orderId").asInt());
                assertNotEquals(second, operation.get("orderId").asInt());
            }
        }
        mvc.perform(get("/api/planner/orders/2147480000").header("Authorization", planner))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/planner/work-centers/" + center + "/availability").header("Authorization", planner)
                        .param("from", date.plusDays(1).toString()).param("to", date.toString()))
                .andExpect(status().isBadRequest());
    }

    @Test void seededClientAndPlannerCanCalculateDemoOrderWithRealGo() throws Exception {
        String client = login("demo_client", "DemoClient123!");
        String planner = login("demo_planner", "DemoPlanner123!");
        var orders = read(mvc.perform(get("/api/orders").header("Authorization", client)).andExpect(status().isOk()));
        var demo = java.util.stream.StreamSupport.stream(orders.spliterator(), false)
                .filter(o -> "DEMO_ORDER_001".equals(o.path("comment").asText())).findFirst().orElseThrow();
        assertTrue(demo.get("planId").isNull());
        assertEquals("NOT_CALCULATED", demo.get("calculationState").asText());
        int order = demo.get("id").asInt();
        var plan = read(mvc.perform(post("/api/planner/orders/" + order).header("Authorization", planner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PROPOSED")));
        assertEquals(order, plan.get("orderId").asInt());
        assertEquals(2, plan.get("items").size());
        for (var item : plan.get("items")) assertFalse(item.get("operations").isEmpty());
        mvc.perform(get("/api/planner/orders/" + order).header("Authorization", planner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.planId").value(plan.get("planId").asInt()));
        mvc.perform(delete("/api/orders/" + order).header("Authorization", client)).andExpect(status().isOk());
    }

    @Test void adminEquipmentAndFutureCalendarCommunicateWithRealGo() throws Exception {
        String admin=adminToken();
        String code="TEST-"+UUID.randomUUID().toString().substring(0,8);
        var created=read(mvc.perform(post("/api/admin/work-centers").header("Authorization",admin)
                .contentType("application/json").content(json.writeValueAsString(Map.of("code",code,"title","Equipment test","operationTypes",List.of("CUTTING")))))
                .andExpect(status().isCreated()));
        int id=created.get("id").asInt();long version=created.get("version").asLong();
        mvc.perform(get("/api/admin/work-centers/"+id).header("Authorization",admin)).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(code));
        String date="2099-01-03";
        var change=Map.of("commandId",UUID.randomUUID().toString(),"expectedVersion",version,"effectiveFrom",date,
                "days",List.of(Map.of("dayOfWeek",1,"startTime","10:00","endTime","16:00")));
        mvc.perform(get("/api/admin/work-centers/"+id+"/schedule?on="+date).header("Authorization",admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.days").isEmpty());
        mvc.perform(post("/api/admin/work-centers/"+id+"/schedule/preview").header("Authorization",admin).contentType("application/json").content(json.writeValueAsString(change)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.affectedPlans").isEmpty());
        var applied=read(mvc.perform(put("/api/admin/work-centers/"+id+"/schedule").header("Authorization",admin).contentType("application/json").content(json.writeValueAsString(change)))
                .andExpect(status().isOk()));
        version=applied.get("version").asLong();
        var future=read(mvc.perform(get("/api/admin/work-centers/"+id+"/schedule?on="+date).header("Authorization",admin)).andExpect(status().isOk()));
        assertEquals(1,future.get("days").size());assertEquals(version,future.get("version").asLong());
        assertTrue(future.get("days").get(0).get("startTime").asText().startsWith("10:00"));
        mvc.perform(get("/api/admin/work-centers/"+id+"/schedule?on=2099-01-02").header("Authorization",admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.days").isEmpty());
        // Preview did not change version; stale apply cannot silently overwrite a calendar.
        mvc.perform(put("/api/admin/work-centers/"+id+"/schedule").header("Authorization",admin).contentType("application/json").content(json.writeValueAsString(change)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
        var updated=read(mvc.perform(put("/api/admin/work-centers/"+id).header("Authorization",admin).contentType("application/json")
                .content(json.writeValueAsString(Map.of("code",code,"title","Updated machine","operationTypes",List.of("CUTTING","TURNING"),"expectedVersion",version,"commandId",UUID.randomUUID().toString()))))
                .andExpect(status().isOk()));
        mvc.perform(post("/api/admin/work-centers/"+id+"/archive").header("Authorization",admin).contentType("application/json")
                .content(json.writeValueAsString(Map.of("expectedVersion",updated.get("version").asLong(),"commandId",UUID.randomUUID().toString()))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false)).andExpect(jsonPath("$.archivedAt").isNotEmpty());
        mvc.perform(get("/api/admin/work-centers?includeInactive=true").header("Authorization",admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.id == "+id+")]").isNotEmpty());
        mvc.perform(get("/api/admin/work-centers").header("Authorization",admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.id == "+id+")]").isEmpty());
    }

    @Test void changedCalendarInvalidatesAgreementAndRecalculationPreservesRouteWithRealGo() throws Exception {
        String planner=user("PLANNER"),manager=user("MANAGER"),admin=adminToken();
        var date=LocalDate.now(ZoneId.of("Europe/Moscow"));
        int product=read(mvc.perform(get("/api/products").header("Authorization",manager)).andExpect(status().isOk())).get(0).get("id").asInt();
        int order=order(manager,product,date.plusDays(30));
        var old=read(mvc.perform(post("/api/planner/orders/"+order).header("Authorization",planner)).andExpect(status().isOk()));
        int previous=old.get("planId").asInt();
        var jdbc=new org.springframework.jdbc.core.JdbcTemplate(dataSource);
        var snapshot=jdbc.queryForList("SELECT o.* FROM order_item_operation o JOIN production_order_item i ON i.id=o.order_item_id WHERE i.order_id=? ORDER BY o.id",order);
        agree(order,previous,manager,planner);
        int center=old.get("items").get(0).get("operations").get(0).get("workCenterId").asInt();
        var machine=read(mvc.perform(get("/api/admin/work-centers/"+center).header("Authorization",admin)).andExpect(status().isOk()));
        var change=Map.of("commandId",UUID.randomUUID().toString(),"expectedVersion",machine.get("version").asLong(),"effectiveFrom",date.toString(),"days",List.of());
        mvc.perform(put("/api/admin/work-centers/"+center+"/schedule").header("Authorization",admin).contentType("application/json").content(json.writeValueAsString(change)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.affectedPlans").isNotEmpty());
        mvc.perform(get("/api/orders/"+order).header("Authorization",manager))
                .andExpect(status().isOk()).andExpect(jsonPath("$.planStatus").value("INVALIDATED"))
                .andExpect(jsonPath("$.status").value("READY_FOR_PLANNING"))
                .andExpect(jsonPath("$.proposalStatus").value("NONE")).andExpect(jsonPath("$.agreedDate").isEmpty())
                .andExpect(jsonPath("$.invalidationReason").isNotEmpty()).andExpect(jsonPath("$.invalidatedAt").isNotEmpty())
                .andExpect(jsonPath("$.canRecalculate").value(false));
        var inbox=read(mvc.perform(get("/api/notifications").header("Authorization",manager)).andExpect(status().isOk()));
        assertEquals("PLAN_INVALIDATED",inbox.get(0).get("type").asText());assertEquals(order,inbox.get(0).get("orderId").asInt());
        mvc.perform(post("/api/planner/plans/"+previous+"/accept").header("Authorization",planner)).andExpect(status().isConflict());
        var command=Map.of("commandId",UUID.randomUUID().toString(),"previousPlanId",previous);
        var next=read(mvc.perform(post("/api/planner/orders/"+order+"/recalculate").header("Authorization",planner).contentType("application/json").content(json.writeValueAsString(command)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PROPOSED")));
        int replacement=next.get("planId").asInt();assertNotEquals(previous,replacement);
        mvc.perform(post("/api/planner/orders/"+order+"/recalculate").header("Authorization",planner).contentType("application/json").content(json.writeValueAsString(command)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.planId").value(replacement));
        var remote=org.springframework.web.client.RestClient.create(System.getenv("JAVA_GO_TEST_URL")).get().uri("/api/plans/orders/"+order).retrieve().body(JsonNode.class);
        assertEquals(previous,remote.get("replacesPlanId").asInt());
        assertEquals(snapshot,jdbc.queryForList("SELECT o.* FROM order_item_operation o JOIN production_order_item i ON i.id=o.order_item_id WHERE i.order_id=? ORDER BY o.id",order));
        agree(order,replacement,manager,planner);
        mvc.perform(get("/api/orders/"+order).header("Authorization",manager)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PLANNED")).andExpect(jsonPath("$.planId").value(replacement));
    }

    private void agree(int order,int plan,String manager,String planner) throws Exception {
        mvc.perform(post("/api/planner/orders/"+order+"/date-proposal").header("Authorization",planner).contentType("application/json").content(json.writeValueAsString(Map.of("planId",plan)))).andExpect(status().isOk());
        mvc.perform(post("/api/orders/"+order+"/date-response").header("Authorization",manager).contentType("application/json").content(json.writeValueAsString(Map.of("planId",plan,"accepted",true)))).andExpect(status().isOk());
        mvc.perform(post("/api/planner/plans/"+plan+"/accept").header("Authorization",planner)).andExpect(status().isOk());
    }

    @Test void utilizationAndOneCReportCommunicateWithRealGo() throws Exception {
        String planner=user("PLANNER"),admin=adminToken();
        String from=LocalDate.now(ZoneId.of("Europe/Moscow"))+"T00:00:00+03:00";
        String to=LocalDate.now(ZoneId.of("Europe/Moscow")).plusDays(7)+"T00:00:00+03:00";
        var summary=read(mvc.perform(get("/api/planner/utilization").header("Authorization",planner).param("from",from).param("to",to)).andExpect(status().isOk()));
        assertFalse(summary.get("workCenters").isEmpty());assertTrue(summary.hasNonNull("planningRevision"));
        var report=read(mvc.perform(get("/api/reports/work-center-utilization").header("Authorization",admin).param("from",from).param("to",to)).andExpect(status().isOk()));
        assertEquals(summary.get("totals"),report.get("totals"));assertEquals(summary.get("planningRevision"),report.get("planningRevision"));
        int center=summary.get("workCenters").get(0).get("workCenterId").asInt();
        var days=read(mvc.perform(get("/api/planner/work-centers/"+center+"/utilization/days").header("Authorization",planner).param("from",from).param("to",to)).andExpect(status().isOk()));
        long available=0;for(var day:days.get("days")) available+=day.get("availableSeconds").asLong();
        assertEquals(summary.get("workCenters").get(0).get("availableSeconds").asLong(),available);
        mvc.perform(get("/api/planner/schedule").header("Authorization",planner).param("from",from).param("to",to).param("workCenterId",Integer.toString(center)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.planningRevision").exists()).andExpect(jsonPath("$.workCenters[0].workingIntervals").isArray());
        mvc.perform(get("/api/reports/work-center-utilization").param("from",from).param("to",to)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/reports/work-center-utilization").header("Authorization",user("MANAGER")).param("from",from).param("to",to)).andExpect(status().isForbidden());
    }

    private String login(String username, String password) throws Exception {
        return "Bearer " + read(mvc.perform(post("/api/auth/login").contentType("application/json")
                .content(json.writeValueAsString(Map.of("username", username, "password", password))))
                .andExpect(status().isOk())).get("accessToken").asText();
    }

    private String adminToken() {
        String username="admin-"+UUID.randomUUID();
        long id=new org.springframework.jdbc.core.JdbcTemplate(dataSource).queryForObject("INSERT INTO app_user(full_name,username,password_hash,role) VALUES ('Admin',?,'test-only','ADMIN') RETURNING id",Long.class,username);
        return "Bearer "+tokens.issue(new ru.mirea.production.security.AppPrincipal(id,"Admin",username,"unused",ru.mirea.production.user.entity.Role.ADMIN,true)).accessToken();
    }
    private String user(String role) throws Exception {
        String username = role + "-" + UUID.randomUUID();
        mvc.perform(post("/api/admin/users").header("Authorization", adminToken()).contentType("application/json").content(json.writeValueAsString(Map.of(
                "fullName", "Integration User", "username", username, "password", "test-password", "role", role))))
                .andExpect(status().isCreated());
        return "Bearer " + read(mvc.perform(post("/api/auth/login").contentType("application/json")
                .content(json.writeValueAsString(Map.of("username", username, "password", "test-password"))))
                .andExpect(status().isOk())).get("accessToken").asText();
    }
    private int order(String token, int product, LocalDate due) throws Exception {
        return read(mvc.perform(post("/api/orders").header("Authorization", token).contentType("application/json")
                .content(json.writeValueAsString(Map.of("customer", Map.of("customerName","Test customer","phone","123"), "dueDate", due.toString(), "comment", "Go integration",
                        "items", List.of(Map.of("productId", product, "quantity", 1))))))
                .andExpect(status().isOk())).get("id").asInt();
    }
    private JsonNode read(ResultActions action) throws Exception {
        return json.readTree(action.andReturn().getResponse().getContentAsString());
    }
}
