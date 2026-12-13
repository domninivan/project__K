package ru.mirea.production.planning.dto.response;
import java.time.*;
import java.util.List;
import ru.mirea.production.planning.dto.enums.PlanStatus;
public record RecalculatedPlanResponse(Integer planId,Integer orderId,OffsetDateTime plannedStartAt,
 OffsetDateTime plannedFinishAt,LocalDate dueDate,Boolean onTime,PlanStatus status,
 List<ProductionPlanItemResponse> items,Integer replacesPlanId) {
 public ProductionPlanResponse plan() { return new ProductionPlanResponse(planId,orderId,plannedStartAt,plannedFinishAt,dueDate,onTime,status,items); }
}
