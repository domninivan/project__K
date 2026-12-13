package ru.mirea.production.planning.client;

import ru.mirea.production.planning.dto.request.GoRecalculateRequest;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import ru.mirea.production.planning.dto.request.PlanningRequest;
import ru.mirea.production.planning.dto.response.*;


import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import ru.mirea.production.equipment.dto.EquipmentDtos.*;

@Component
public class GoPlanningClientImpl implements GoPlanningClient {

    @Autowired
    @Qualifier("goRestClient")
    private RestClient restClient;

    @Override
    public ProductionPlanResponse createPlan(PlanningRequest request) {
        return restClient.post()
                .uri("/api/plans")
                .body(request)
                .retrieve()
                .body(ProductionPlanResponse.class);
    }

    @Override
    public ProductionPlanResponse getOrderPlan(int orderId) {
        return restClient.get()
                .uri("/api/plans/orders/{orderId}", orderId)
                .retrieve()
                .body(ProductionPlanResponse.class);
    }

    @Override
    public List<WorkCenterResponse> getWorkCenters() {
        return restClient.get()
                .uri("/api/work-centers")
                .retrieve()
                .body(
                        new ParameterizedTypeReference<List<WorkCenterResponse>>() {
                        }
                );
    }

    @Override
    public WorkCenterAvailabilityResponse getWorkCenterAvailability(
            int workCenterId,
            LocalDate from,
            LocalDate to
    ) {
        return restClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/work-centers/{id}/availability")
                        .queryParam("from", from)
                        .queryParam("to", to)
                        .build(workCenterId))
                .retrieve()
                .body(WorkCenterAvailabilityResponse.class);
    }

    @Override
    public ProductionScheduleResponse getSchedule(
            OffsetDateTime from,
            OffsetDateTime to
    ) {
        return restClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/schedule")
                        .queryParam("from", "{from}")
                        .queryParam("to", "{to}")
                        .build(java.util.Map.of(
                                "from", from.format(java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME),
                                "to", to.format(java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME))))
                .retrieve()
                .body(ProductionScheduleResponse.class);
    }

    @Override
    public PlanStatusResponse acceptPlan(int planId) {
        return restClient.post()
                .uri("/api/plans/{planId}/accept", planId)
                .retrieve()
                .body(PlanStatusResponse.class);
    }

    @Override
    public PlanStatusResponse rejectPlan(int planId) {
        return restClient.post()
                .uri("/api/plans/{planId}/reject", planId)
                .retrieve()
                .body(PlanStatusResponse.class);
    }

    @Override
    public PlanStatusResponse cancelOrderPlan(int orderId) {
        return restClient.post()
                .uri("/api/plans/orders/{orderId}/cancel", orderId)
                .retrieve()
                .body(PlanStatusResponse.class);
    }


    @Override public List<WorkCenterResponse> getAdminWorkCenters(boolean includeInactive) {
        return restClient.get().uri("/api/work-centers?includeInactive={all}", includeInactive).retrieve()
                .body(new ParameterizedTypeReference<List<WorkCenterResponse>>() {});
    }
    @Override public WorkCenterResponse getWorkCenter(int id) {
        return restClient.get().uri("/api/work-centers/{id}", id).retrieve().body(WorkCenterResponse.class);
    }
    @Override public WorkCenterResponse createWorkCenter(Create request) {
        return restClient.post().uri("/api/work-centers").body(request).retrieve().body(WorkCenterResponse.class);
    }
    @Override public WorkCenterResponse updateWorkCenter(int id, Update request) {
        return restClient.put().uri("/api/work-centers/{id}", id).body(request).retrieve().body(WorkCenterResponse.class);
    }
    @Override public WorkCenterResponse archiveWorkCenter(int id, Archive request) {
        return restClient.post().uri("/api/work-centers/{id}/archive", id).body(request).retrieve().body(WorkCenterResponse.class);
    }
    @Override public Calendar getWorkCenterCalendar(int id, LocalDate on) {
        return restClient.get().uri("/api/work-centers/{id}/schedule?on={on}", id, on).retrieve().body(Calendar.class);
    }
    @Override public Preview previewWorkCenterCalendar(int id, CalendarChange request) {
        return restClient.post().uri("/api/work-centers/{id}/schedule/preview", id).body(request).retrieve().body(Preview.class);
    }
    @Override public Applied applyWorkCenterCalendar(int id, CalendarChange request) {
        return restClient.put().uri("/api/work-centers/{id}/schedule", id).body(request).retrieve().body(Applied.class);
    }

    @Override public PlanObservation getPlanObservation(int orderId) {
        return restClient.get().uri("/api/plans/orders/{id}",orderId).retrieve().body(PlanObservation.class);
    }
    @Override public List<PlanChangeResponse> getPlanChanges(int planId) {
        return restClient.get().uri("/api/plans/{id}/changes",planId).retrieve().body(new ParameterizedTypeReference<List<PlanChangeResponse>>() {});
    }
    @Override public RecalculatedPlanResponse recalculatePlan(int orderId,GoRecalculateRequest request) {
        return restClient.post().uri("/api/plans/orders/{id}/recalculate",orderId).body(request).retrieve().body(RecalculatedPlanResponse.class);
    }
}
