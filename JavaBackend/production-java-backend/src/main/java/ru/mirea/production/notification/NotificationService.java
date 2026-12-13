package ru.mirea.production.notification;

import java.time.*;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import ru.mirea.production.order.entity.ProductionOrder;
import ru.mirea.production.security.CurrentActor;
import ru.mirea.production.user.entity.Role;

@Service
public class NotificationService {
    private final JdbcTemplate jdbc;
    public NotificationService(DataSource dataSource) { jdbc=new JdbcTemplate(dataSource); }
    public record Notification(long id,int orderId,int planId,String type,LocalDate oldDate,
            LocalDate newDate,OffsetDateTime createdAt,OffsetDateTime readAt) {}

    // The notification commits or rolls back together with the order transition.
    @Transactional(propagation=Propagation.MANDATORY)
    public void invalidated(ProductionOrder order) {
        save(order,order.getPlanId(),"PLAN_INVALIDATED",
                order.getAgreedDate()!=null?order.getAgreedDate():date(order.getPlannedFinishAt()),null);
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void recalculated(ProductionOrder order,int newPlan,OffsetDateTime finish) {
        LocalDate oldDate=date(order.getPreviousPlannedFinishAt()),newDate=date(finish);
        if(oldDate!=null && newDate!=null && !oldDate.equals(newDate))
            save(order,newPlan,"ORDER_DATE_CHANGED",oldDate,newDate);
    }
    private void save(ProductionOrder order,int plan,String type,LocalDate oldDate,LocalDate newDate) {
        if(order.getManagerId()==null) return;
        jdbc.update("INSERT INTO manager_notification(manager_id,order_id,plan_id,type,old_date,new_date) VALUES (?,?,?,?,?,?) ON CONFLICT(manager_id,order_id,plan_id,type) DO NOTHING",
                order.getManagerId(),order.getId(),plan,type,oldDate,newDate);
    }
    private LocalDate date(OffsetDateTime value) {
        return value==null?null:value.atZoneSameInstant(ZoneId.of("Europe/Moscow")).toLocalDate();
    }
    @Transactional(readOnly=true)
    public List<Notification> list(boolean unreadOnly,int limit,int offset) {
        long manager=CurrentActor.require(Role.MANAGER).getId();
        if(limit<1 || limit>100 || offset<0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Некорректная страница уведомлений");
        return jdbc.query("SELECT * FROM manager_notification WHERE manager_id=?"+(unreadOnly?" AND read_at IS NULL":"")+" ORDER BY created_at DESC,id DESC LIMIT ? OFFSET ?",
                (rs,n)->new Notification(rs.getLong("id"),rs.getInt("order_id"),rs.getInt("plan_id"),rs.getString("type"),
                        rs.getObject("old_date",LocalDate.class),rs.getObject("new_date",LocalDate.class),rs.getObject("created_at",OffsetDateTime.class),rs.getObject("read_at",OffsetDateTime.class)),manager,limit,offset);
    }
    @Transactional(readOnly=true)
    public long unreadCount() {
        long manager=CurrentActor.require(Role.MANAGER).getId();
        return jdbc.queryForObject("SELECT count(*) FROM manager_notification WHERE manager_id=? AND read_at IS NULL",Long.class,manager);
    }
    @Transactional
    public void read(long id) {
        long manager=CurrentActor.require(Role.MANAGER).getId();
        if(jdbc.update("UPDATE manager_notification SET read_at=coalesce(read_at,now()) WHERE id=? AND manager_id=?",id,manager)==0)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Уведомление не найдено");
    }
}
