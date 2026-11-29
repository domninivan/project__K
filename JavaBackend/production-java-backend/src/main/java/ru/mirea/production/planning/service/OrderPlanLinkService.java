package ru.mirea.production.planning.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import ru.mirea.production.order.dao.OrderRouteDAO;
import ru.mirea.production.order.exception.OrderNotFoundException;
import ru.mirea.production.planning.dto.response.*;
import ru.mirea.production.order.entity.ProductionOrder;
import ru.mirea.production.order.entity.enums.CalculationState;
import ru.mirea.production.order.entity.enums.StatusEnum;
import ru.mirea.production.security.CurrentActor;
import ru.mirea.production.user.entity.Role;
import ru.mirea.production.order.dto.DateProposalRequest;
import ru.mirea.production.order.entity.enums.DateProposalStatus;
import ru.mirea.production.planning.dto.enums.PlanStatus;
import java.time.*;
import java.util.Objects;

@Service
public class OrderPlanLinkService {
    private final OrderRouteDAO orders;

    public OrderPlanLinkService(OrderRouteDAO orders) {
        this.orders = orders;
    }

    @Transactional
    public ProductionOrder proposeDate(int orderId, DateProposalRequest request) {
        CurrentActor.require(Role.PLANNER);
        var order = orders.lockOrderWithProducts(orderId);
        if (order == null) throw new OrderNotFoundException("Заказ не найден");
        if (order.getClientId() == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "У заказа не назначен клиент");
        }
        if ((order.getStatus() != StatusEnum.NEW && order.getStatus() != StatusEnum.READY_FOR_PLANNING)
                || order.getCalculationState() != CalculationState.LINKED
                || order.getPlanStatus() != PlanStatus.PROPOSED
                || !Objects.equals(order.getPlanId(), request.planId()) || order.getPlannedFinishAt() == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Предложить срок можно только для текущего рассчитанного черновика");
        }
        String comment = request.comment() == null ? "" : request.comment().trim();
        if (Objects.equals(order.getProposalPlanId(), request.planId())) {
            if (Objects.equals(comment, order.getProposalComment())) return order;
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Предложение этого плана уже сохранено и не может быть изменено");
        }
        if (order.getProposalStatus() == DateProposalStatus.PENDING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Предыдущее предложение ещё ожидает ответа");
        }
        LocalDate date = order.getPlannedFinishAt().atZoneSameInstant(ZoneId.of("Europe/Moscow")).toLocalDate();
        if (date.isBefore(LocalDate.now(ZoneId.of("Europe/Moscow")))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Прогноз плана уже в прошлом; предложение срока недоступно");
        }
        order.proposeDate(request.planId(), date, comment, OffsetDateTime.now(ZoneOffset.UTC));
        return order;
    }

    @Transactional
    public boolean begin(int orderId) {
        CurrentActor.require(Role.PLANNER);
        var state = locked(orderId);
        if (state.getCalculationState() == CalculationState.UNKNOWN) return false;
        if (state.getCalculationState() != CalculationState.NOT_CALCULATED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Расчёт уже выполняется или заказ уже связан с планом Go");
        }
        if (state.getStatus() != StatusEnum.NEW && state.getStatus() != StatusEnum.READY_FOR_PLANNING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Расчёт недоступен в текущем состоянии заказа");
        }
        state.setCalculationState(CalculationState.CALCULATING);
        return true;
    }

    @Transactional
    public void notSentOrRejected(int orderId) {
        var state = locked(orderId);
        if (state.getCalculationState() == CalculationState.CALCULATING) {
            state.setCalculationState(CalculationState.NOT_CALCULATED);
        }
    }

    @Transactional
    public void uncertain(int orderId) {
        var state = locked(orderId);
        if (state.getCalculationState() == CalculationState.CALCULATING) {
            state.setCalculationState(CalculationState.UNKNOWN);
        }
    }

    @Transactional
    public void link(int orderId, ProductionPlanResponse plan) {
        if (plan == null || !Integer.valueOf(orderId).equals(plan.orderId())
                || plan.planId() == null || plan.planId() <= 0 || plan.status() == null) {
            throw new IllegalStateException("Go returned an invalid plan identity");
        }
        var state = locked(orderId);
        if (state.getPlanId() != null && !state.getPlanId().equals(plan.planId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Go вернул другой план для уже связанного заказа");
        }
        state.linkPlan(plan.planId(), plan.status(), plan.plannedFinishAt());
    }

    @Transactional
    public void observeStatus(PlanStatusResponse response) {
        if (response == null || response.orderId() == null || response.planId() == null || response.status() == null) {
            throw new IllegalStateException("Go returned an invalid plan status");
        }
        var state = orders.lockOrder(response.orderId());
        if (state == null) return;
        if (response.planId().equals(state.getPlanId())) {
            state.linkPlan(response.planId(), response.status(), state.getPlannedFinishAt());
        }
    }

    private ProductionOrder locked(int orderId) {
        var order = orders.lockOrder(orderId);
        if (order == null) throw new OrderNotFoundException("Заказ не найден");
        return order;
    }
}
