package ru.mirea.production.equipment;
import java.util.*;
import javax.sql.DataSource;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.http.*;
import ru.mirea.production.planning.client.*;
import ru.mirea.production.security.*;
import ru.mirea.production.user.entity.Role;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

@SpringBootTest @AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named="JAVA_MIGRATION_TEST_URL",matches=".+")
class EquipmentApiPostgresTest {
 @Autowired MockMvc mvc; @Autowired DataSource ds; @Autowired ObjectMapper json;
 @Autowired TokenService tokens; @Autowired GoPlanningClientImpl client;
 MockRestServiceServer go; Object original;
 static final String WC="{\"id\":1,\"code\":\"CUT-1\",\"title\":\"Machine\",\"active\":true,\"operationTypes\":[\"CUTTING\"],\"version\":3,\"archivedAt\":null}";
 @DynamicPropertySource static void properties(DynamicPropertyRegistry r) {
  r.add("db.url",()->System.getenv("JAVA_MIGRATION_TEST_URL"));r.add("db.username",()->"postgres");r.add("db.password",()->"");
  r.add("JWT_SECRET_BASE64",()->Base64.getEncoder().encodeToString(new byte[32]));
 }
 @BeforeEach void setup(){original=ReflectionTestUtils.getField(client,"restClient");var b=GoRestClientFactory.builder("http://go.test",json);go=MockRestServiceServer.bindTo(b).build();ReflectionTestUtils.setField(client,"restClient",b.build());}
 @AfterEach void clear(){ReflectionTestUtils.setField(client,"restClient",original);go.verify();}
 String token(Role role){String name="equipment-"+UUID.randomUUID();long id=new JdbcTemplate(ds).queryForObject("INSERT INTO app_user(full_name,username,password_hash,role) VALUES ('Test',?,'unused',?) RETURNING id",Long.class,name,role.name());return "Bearer "+tokens.issue(new AppPrincipal(id,"Test",name,"unused",role,true)).accessToken();}
 String change(){return "{\"commandId\":\"11111111-2222-4333-8444-555555555555\",\"expectedVersion\":3,\"effectiveFrom\":\"2099-01-02\",\"days\":[{\"dayOfWeek\":1,\"startTime\":\"09:00\",\"endTime\":\"18:00\"}]}";}
 @Test void xmlRightsBlockEveryAdminOperationBeforeGo() throws Exception {
  for(String auth:List.of("",token(Role.MANAGER),token(Role.PLANNER))){
   for(var req:List.of(get("/api/admin/work-centers"),get("/api/admin/work-centers/1"),post("/api/admin/work-centers"),put("/api/admin/work-centers/1"),post("/api/admin/work-centers/1/archive"),get("/api/admin/work-centers/1/schedule"),post("/api/admin/work-centers/1/schedule/preview"),put("/api/admin/work-centers/1/schedule"))) {
    if(!auth.isEmpty())req.header("Authorization",auth);
    mvc.perform(req.contentType("application/json").content("{}" )).andExpect(status().is(auth.isEmpty()?401:403));
  go.verify();go.reset();
   }
  }
 }
 @Test void adminCrudForwardsVersionCommandAndArchiveFilter() throws Exception {
  String auth=token(Role.ADMIN);
  go.expect(requestTo("http://go.test/api/work-centers?includeInactive=true")).andRespond(withSuccess("["+WC+"]",MediaType.APPLICATION_JSON));
  mvc.perform(get("/api/admin/work-centers?includeInactive=true").header("Authorization",auth)).andExpect(status().isOk()).andExpect(jsonPath("$[0].version").value(3));
  go.verify();go.reset();
  String create="{\"code\":\"CUT-1\",\"title\":\"Machine\",\"operationTypes\":[\"CUTTING\"]}";
  go.expect(requestTo("http://go.test/api/work-centers")).andExpect(method(HttpMethod.POST)).andExpect(content().json(create)).andRespond(withSuccess(WC,MediaType.APPLICATION_JSON));
  mvc.perform(post("/api/admin/work-centers").header("Authorization",auth).contentType("application/json").content(create)).andExpect(status().isCreated());
  go.verify();go.reset();
  String update=create.substring(0,create.length()-1)+",\"expectedVersion\":3,\"commandId\":\"11111111-2222-4333-8444-555555555555\"}";
  go.expect(requestTo("http://go.test/api/work-centers/1")).andExpect(method(HttpMethod.PUT)).andExpect(content().json(update)).andRespond(withSuccess(WC,MediaType.APPLICATION_JSON));
  mvc.perform(put("/api/admin/work-centers/1").header("Authorization",auth).contentType("application/json").content(update)).andExpect(status().isOk());
  go.verify();go.reset();
  String archive="{\"expectedVersion\":3,\"commandId\":\"11111111-2222-4333-8444-555555555555\"}";
  go.expect(requestTo("http://go.test/api/work-centers/1/archive")).andExpect(method(HttpMethod.POST)).andExpect(content().json(archive)).andRespond(withSuccess(WC.replace("true","false"),MediaType.APPLICATION_JSON));
  mvc.perform(post("/api/admin/work-centers/1/archive").header("Authorization",auth).contentType("application/json").content(archive)).andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
  go.verify();go.reset();
 }
 @Test void calendarDatePreviewAndApplyContracts() throws Exception {
  String auth=token(Role.ADMIN);
  go.expect(requestTo("http://go.test/api/work-centers/1")).andRespond(withSuccess(WC,MediaType.APPLICATION_JSON));
  go.expect(requestTo("http://go.test/api/work-centers/1/schedule?on=2099-01-02")).andRespond(withSuccess("{\"workCenterId\":1,\"timezone\":\"Europe/Moscow\",\"days\":[]}",MediaType.APPLICATION_JSON));
  go.expect(requestTo("http://go.test/api/work-centers/1")).andRespond(withSuccess(WC,MediaType.APPLICATION_JSON));
  mvc.perform(get("/api/admin/work-centers/1/schedule?on=2099-01-02").header("Authorization",auth)).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(3)).andExpect(jsonPath("$.on").value("2099-01-02"));
  go.verify();go.reset();
  go.expect(requestTo("http://go.test/api/work-centers/1/schedule/preview")).andExpect(method(HttpMethod.POST)).andExpect(content().json(change())).andRespond(withSuccess("{\"workCenterId\":1,\"expectedVersion\":3,\"affectedPlans\":[{\"planId\":9,\"orderId\":2,\"reason\":\"CALENDAR_CHANGED\"}]}",MediaType.APPLICATION_JSON));
  mvc.perform(post("/api/admin/work-centers/1/schedule/preview").header("Authorization",auth).contentType("application/json").content(change())).andExpect(status().isOk()).andExpect(jsonPath("$.affectedPlans[0].planId").value(9));
  go.verify();go.reset();
  go.expect(requestTo("http://go.test/api/work-centers/1/schedule")).andExpect(method(HttpMethod.PUT)).andExpect(content().json(change())).andRespond(withSuccess("{\"workCenterId\":1,\"version\":4,\"planningRevision\":10,\"affectedPlans\":[],\"changeIds\":[\"change-1\"]}",MediaType.APPLICATION_JSON));
  mvc.perform(put("/api/admin/work-centers/1/schedule").header("Authorization",auth).contentType("application/json").content(change())).andExpect(status().isOk()).andExpect(jsonPath("$.changeIds[0]").value("change-1"));
  go.verify();go.reset();
 }
 @Test void validationDoesNotSendInvalidCommands() throws Exception {
  String auth=token(Role.ADMIN);
  for(String body:List.of(change().replace("09:00","19:00"),change().replace("09:00","25:00"),change().replace("2099-01-02","2000-01-01"),change().replace("\"expectedVersion\":3","\"expectedVersion\":0"),change().replace("11111111-2222-4333-8444-555555555555","invalid")))
   mvc.perform(put("/api/admin/work-centers/1/schedule").header("Authorization",auth).contentType("application/json").content(body)).andExpect(status().isBadRequest());
  go.verify();go.reset();
  mvc.perform(get("/api/admin/work-centers/0").header("Authorization",auth)).andExpect(status().isBadRequest());
  go.verify();go.reset();
  mvc.perform(get("/api/admin/work-centers/1/schedule?on=wrong").header("Authorization",auth)).andExpect(status().isBadRequest());
  go.verify();go.reset();
 }
 @Test void goConflictCodeIsPreservedAndServerErrorsAreSanitized() throws Exception {
  String auth=token(Role.ADMIN);
  go.expect(requestTo("http://go.test/api/work-centers/1")).andRespond(withStatus(HttpStatus.CONFLICT).contentType(MediaType.APPLICATION_JSON).body("{\"code\":\"PLAN_ALREADY_STARTED\",\"message\":\"plan already started\"}"));
  mvc.perform(get("/api/admin/work-centers/1").header("Authorization",auth)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PLAN_ALREADY_STARTED"));
  go.verify();go.reset();
  go.expect(requestTo("http://go.test/api/work-centers/1")).andRespond(withServerError().body("private database details"));
  mvc.perform(get("/api/admin/work-centers/1").header("Authorization",auth)).andExpect(status().isBadGateway()).andExpect(jsonPath("$.message").value("Сервис планирования вернул ошибку"));
  go.verify();go.reset();
  go.expect(requestTo("http://go.test/api/work-centers/1")).andRespond(withException(new java.io.IOException("connection lost")));
  mvc.perform(get("/api/admin/work-centers/1").header("Authorization",auth)).andExpect(status().isServiceUnavailable());
  go.verify();go.reset();
 }
 @Test void calendarReadRejectsMixedVersions() throws Exception {
  String auth=token(Role.ADMIN);
  go.expect(requestTo("http://go.test/api/work-centers/1")).andRespond(withSuccess(WC,MediaType.APPLICATION_JSON));
  go.expect(requestTo("http://go.test/api/work-centers/1/schedule?on=2099-01-02")).andRespond(withSuccess("{\"workCenterId\":1,\"timezone\":\"Europe/Moscow\",\"days\":[]}",MediaType.APPLICATION_JSON));
  go.expect(requestTo("http://go.test/api/work-centers/1")).andRespond(withSuccess(WC.replace("\"version\":3","\"version\":4"),MediaType.APPLICATION_JSON));
  mvc.perform(get("/api/admin/work-centers/1/schedule?on=2099-01-02").header("Authorization",auth))
    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
 }
}
