package ru.mirea.production.planning.dto.response;
import java.time.OffsetDateTime;
import ru.mirea.production.planning.dto.enums.PlanStatus;
public record PlanChangeResponse(String changeId,Integer planId,Integer orderId,String commandId,
 String changeType,PlanStatus oldStatus,PlanStatus newStatus,Integer workCenterId,OffsetDateTime createdAt) {}
