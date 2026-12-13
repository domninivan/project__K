package ru.mirea.production.product.dto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
public record ProductOperationsRequest(
        @NotNull @PositiveOrZero Long expectedVersion,
        @NotEmpty @Size(max = 100) List<@NotNull @Valid Operation> operations
) {
    public record Operation(
            @Positive Integer id,
            @NotNull @Min(1) @Max(100) Integer sequenceNumber,
            @NotNull @Pattern(regexp = "CUTTING|TURNING|MILLING|GRINDING|DRILLING|INSPECTION") String operationType,
            @NotNull @Positive Integer timePerUnitSeconds
    ) {}
}
