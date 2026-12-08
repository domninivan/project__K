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
import ru.mirea.production.order.entity.enums.CancellationState;
import ru.mirea.production.planning.dto.enums.PlanStatus;
import java.time.*;
import java.util.Objects;

@Service
public class OrderPlanLinkService {
    private final OrderRouteDAO orders;

    public OrderPlanLinkService(OrderRouteDAO orders) {
        this.orders = orders;
    }

    public record AcceptanceContext(int orderId, int planId, LocalDate agreedDate) {}

    @Transactional
    public void completeCancellation(int orderId, PlanStatusResponse plan, OffsetDateTime finish) {
        var actor = CurrentActor.require(Role.MANAGER, Role.PLANNER);
        var order = locked(orderId);
        if (actor.getRole() == Role.MANAGER && !Objects.equals(order.getManagerId(), actor.getId())) {
            throw new OrderNotFoundException("Заказ не найден");
        }
        if (order.getStatus() == StatusEnum.CANCELLED) return;
        if (order.getCancellationState() != CancellationState.PENDING
                || (order.getStatus() != StatusEnum.NEW && order.getStatus() != StatusEnum.READY_FOR_PLANNING
                    && order.getStatus() != StatusEnum.PLAN_PROPOSED && order.getStatus() != StatusEnum.PLANNED)
                || order.getCalculationState() == CalculationState.CALCULATING
                || order.getCalculationState() == CalculationState.UNKNOWN) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Отмена заказа не запрошена");
        }
        if (plan == null) {
            if (order.getPlanId() != null || order.getCalculationState() != CalculationState.NOT_CALCULATED) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Не подтверждено отсутствие активного плана Go");
            }
        } else {
            if (!Integer.valueOf(orderId).equals(plan.orderId()) || plan.planId() == null || plan.planId() <= 0
                    || (order.getPlanId() != null && !order.getPlanId().equals(plan.planId()))
                    || (plan.status() != PlanStatus.CANCELLED && plan.status() != PlanStatus.REJECTED)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Go не подтвердил освобождение текущего плана");
            }
            order.linkPlan(plan.planId(), plan.status(), finish);
        }
        order.setStatus(StatusEnum.CANCELLED);
        order.setCancellationState(CancellationState.COMPLETED);
    }

    @Transactional
    public void prepareClientRejection(int orderId, int planId) {
        requireClientRejection(locked(orderId), planId);
    }

    @Transactional
    public void completeClientRejection(int orderId, int planId, PlanStatusResponse response) {
        var order = locked(orderId);
        requireClientRejection(order, planId);
        if (response == null || !Integer.valueOf(orderId).equals(response.orderId())
                || !Integer.valueOf(planId).equals(response.planId()) || response.status() != PlanStatus.REJECTED) {
            throw new IllegalStateException("Go did not confirm rejection of the expected plan");
        }
        // A repeated response must not reset an already claimed recalculation.
        if (order.getPlanStatus() == PlanStatus.REJECTED && order.getCalculationState() != CalculationState.LINKED) return;
        order.linkPlan(planId, PlanStatus.REJECTED, order.getPlannedFinishAt());
        order.setCalculationState(CalculationState.NOT_CALCULATED);
    }

    private void requireClientRejection(ProductionOrder order, int planId) {
        var actor = CurrentActor.require(Role.MANAGER);
        if (!Objects.equals(order.getManagerId(), actor.getId())) throw new OrderNotFoundException("Заказ не найден");
        if (order.getCancellationState() != CancellationState.NONE
                || !Integer.valueOf(planId).equals(order.getPlanId())
                || !Integer.valueOf(planId).equals(order.getProposalPlanId())
                || order.getProposalStatus() != DateProposalStatus.REJECTED
                || (order.getPlanStatus() != PlanStatus.PROPOSED && order.getPlanStatus() != PlanStatus.REJECTED)
                || (order.getStatus() != StatusEnum.NEW && order.getStatus() != StatusEnum.READY_FOR_PLANNING)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Отказ не относится к текущему доступному черновику");
        }
    }

    @Transactional
    public Integer rejectedPlanId(int orderId) {
        CurrentActor.require(Role.PLANNER);
        var order = locked(orderId);
        return order.getPlanStatus() == PlanStatus.REJECTED
                && order.getProposalStatus() == DateProposalStatus.REJECTED
                && Objects.equals(order.getPlanId(), order.getProposalPlanId()) ? order.getPlanId() : null;
    }

    @Transactional
    public AcceptanceContext prepareAcceptance(int planId) {
        CurrentActor.require(Role.PLANNER);
        Integer orderId = orders.findOrderIdByPlanId(planId);
        if (orderId == null) throw new OrderNotFoundException("Заказ для указанного плана не найден");
        var order = locked(orderId);
        requireAcceptedProposal(order, planId);
        return new AcceptanceContext(orderId, planId, order.getAgreedDate());
    }

    @Transactional
    public void completeAcceptance(AcceptanceContext context, PlanStatusResponse response) {
        CurrentActor.require(Role.PLANNER);
        if (response == null || !Integer.valueOf(context.orderId()).equals(response.orderId())
                || !Integer.valueOf(context.planId()).equals(response.planId()) || response.status() != PlanStatus.ACCEPTED) {
            throw new IllegalStateException("Go did not confirm acceptance of the expected plan");
        }
        var order = locked(context.orderId());
        requireAcceptedProposal(order, context.planId());
        if (!Objects.equals(order.getAgreedDate(), context.agreedDate())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Согласованный срок изменился во время утверждения");
        }
        order.linkPlan(context.planId(), PlanStatus.ACCEPTED, order.getPlannedFinishAt());
        order.setStatus(StatusEnum.PLANNED);
    }

    private void requireAcceptedProposal(ProductionOrder order, int planId) {
        if (order.getCancellationState() != CancellationState.NONE || order.getCalculationState() != CalculationState.LINKED
                || !Integer.valueOf(planId).equals(order.getPlanId())
                || !Integer.valueOf(planId).equals(order.getProposalPlanId())
                || order.getProposalStatus() != DateProposalStatus.ACCEPTED
                || order.getAgreedDate() == null || !order.getAgreedDate().equals(order.getProposedDate())
                || (order.getPlanStatus() != PlanStatus.PROPOSED && order.getPlanStatus() != PlanStatus.ACCEPTED)
                || (order.getStatus() != StatusEnum.NEW && order.getStatus() != StatusEnum.READY_FOR_PLANNING
                    && order.getStatus() != StatusEnum.PLAN_PROPOSED && order.getStatus() != StatusEnum.PLANNED)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Утверждение доступно только для текущего плана с принятым клиентом сроком");
        }
    }

    @Transactional
    public ProductionOrder proposeDate(int orderId, DateProposalRequest request) {
        CurrentActor.require(Role.PLANNER);
        var order = orders.lockOrderWithProducts(orderId);
        if (order == null) throw new OrderNotFoundException("Заказ не найден");
        if (order.getManagerId() == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "У заказа не назначен клиент");
        }
        if (order.getCancellationState() != CancellationState.NONE
                || (order.getStatus() != StatusEnum.NEW && order.getStatus() != StatusEnum.READY_FOR_PLANNING)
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
        if (state.getCancellationState() != CancellationState.NONE) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Заказ отменяется или уже отменён");
        }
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
        // A delayed GET must not overwrite the result of cancellation.
        if (state.getCancellationState() != CancellationState.NONE || state.getStatus() == StatusEnum.CANCELLED) return;
        Integer linkedOrderId = orders.findOrderIdByPlanId(plan.planId());
        if (linkedOrderId != null && linkedOrderId != orderId) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "План уже связан с другим заказом. Требуется сверка сохранённых связей с Go");
        }
        if (state.getPlanStatus() == PlanStatus.REJECTED
                && state.getProposalStatus() == DateProposalStatus.REJECTED
                && Objects.equals(state.getPlanId(), state.getProposalPlanId())) {
            // The last rejected plan remains visible until a new result is confirmed.
            if (Objects.equals(state.getPlanId(), plan.planId())) return;
            if ((state.getCalculationState() != CalculationState.CALCULATING
                    && state.getCalculationState() != CalculationState.UNKNOWN) || plan.planId() <= state.getPlanId()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Новый расчёт не запущен или Go вернул устаревший план");
            }
            state.linkPlan(plan.planId(), plan.status(), plan.plannedFinishAt());
            return;
        }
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
        if (state.getCancellationState() != CancellationState.NONE || state.getStatus() == StatusEnum.CANCELLED) return;
        if (response.planId().equals(state.getPlanId())) {
            if (state.getPlanStatus() == PlanStatus.REJECTED && state.getProposalStatus() == DateProposalStatus.REJECTED
                    && state.getCalculationState() != CalculationState.LINKED) return;
            state.linkPlan(response.planId(), response.status(), state.getPlannedFinishAt());
        }
    }

    private ProductionOrder locked(int orderId) {
        var order = orders.lockOrder(orderId);
        if (order == null) throw new OrderNotFoundException("Заказ не найден");
        return order;
    }
}
