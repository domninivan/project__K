package ru.mirea.production.order.dto;

import ru.mirea.production.order.entity.enums.PriorityEnum;
import ru.mirea.production.order.entity.enums.StatusEnum;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.time.OffsetDateTime;
import ru.mirea.production.order.entity.enums.CalculationState;
import ru.mirea.production.order.entity.enums.DateProposalStatus;
import ru.mirea.production.order.entity.enums.CancellationState;
import ru.mirea.production.planning.dto.enums.PlanStatus;

public record ProductionOrderResponseDTO(
        Integer id,
        Long clientId,
        String clientName,
        LocalDate dueDate,
        PriorityEnum priority,
        StatusEnum status,
        LocalDateTime createdAt,
        String comment,
        List<ProductionOrderItemResponseDTO> items,
        CalculationState calculationState,
        Integer planId,
        PlanStatus planStatus,
        OffsetDateTime plannedFinishAt,
        boolean canCalculate,
        Integer proposalPlanId,
        LocalDate proposedDate,
        DateProposalStatus proposalStatus,
        String proposalComment,
        String clientResponse,
        OffsetDateTime proposedAt,
        OffsetDateTime respondedAt,
        LocalDate agreedDate,
        CancellationState cancellationState
) {}
