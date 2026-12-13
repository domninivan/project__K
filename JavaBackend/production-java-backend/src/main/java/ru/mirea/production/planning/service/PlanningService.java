package ru.mirea.production.planning.service;

import ru.mirea.production.planning.dto.request.RecalculateOrderRequest;

import ru.mirea.production.planning.dto.response.*;
import ru.mirea.production.order.entity.ProductionOrder;
import ru.mirea.production.order.dto.DateProposalRequest;
import ru.mirea.production.order.dto.DateResponseRequest;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

public interface PlanningService {
    ProductionOrder synchronizeOrder(int orderId);
    List<ProductionOrder> synchronizedOrders();
    ProductionPlanResponse recalculateOrder(int orderId,RecalculateOrderRequest request);

    ProductionOrder cancelOrder(int orderId);

    ProductionOrder respondToDate(int orderId, DateResponseRequest request);

    ProductionOrder proposeDate(int orderId,
            DateProposalRequest request);

    ProductionPlanResponse planOrder(int orderId);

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
