package ru.mirea.production.product.dto;
import jakarta.validation.constraints.*;
public record ProductVersionRequest(@NotNull @PositiveOrZero Long expectedVersion) {}
