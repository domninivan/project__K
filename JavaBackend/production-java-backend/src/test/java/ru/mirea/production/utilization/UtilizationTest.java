package ru.mirea.production.utilization;

import java.time.*;
import java.math.BigDecimal;
import org.junit.jupiter.api.*;
import org.springframework.http.*;
import org.springframework.web.client.RestClient;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import ru.mirea.production.security.AppPrincipal;
import ru.mirea.production.user.entity.Role;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class UtilizationTest {
    MockRestServiceServer server;
    UtilizationService service;
    final OffsetDateTime from=OffsetDateTime.parse("2026-12-01T00:00:00+03:00"),to=from.plusDays(2);
    final String summary="""
      {"from":"2026-12-01T00:00:00+03:00","to":"2026-12-03T00:00:00+03:00","timezone":"Europe/Moscow","planningRevision":7,"calculatedAt":"2026-12-01T00:00:00Z",
       "workCenters":[{"workCenterId":1,"workCenterCode":"CUT-1","workCenterTitle":"Cutting","availableSeconds":100,"acceptedSeconds":40,"proposedSeconds":20,"freeSeconds":40,"utilizationPercent":60.00}],
       "totals":{"availableSeconds":100,"acceptedSeconds":40,"proposedSeconds":20,"freeSeconds":40,"utilizationPercent":60.00}}
      """;
    @BeforeEach void setup() {
        var builder=RestClient.builder().baseUrl("http://go");server=MockRestServiceServer.bindTo(builder).build();
        service=new UtilizationService(builder.build(),new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules());as(Role.PLANNER);
    }
    @AfterEach void cleanup() { SecurityContextHolder.clearContext();server.verify(); }
    void as(Role role) {
        var actor=new AppPrincipal(1L,"Test","test","unused",role,true);
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(actor,null,actor.getAuthorities()));
    }
    @Test void summaryAndReportUseSameAggregateAndEncodePositiveOffset() {
        for(int i=0;i<2;i++) server.expect(request->{
            assertEquals("/api/utilization",request.getURI().getPath());
            assertTrue(request.getURI().getRawQuery().contains("%2B03"));
            assertTrue(request.getURI().getQuery().contains("operationType=CUTTING"));
            assertTrue(request.getURI().getQuery().contains("2026-12-01T00:00:00+03:00"));
            assertFalse(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive());
        }).andRespond(withSuccess(summary,MediaType.APPLICATION_JSON));
        var normal=service.summary(from,to,1,"CUTTING");as(Role.ADMIN);
        var report=service.report(from,to,1,"CUTTING");assertEquals(normal,report);
        assertEquals(new BigDecimal("60.00"),report.totals().utilizationPercent());assertEquals(40,report.totals().freeSeconds());
    }
    @Test void badPeriodsFiltersAndRolesNeverContactGo() {
        assertEquals(400,assertThrows(UtilizationException.class,()->service.summary(to,from,null,null)).status);
        assertThrows(UtilizationException.class,()->service.summary(from,from.plusDays(367),null,null));
        assertThrows(UtilizationException.class,()->service.summary(from,to,0,null));
        assertThrows(UtilizationException.class,()->service.summary(from,to,null,"unknown"));
        as(Role.MANAGER);assertThrows(org.springframework.security.access.AccessDeniedException.class,()->service.report(from,to,null,null));
        as(Role.ADMIN);assertThrows(org.springframework.security.access.AccessDeniedException.class,()->service.summary(from,to,null,null));
    }
    @Test void zeroCapacityRemainsNullAndEmptyListRemainsEmpty() throws Exception {
        var payload=(com.fasterxml.jackson.databind.node.ObjectNode)new com.fasterxml.jackson.databind.ObjectMapper().readTree(summary);
        payload.putArray("workCenters");
        var totals=(com.fasterxml.jackson.databind.node.ObjectNode)payload.get("totals");
        for(String field:java.util.List.of("availableSeconds","acceptedSeconds","proposedSeconds","freeSeconds")) totals.put(field,0);
        totals.putNull("utilizationPercent");
        server.expect(request->{}).andRespond(withSuccess(payload.toString(),MediaType.APPLICATION_JSON));
        var response=service.summary(from,to,null,null);
        assertTrue(response.workCenters().isEmpty());assertEquals(0,response.totals().availableSeconds());
        assertEquals(0,response.totals().freeSeconds());assertNull(response.totals().utilizationPercent());
    }
    @Test void conflictDetailsAndUpstreamFailuresArePreserved() {
        server.expect(request->{}).andRespond(withStatus(HttpStatus.CONFLICT).contentType(MediaType.APPLICATION_JSON).body("{\"code\":\"SCHEDULE_INCONSISTENT\",\"error\":\"overlap\",\"planId\":2,\"scheduledOperationId\":8}"));
        var error=assertThrows(UtilizationException.class,()->service.summary(from,to,null,null));
        assertEquals(409,error.status);assertEquals("SCHEDULE_INCONSISTENT",error.body.get("code"));assertEquals(8L,error.body.get("scheduledOperationId"));
    }
    @Test void emptyResponseAndNetworkOutageHaveDifferentStatuses() {
        server.expect(request->{}).andRespond(withSuccess("",MediaType.APPLICATION_JSON));
        server.expect(request->{}).andRespond(request->{throw new org.springframework.web.client.ResourceAccessException("offline");});
        assertEquals(502,assertThrows(UtilizationException.class,()->service.summary(from,to,null,null)).status);
        assertEquals(503,assertThrows(UtilizationException.class,()->service.summary(from,to,null,null)).status);
    }
    @Test void daysAndGanttPreserveWorkingWindowsAndPlanStatus() {
        server.expect(request->assertEquals("/api/work-centers/1/utilization/days",request.getURI().getPath()))
                .andRespond(withSuccess("{\"workCenterId\":1,\"planningRevision\":7,\"days\":[],\"totals\":{}}",MediaType.APPLICATION_JSON));
        server.expect(request->assertEquals("/api/schedule",request.getURI().getPath())).andRespond(withSuccess("""
           {"planningRevision":7,"timezone":"Europe/Moscow","calculatedAt":"2026-12-01T00:00:00Z","workCenters":[{"workCenterId":1,"workingIntervals":[{"startAt":"2026-12-01T09:00:00+03:00","endAt":"2026-12-01T18:00:00+03:00"}],"operations":[{"planStatus":"ACCEPTED"}]}]}
           """,MediaType.APPLICATION_JSON));
        assertTrue(service.days(1,from,to).days().isEmpty());
        var row=service.schedule(from,to,null,null).workCenters().get(0);
        assertEquals(18,row.workingIntervals().get(0).endAt().atZoneSameInstant(ZoneId.of("Europe/Moscow")).getHour());assertEquals("ACCEPTED",row.operations().get(0).planStatus());
    }
}
