package ru.mirea.production.planning.service;

import ru.mirea.production.planning.dto.request.RecalculateOrderRequest;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import ru.mirea.production.planning.client.GoPlanningClient;
import ru.mirea.production.planning.dto.response.*;
import ru.mirea.production.order.entity.ProductionOrder;
import ru.mirea.production.order.dto.DateProposalRequest;
import ru.mirea.production.order.dto.DateResponseRequest;
import ru.mirea.production.order.entity.enums.CalculationState;
import ru.mirea.production.order.entity.enums.StatusEnum;
import ru.mirea.production.security.CurrentActor;
import ru.mirea.production.user.entity.Role;
import ru.mirea.production.order.service.ProductionOrderService;
import ru.mirea.production.planning.dto.enums.PlanStatus;
import ru.mirea.production.planning.service.OrderPlanLinkService.AcceptanceContext;
import ru.mirea.production.planning.exception.*;

import java.time.LocalDate;
import java.time.OffsetDateTime;

import java.util.List;
import java.util.function.Supplier;

@Service
public class PlanningServiceImpl implements PlanningService {

    @Autowired
    private GoPlanningClient goPlanningClient;

    @Autowired
    private OrderRouteService routes;

    @Autowired
    private OrderPlanLinkService links;

    @Autowired
    private ProductionOrderService orders;

    @Override
    public ProductionOrder synchronizeOrder(int orderId) {
        var order=orders.getOrderById(orderId); // authorize ownership before contacting Go
        if(order.getPlanId()==null || order.getStatus()==StatusEnum.CANCELLED) return order;
        return executeGoRequest(() -> {
            PlanObservation remote=goPlanningClient.getPlanObservation(orderId);
            if(remote==null || !Integer.valueOf(orderId).equals(remote.orderId()) || remote.planId()==null || remote.planId()<=0 || remote.status()==null)
                throw new GoServiceException("Go вернул некорректную связь плана");
            var changes=remote.status()==PlanStatus.INVALIDATED?goPlanningClient.getPlanChanges(remote.planId()):List.<PlanChangeResponse>of();
            if(changes==null) throw new GoServiceException("Go не вернул журнал изменений плана");
            links.observePlan(orderId,order.getPlanId(),remote,changes);
            return orders.getOrderById(orderId);
        });
    }

    @Override
    public List<ProductionOrder> synchronizedOrders() {
        var visible=orders.getAllOrders();
        return visible.stream().map(order -> order.getPlanId()==null || order.getStatus()==StatusEnum.CANCELLED
                ?order:synchronizeOrder(order.getId())).toList();
    }

    @Override
    public ProductionPlanResponse recalculateOrder(int orderId,RecalculateOrderRequest request) {
        CurrentActor.require(Role.PLANNER);
        synchronizeOrder(orderId);
        var order=orders.getOrderById(orderId);
        if(!request.commandId().equals(order.getRecalculationCommandId()) && order.getPlanStatus()!=PlanStatus.INVALIDATED)
            throw new GoConflictException("Пересчитать можно только недействительный план");
        var route=request.commandId().equals(order.getRecalculationCommandId()) ? null : routes.preparePlan(orderId);
        var command=links.beginRecalculation(orderId,request,route);
        return executeGoRequest(() -> {
            RecalculatedPlanResponse result;
            try {
                result=goPlanningClient.recalculatePlan(orderId,command);
            } catch(HttpClientErrorException ex) {
                int status=ex.getStatusCode().value();
                links.failRecalculation(orderId,command.commandId(),status==400 || status==404 || status==409);
                throw ex;
            } catch(RuntimeException ex) {
                links.failRecalculation(orderId,command.commandId(),false);throw ex;
            }
            try { links.completeRecalculation(orderId,command,result); }
            catch(RuntimeException ex) { links.failRecalculation(orderId,command.commandId(),false);throw ex; }
            return result.plan();
        });
    }

    @Override
    public ProductionOrder cancelOrder(int orderId) {
        var order = orders.prepareCancellation(orderId);
        if (order.getStatus() == StatusEnum.CANCELLED) return order;
        executeGoRequest(() -> {
            cancelGoPlan(order);
            return null;
        });
        return orders.getOrderById(orderId);
    }

