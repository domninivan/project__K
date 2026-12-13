package ru.mirea.production.planning.dto.request;
import jakarta.validation.constraints.*;
public record RecalculateOrderRequest(@NotNull @Positive Integer previousPlanId,
 @NotNull @Pattern(regexp="[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}") String commandId) {}
