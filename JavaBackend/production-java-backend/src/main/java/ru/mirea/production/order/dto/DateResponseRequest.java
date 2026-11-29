package ru.mirea.production.order.dto;

import jakarta.validation.constraints.*;

public record DateResponseRequest(
        @NotNull @Positive Integer planId,
        @NotNull Boolean accepted,
        @Size(max = 500, message = "Ответ не должен превышать 500 символов") String comment) {}