    private void cancelGoPlan(ProductionOrder order) {
        ProductionPlanResponse remote;
        try { remote = goPlanningClient.getOrderPlan(order.getId()); }
        catch (HttpClientErrorException.NotFound missing) {
            if (order.getPlanId() != null) throw new GoConflictException("Связанный план Go не найден; отмена не подтверждена");
            links.completeCancellation(order.getId(), null, null);
            return;
        }
        validateCancellationPlan(order, remote);
        if (inactive(remote.status())) {
            links.completeCancellation(order.getId(), observedStatus(remote), remote.plannedFinishAt());
            return;
        }
        PlanStatusResponse response;
        try {
            response = goPlanningClient.cancelOrderPlan(order.getId());
            if (response == null || !remote.planId().equals(response.planId())
                    || !order.getId().equals(response.orderId()) || response.status() != PlanStatus.CANCELLED) {
                throw new GoServiceException("Go не подтвердил отмену текущего плана");
            }
        } catch (RuntimeException original) {
            try {
                var recovered = goPlanningClient.getOrderPlan(order.getId());
                validateCancellationPlan(order, recovered);
                if (inactive(recovered.status())) {
                    links.completeCancellation(order.getId(), observedStatus(recovered), recovered.plannedFinishAt());
                    return;
                }
            } catch (RuntimeException recoveryFailure) { original.addSuppressed(recoveryFailure); }
            throw original;
        }
        links.completeCancellation(order.getId(), response, remote.plannedFinishAt());
    }

    private boolean inactive(PlanStatus status) {
        return status == PlanStatus.CANCELLED || status == PlanStatus.REJECTED || status==PlanStatus.INVALIDATED;
    }

    private void validateCancellationPlan(ProductionOrder order, ProductionPlanResponse plan) {
        if (plan == null || !order.getId().equals(plan.orderId()) || plan.planId() == null || plan.planId() <= 0
                || plan.status() == null || (order.getPlanId() != null && !order.getPlanId().equals(plan.planId()))) {
            throw new GoConflictException("Go вернул другой план; отмена не подтверждена");
        }
    }

    @Override
    public ProductionOrder respondToDate(int orderId, DateResponseRequest request) {
        CurrentActor.require(Role.MANAGER);
        synchronizeOrder(orderId);
        var order = orders.respondToDate(orderId, request);
        if (!request.accepted() && !(order.getPlanStatus() == PlanStatus.REJECTED
                && order.getCalculationState() != CalculationState.LINKED)) {
            executeGoRequest(() -> rejectClientPlan(orderId, request.planId()));
            order = orders.getOrderById(orderId);
        }
        return order;
    }

    private PlanStatusResponse rejectClientPlan(int orderId, int planId) {
        links.prepareClientRejection(orderId, planId);
        var remote = goPlanningClient.getOrderPlan(orderId);
        validateRejectionPlan(orderId, planId, remote);
        if (remote.status() == PlanStatus.REJECTED) {
            var result = observedStatus(remote);
            links.completeClientRejection(orderId, planId, result);
            return result;
        }
        if (remote.status() != PlanStatus.PROPOSED) throw new GoConflictException("План Go недоступен для отклонения");
        PlanStatusResponse response;
        try {
            response = goPlanningClient.rejectPlan(planId);
            if (response == null || !Integer.valueOf(planId).equals(response.planId())
                    || !Integer.valueOf(orderId).equals(response.orderId()) || response.status() != PlanStatus.REJECTED) {
                throw new GoServiceException("Go не подтвердил отклонение указанного плана");
            }
        } catch (RuntimeException original) {
            try {
                var recovered = goPlanningClient.getOrderPlan(orderId);
                validateRejectionPlan(orderId, planId, recovered);
                if (recovered.status() == PlanStatus.REJECTED) {
                    var result = observedStatus(recovered);
                    links.completeClientRejection(orderId, planId, result);
                    return result;
                }
            } catch (RuntimeException recoveryFailure) { original.addSuppressed(recoveryFailure); }
            throw original;
        }
        links.completeClientRejection(orderId, planId, response);
        return response;
    }

    private void validateRejectionPlan(int orderId, int planId, ProductionPlanResponse plan) {
        if (plan == null || !Integer.valueOf(orderId).equals(plan.orderId())
                || !Integer.valueOf(planId).equals(plan.planId()) || plan.status() == null) {
            throw new GoConflictException("Go вернул другой план; отклонение не выполнено");
        }
    }

    @Override
    public ProductionOrder proposeDate(int orderId,
            DateProposalRequest request) {
        CurrentActor.require(Role.PLANNER);
        synchronizeOrder(orderId);
        return links.proposeDate(orderId, request);
    }

    private <T> T executeGoRequest(Supplier<T> request) {
        try {
            return request.get();

        } catch (HttpClientErrorException.BadRequest ex) {
            throw new GoBadRequestException(
                    "Сервис планирования отклонил переданные данные"
            );

        } catch (HttpClientErrorException.NotFound ex) {
            throw new GoResourceNotFoundException(
                    "Запрашиваемые данные в сервисе планирования не найдены"
            );

        } catch (HttpClientErrorException.Conflict ex) {
            throw new GoConflictException(
                    "Операция не может быть выполнена в текущем состоянии"
            );

        } catch (ResourceAccessException ex) {
            throw new GoServiceUnavailableException();

        } catch (HttpServerErrorException ex) {
            throw new GoServiceException(
                    "Внутренняя ошибка сервиса планирования"
            );

        } catch (HttpClientErrorException ex) {
            throw new GoServiceException(
                    "Сервис планирования вернул неожиданную ошибку"
            );
        } catch (org.springframework.web.client.RestClientException ex) {
            throw new GoServiceException("Сервис планирования вернул нечитаемый ответ");
        }
    }

