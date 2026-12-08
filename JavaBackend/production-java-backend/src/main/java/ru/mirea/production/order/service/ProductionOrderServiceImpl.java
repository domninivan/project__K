package ru.mirea.production.order.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.mirea.production.order.dao.ProductionOrderDAO;
import ru.mirea.production.order.dto.ProductionOrderRequestDTO;
import ru.mirea.production.order.entity.ProductionOrderItem;
import ru.mirea.production.order.entity.ProductionOrder;
import ru.mirea.production.order.entity.enums.StatusEnum;
import ru.mirea.production.order.entity.enums.CalculationState;
import ru.mirea.production.order.entity.enums.DateProposalStatus;
import ru.mirea.production.order.entity.enums.CancellationState;
import ru.mirea.production.order.dto.DateResponseRequest;
import ru.mirea.production.order.dao.OrderRouteDAO;
import ru.mirea.production.planning.dto.enums.PlanStatus;
import java.time.*;
import ru.mirea.production.order.exception.OrderNotFoundException;
import ru.mirea.production.product.entity.Product;
import ru.mirea.production.product.service.ProductService;

import java.util.*;
import ru.mirea.production.security.CurrentActor;
import ru.mirea.production.user.entity.Role;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@Service
public class ProductionOrderServiceImpl implements ProductionOrderService{

    @Autowired
    private ProductionOrderDAO productionOrderDAO;

    @Autowired
    private ProductService productService;

    @Autowired
    private OrderRouteDAO orderRoutes;

    @Override
    @Transactional
    public ProductionOrder respondToDate(int id, DateResponseRequest request) {
        var actor = CurrentActor.require(Role.MANAGER);
        var order = orderRoutes.lockOrderWithProducts(id);
        if (order == null || !Objects.equals(order.getManagerId(), actor.getId())) {
            throw new OrderNotFoundException("Заказ не найден");
        }
        if (order.getCancellationState() != CancellationState.NONE || order.getStatus() == StatusEnum.CANCELLED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Заказ отменяется или уже отменён");
        }
        if (!Objects.equals(order.getPlanId(), request.planId())
                || !Objects.equals(order.getProposalPlanId(), request.planId())
                || order.getProposalStatus() == DateProposalStatus.NONE) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Предложение отсутствует или относится к другому плану");
        }
        String comment = request.comment() == null ? "" : request.comment().trim();
        if (order.getProposalStatus() != DateProposalStatus.PENDING) {
            boolean wasAccepted = order.getProposalStatus() == DateProposalStatus.ACCEPTED;
            if (wasAccepted == request.accepted() && Objects.equals(comment, order.getClientResponse())) return order;
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ответ уже сохранён и не может быть изменён");
        }
        if ((order.getStatus() != StatusEnum.NEW && order.getStatus() != StatusEnum.READY_FOR_PLANNING)
                || order.getCalculationState() != CalculationState.LINKED
                || order.getPlanStatus() != PlanStatus.PROPOSED
                || order.getProposedDate().isBefore(LocalDate.now(ZoneId.of("Europe/Moscow")))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Предложение больше недоступно для ответа");
        }
        order.respondToDate(request.accepted(), comment, OffsetDateTime.now(ZoneOffset.UTC));
        return order;
    }

    @Override
    @Transactional
    public ProductionOrder createOrder(ProductionOrderRequestDTO orderDTO){
        var actor = CurrentActor.require(Role.MANAGER);
        ProductionOrder order =
                new ProductionOrder(orderDTO.dueDate(), orderDTO.comment());
        order.setManagerId(actor.getId());
        order.setCustomer(orderDTO.customer());
        order.setManagerName(actor.getFullName());

        Map<Integer, Integer> productQuantities = new TreeMap<>();
        for(var item: orderDTO.items()){
            productQuantities.merge(item.productId(), item.quantity(), Integer::sum);
        }

        for(var entry: productQuantities.entrySet()){
            Product product = productService.getOrderableProduct(entry.getKey());
            order.addItem(new ProductionOrderItem(entry.getValue(), product));
        }

        return productionOrderDAO.saveOrder(order);
    }

    @Override
    @Transactional(readOnly = true)
    public ProductionOrder getOrderById(int id) {
        var actor = CurrentActor.require(Role.MANAGER, Role.PLANNER);
        ProductionOrder productionOrder = actor.getRole() == Role.PLANNER
                ? productionOrderDAO.getOrderById(id)
                : productionOrderDAO.getOrderByIdAndManagerId(id, actor.getId());
        if (productionOrder == null) {
            throw new OrderNotFoundException(
                    "Заказ с ID = " + id + " не найден"
            );
        }
        return productionOrder;
    }

    @Override
    @Transactional(readOnly = true)
    public List<ProductionOrder> getAllOrders() {
        var actor = CurrentActor.require(Role.MANAGER, Role.PLANNER);
        return actor.getRole() == Role.PLANNER ? productionOrderDAO.getAllOrders()
                : productionOrderDAO.getOrdersByManagerId(actor.getId());
    }

    @Override
    @Transactional
    public ProductionOrder prepareCancellation(int id) {
        var actor = CurrentActor.require(Role.MANAGER, Role.PLANNER);
        ProductionOrder productionOrder = orderRoutes.lockOrderWithProducts(id);
        if (productionOrder == null || (actor.getRole() == Role.MANAGER && !Objects.equals(productionOrder.getManagerId(), actor.getId()))) {
            throw new OrderNotFoundException("Заказ не найден");
        }

        if (productionOrder.getStatus() == StatusEnum.CANCELLED) {
            return productionOrder;
        }

        if (actor.getRole() == Role.MANAGER
                && (productionOrder.getProposalStatus() == DateProposalStatus.ACCEPTED
                    || productionOrder.getAgreedDate() != null
                    || productionOrder.getStatus() == StatusEnum.PLANNED
                    || productionOrder.getPlanStatus() == PlanStatus.ACCEPTED)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "После согласования срока клиент не может отменить заказ");
        }

        if ((productionOrder.getStatus() != StatusEnum.NEW && productionOrder.getStatus() != StatusEnum.READY_FOR_PLANNING
                && productionOrder.getStatus() != StatusEnum.PLAN_PROPOSED && productionOrder.getStatus() != StatusEnum.PLANNED)
                || productionOrder.getCalculationState() == CalculationState.CALCULATING
                || productionOrder.getCalculationState() == CalculationState.UNKNOWN) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Отмена недоступна после начала производства или до выяснения результата расчёта");
        }

        productionOrder.setCancellationState(CancellationState.PENDING);
        return productionOrder;
    }

}
