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
 @Test void calendarReadRejectsMixedVersions() throws Exception {
  String auth=token(Role.ADMIN);
  go.expect(requestTo("http://go.test/api/work-centers/1")).andRespond(withSuccess(WC,MediaType.APPLICATION_JSON));
  go.expect(requestTo("http://go.test/api/work-centers/1/schedule?on=2099-01-02")).andRespond(withSuccess("{\"workCenterId\":1,\"timezone\":\"Europe/Moscow\",\"days\":[]}",MediaType.APPLICATION_JSON));
  go.expect(requestTo("http://go.test/api/work-centers/1")).andRespond(withSuccess(WC.replace("\"version\":3","\"version\":4"),MediaType.APPLICATION_JSON));
  mvc.perform(get("/api/admin/work-centers/1/schedule?on=2099-01-02").header("Authorization",auth))
    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
 }
}