    @Override
    public ProductionPlanResponse planOrder(int orderId) {
        CurrentActor.require(Role.PLANNER);
        var previous=orders.getOrderById(orderId);
        var order=synchronizeOrder(orderId);
        if(previous.getCalculationState()==CalculationState.UNKNOWN && order.getCalculationState()==CalculationState.LINKED)
            return getOrderPlan(orderId);
        if(order.getPlanStatus()==PlanStatus.INVALIDATED) throw new GoConflictException("Недействительный план требует команды пересчёта");
        return executeGoRequest(() -> calculatePlan(orderId));
    }


    private ProductionPlanResponse calculatePlan(int orderId) {
        var request = routes.preparePlan(orderId);
        boolean send = links.begin(orderId);
        Integer previousPlanId = links.rejectedPlanId(orderId);
        if (!send) {
            try { return readNewPlan(orderId, previousPlanId); }
            catch (HttpClientErrorException.NotFound missing) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Результат предыдущего расчёта пока неизвестен. Новый расчёт не отправлен; проверьте план позже");
            }
        }

        try { return readNewPlan(orderId, previousPlanId); }
        catch (HttpClientErrorException.NotFound missing) {}
        catch (RuntimeException failure) {
            links.notSentOrRejected(orderId);
            throw failure;
        }

