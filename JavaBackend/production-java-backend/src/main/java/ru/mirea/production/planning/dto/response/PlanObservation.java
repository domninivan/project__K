package ru.mirea.production.planning.dto.response;
import java.time.OffsetDateTime;
import ru.mirea.production.planning.dto.enums.PlanStatus;
public record PlanObservation(Integer planId,Integer orderId,PlanStatus status,
 OffsetDateTime plannedFinishAt,Integer replacesPlanId) {}
