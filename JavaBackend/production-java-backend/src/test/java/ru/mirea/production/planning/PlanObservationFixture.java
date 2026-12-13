package ru.mirea.production.planning;

import java.lang.reflect.Proxy;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import ru.mirea.production.planning.client.GoPlanningClient;
import ru.mirea.production.planning.dto.enums.PlanStatus;
import ru.mirea.production.planning.dto.response.PlanObservation;
import ru.mirea.production.planning.service.PlanningServiceImpl;

/** Existing authorization/date tests use database fixtures rather than a running Go service. */
public final class PlanObservationFixture implements AutoCloseable {
    private final PlanningServiceImpl service;
    private final Object original;
    public PlanObservationFixture(PlanningServiceImpl service, JdbcTemplate jdbc) {
        this.service=service;
        original=ReflectionTestUtils.getField(service,"goPlanningClient");
        var fake=(GoPlanningClient) Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{GoPlanningClient.class},
            (proxy,method,args) -> {
                if(method.getName().equals("getPlanChanges")) return List.of();
                if(method.getName().equals("getPlanObservation")) return jdbc.queryForObject(
                    "SELECT go_plan_id,go_plan_status,planned_finish_at FROM production_order WHERE id=?",
                    (rs,n) -> new PlanObservation(rs.getInt(1),(Integer)args[0],PlanStatus.valueOf(rs.getString(2)),
                        rs.getObject(3,OffsetDateTime.class),null),args[0]);
                try { return method.invoke(original,args); }
                catch(java.lang.reflect.InvocationTargetException e) { throw e.getCause(); }
            });
        ReflectionTestUtils.setField(service,"goPlanningClient",fake);
    }
    public void close() { ReflectionTestUtils.setField(service,"goPlanningClient",original); }
}