        ProductionPlanResponse plan;
        try { plan = goPlanningClient.createPlan(request); }
        catch (HttpClientErrorException rejected) {
            int status = rejected.getStatusCode().value();
            if (status == 400 || status == 409) {
                links.notSentOrRejected(orderId);
                throw rejected;
            }
            return recoverPlan(orderId, previousPlanId, rejected);
        }
        catch (RuntimeException uncertain) {
            return recoverPlan(orderId, previousPlanId, uncertain);
        }
        try {
            if (previousPlanId != null && previousPlanId.equals(plan.planId())) {
                throw new IllegalStateException("Go returned the previous plan as a new calculation");
            }
            links.link(orderId, plan);
            return plan;
        } catch (RuntimeException uncertain) {
            return recoverPlan(orderId, previousPlanId, uncertain);
        }
    }

    private ProductionPlanResponse readAndLinkPlan(int orderId) {
        var order=synchronizeOrder(orderId);
        var plan = goPlanningClient.getOrderPlan(orderId);
        if(plan.status()==PlanStatus.INVALIDATED && order.getPlanStatus()!=PlanStatus.INVALIDATED && order.getPlanId()!=null)
            links.observePlan(orderId,order.getPlanId(),new PlanObservation(plan.planId(),plan.orderId(),plan.status(),plan.plannedFinishAt(),null),goPlanningClient.getPlanChanges(plan.planId()));
        links.link(orderId, plan);
        return plan;
    }

    private ProductionPlanResponse readNewPlan(int orderId, Integer previousPlanId) {
        var plan = goPlanningClient.getOrderPlan(orderId);
        if (previousPlanId != null && previousPlanId.equals(plan.planId())) {
            if (plan.status() != PlanStatus.REJECTED) {
                throw new GoConflictException("Предыдущий план Go не отклонён; повторный расчёт заблокирован");
            }
            throw HttpClientErrorException.create(HttpStatus.NOT_FOUND, "New calculation is not visible yet", null, null, null);
        }
        links.link(orderId, plan);
        return plan;
    }

    private ProductionPlanResponse recoverPlan(int orderId, Integer previousPlanId, RuntimeException original) {
        links.uncertain(orderId);
        try { return readNewPlan(orderId, previousPlanId); }
        catch (RuntimeException recoveryFailure) {
            original.addSuppressed(recoveryFailure);
            throw original;
        }
    }

    @Override
    public ProductionPlanResponse getOrderPlan(int orderId) {
        try {
            return readAndLinkPlan(orderId);

        } catch (HttpClientErrorException.NotFound ex) {
            throw new ProductionPlanNotFoundException(orderId);

        } catch (HttpClientErrorException.BadRequest ex) {
            throw new GoBadRequestException(
                    "Некорректный идентификатор заказа"
            );

        } catch (HttpClientErrorException.Conflict ex) {
            throw new GoConflictException(
                    "Невозможно получить производственный план"
            );

        } catch (ResourceAccessException ex) {
            throw new GoServiceUnavailableException();

        } catch (HttpServerErrorException ex) {
            throw new GoServiceException(
                    "Внутренняя ошибка сервиса планирования"
            );

        } catch (HttpClientErrorException ex) {
            throw new GoServiceException(
                    "Сервис планирования вернул неожиданную ошибку"
            );
        } catch (org.springframework.web.client.RestClientException ex) {
            throw new GoServiceException("Сервис планирования вернул нечитаемый ответ");
        }
    }

    @Override
    public List<WorkCenterResponse> getWorkCenters() {
        return executeGoRequest(
                goPlanningClient::getWorkCenters
        );
    }

    @Override
    public WorkCenterAvailabilityResponse getWorkCenterAvailability(
            int workCenterId,
            LocalDate from,
            LocalDate to
    ) {
        return executeGoRequest(
                () -> goPlanningClient.getWorkCenterAvailability(
                        workCenterId,
                        from,
                        to
                )
        );
    }

    @Override
    public ProductionScheduleResponse getSchedule(
            OffsetDateTime from,
            OffsetDateTime to
    ) {
        return executeGoRequest(
                () -> goPlanningClient.getSchedule(
                        from,
                        to
                )
        );
    }

    @Override
    public PlanStatusResponse acceptPlan(int planId) {
        return executeGoRequest(() -> approvePlan(planId));
    }

    private PlanStatusResponse approvePlan(int planId) {
        var initial = links.prepareAcceptance(planId);
        synchronizeOrder(initial.orderId());
        var context = links.prepareAcceptance(planId);
        var remote = goPlanningClient.getOrderPlan(context.orderId());
        validateApprovalPlan(context, remote);
        if (remote.status() == PlanStatus.ACCEPTED) {
            return finishRecoveredApproval(context, remote);
        }
        if (remote.status() != PlanStatus.PROPOSED) {
            links.observeStatus(observedStatus(remote));
            throw new GoConflictException("План Go больше не доступен для утверждения");
        }

        PlanStatusResponse response;
        try {
            response = goPlanningClient.acceptPlan(planId);
            if (response == null || !Integer.valueOf(planId).equals(response.planId())
                    || !Integer.valueOf(context.orderId()).equals(response.orderId()) || response.status() != PlanStatus.ACCEPTED) {
                throw new GoServiceException("Go не подтвердил утверждение указанного плана");
            }
        } catch (RuntimeException original) {
            try {
                var recovered = goPlanningClient.getOrderPlan(context.orderId());
                validateApprovalPlan(context, recovered);
                if (recovered.status() == PlanStatus.ACCEPTED) return finishRecoveredApproval(context, recovered);
                if (recovered.status() != PlanStatus.PROPOSED) links.observeStatus(observedStatus(recovered));
            } catch (RuntimeException recoveryFailure) {
                original.addSuppressed(recoveryFailure);
            }
            throw original;
        }
        // If this transaction fails, a repeated command will read ACCEPTED from Go and finish locally.
        links.completeAcceptance(context, response);
        return response;
    }

    private void validateApprovalPlan(AcceptanceContext context, ProductionPlanResponse plan) {
        if (plan == null || !Integer.valueOf(context.planId()).equals(plan.planId())
                || !Integer.valueOf(context.orderId()).equals(plan.orderId()) || plan.status() == null) {
            throw new GoConflictException("Go вернул другой план; утверждение не выполнено");
        }
        if (plan.plannedFinishAt() == null || !context.agreedDate().equals(
                plan.plannedFinishAt().atZoneSameInstant(java.time.ZoneId.of("Europe/Moscow")).toLocalDate())) {
            throw new GoConflictException("Прогноз Go не совпадает с датой, принятой клиентом");
        }
    }

    private PlanStatusResponse finishRecoveredApproval(AcceptanceContext context, ProductionPlanResponse plan) {
        var response = observedStatus(plan);
        links.completeAcceptance(context, response);
        return response;
    }

    private PlanStatusResponse observedStatus(ProductionPlanResponse plan) {
        // The full GET response has no updatedAt; do not invent a Go transition timestamp.
        return new PlanStatusResponse(plan.planId(), plan.orderId(), plan.status(), null);
    }

    @Override
    public PlanStatusResponse rejectPlan(int planId) {
        var response = executeGoRequest(
                () -> goPlanningClient.rejectPlan(planId)
        );
        links.observeStatus(response);
        return response;
    }

    @Override
    public PlanStatusResponse cancelOrderPlan(int orderId) {
        CurrentActor.require(Role.PLANNER);
        var order = orders.getOrderById(orderId);
        if (order.getPlanId() == null) throw new GoResourceNotFoundException("У заказа нет связанного плана Go");
        var cancelled = cancelOrder(orderId);
        // This endpoint returns plan status; the order result is available through GET /api/orders/{id}.
        return new PlanStatusResponse(cancelled.getPlanId(), orderId, cancelled.getPlanStatus(), null);
    }
}
