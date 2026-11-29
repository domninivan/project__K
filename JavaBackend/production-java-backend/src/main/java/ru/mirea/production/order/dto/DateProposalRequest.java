package ru.mirea.production.order.dto;

import jakarta.validation.constraints.*;

public record DateProposalRequest(
        @NotNull @Positive Integer planId,
        @Size(max = 500, message = "Комментарий не должен превышать 500 символов") String comment) {}
