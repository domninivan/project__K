package ru.mirea.production.order.mapper;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import ru.mirea.production.order.dto.ProductionOrderItemResponseDTO;
import ru.mirea.production.order.dto.ProductionOrderResponseDTO;
import ru.mirea.production.order.entity.ProductionOrder;
import ru.mirea.production.order.entity.ProductionOrderItem;

import java.util.List;
import ru.mirea.production.order.entity.enums.CalculationState;
import ru.mirea.production.order.entity.enums.StatusEnum;
import ru.mirea.production.order.entity.enums.CancellationState;
import ru.mirea.production.security.CurrentActor;
import ru.mirea.production.user.entity.Role;

@Mapper(componentModel = "spring")
public interface ProductionOrderMapper {
    @Mapping(target = "canCalculate", expression = "java(canCalculate(order))")
    ProductionOrderResponseDTO toResponse(ProductionOrder order);

    default boolean canCalculate(ProductionOrder order) {
        var role = CurrentActor.require(Role.MANAGER, Role.PLANNER).getRole();
        return role == Role.PLANNER && order.getCalculationState() == CalculationState.NOT_CALCULATED
                && order.getCancellationState() == CancellationState.NONE
                && (order.getStatus() == StatusEnum.NEW || order.getStatus() == StatusEnum.READY_FOR_PLANNING);
    }


    @Mapping(source = "product.title", target = "productTitle")
    @Mapping(source = "product.id",   target = "productId")
    ProductionOrderItemResponseDTO toItemResponse(ProductionOrderItem item);

    List<ProductionOrderItemResponseDTO> toItemResponses(List<ProductionOrderItem> items);

    List<ProductionOrderResponseDTO> toOrdersResponses(List<ProductionOrder> orders);
}
