package ru.mirea.production.planning.client;

import ru.mirea.production.planning.dto.request.PlanningRequest;
import ru.mirea.production.planning.dto.response.*;


import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

public interface GoPlanningClient {
    PlanObservation getPlanObservation(int orderId);
    List<PlanChangeResponse> getPlanChanges(int planId);
    RecalculatedPlanResponse recalculatePlan(int orderId,ru.mirea.production.planning.dto.request.GoRecalculateRequest request);

    List<WorkCenterResponse> getAdminWorkCenters(boolean includeInactive);
    WorkCenterResponse getWorkCenter(int id);
    WorkCenterResponse createWorkCenter(ru.mirea.production.equipment.dto.EquipmentDtos.Create request);
    WorkCenterResponse updateWorkCenter(int id, ru.mirea.production.equipment.dto.EquipmentDtos.Update request);
    WorkCenterResponse archiveWorkCenter(int id, ru.mirea.production.equipment.dto.EquipmentDtos.Archive request);
    ru.mirea.production.equipment.dto.EquipmentDtos.Calendar getWorkCenterCalendar(int id, LocalDate on);
    ru.mirea.production.equipment.dto.EquipmentDtos.Preview previewWorkCenterCalendar(int id, ru.mirea.production.equipment.dto.EquipmentDtos.CalendarChange request);
    ru.mirea.production.equipment.dto.EquipmentDtos.Applied applyWorkCenterCalendar(int id, ru.mirea.production.equipment.dto.EquipmentDtos.CalendarChange request);


    ProductionPlanResponse createPlan(PlanningRequest request);

    ProductionPlanResponse getOrderPlan(int orderId);

    List<WorkCenterResponse> getWorkCenters();

    WorkCenterAvailabilityResponse getWorkCenterAvailability(
            int workCenterId,
            LocalDate from,
            LocalDate to
    );

    ProductionScheduleResponse getSchedule(
            OffsetDateTime from,
            OffsetDateTime to
    );

    PlanStatusResponse acceptPlan(int planId);

    PlanStatusResponse rejectPlan(int planId);

    PlanStatusResponse cancelOrderPlan(int orderId);


}
