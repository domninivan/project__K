package ru.mirea.production.equipment.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import java.util.List;

public final class EquipmentDtos {
    private EquipmentDtos() {}
    public static final String TYPE = "CUTTING|TURNING|MILLING|GRINDING|DRILLING|INSPECTION";
    public static final String UUID = "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}";
    public record Create(@NotBlank @Size(max=32) String code, @NotBlank @Size(max=100) String title,
            @NotEmpty @Size(max=6) List<@NotNull @Pattern(regexp=TYPE) String> operationTypes) {
        public Create { code=trim(code);title=trim(title); }
    }
    public record Update(@NotBlank @Size(max=32) String code, @NotBlank @Size(max=100) String title,
            @NotEmpty @Size(max=6) List<@NotNull @Pattern(regexp=TYPE) String> operationTypes,
            @NotNull @Positive Long expectedVersion, @NotNull @Pattern(regexp=UUID) String commandId) {
        public Update { code=trim(code);title=trim(title); }
    }
    public record Archive(@NotNull @Positive Long expectedVersion, @NotNull @Pattern(regexp=UUID) String commandId) {}
    public record Day(@NotNull @Min(1) @Max(7) Integer dayOfWeek,
            @NotNull @Pattern(regexp="(?:[01][0-9]|2[0-3]):[0-5][0-9]") String startTime,
            @NotNull @Pattern(regexp="(?:[01][0-9]|2[0-3]):[0-5][0-9]") String endTime) {
        @AssertTrue(message="Начало смены должно быть раньше окончания")
        @com.fasterxml.jackson.annotation.JsonIgnore
        public boolean isOrdered() { return startTime == null || endTime == null || startTime.compareTo(endTime)<0; }
    }
    public record CalendarChange(@NotNull @Pattern(regexp=UUID) String commandId,
            @NotNull @Positive Long expectedVersion, @NotNull LocalDate effectiveFrom,
            @NotNull @Size(max=7) List<@NotNull @Valid Day> days) {
        @AssertTrue(message="Дни недели не должны повторяться")
        @com.fasterxml.jackson.annotation.JsonIgnore
        public boolean isUniqueDays() { return days==null || days.stream().filter(java.util.Objects::nonNull).map(Day::dayOfWeek).distinct().count()==days.size(); }
    }
    public record Calendar(Integer workCenterId, String timezone, List<Day> days, Long version, LocalDate on) {}
    public record AffectedPlan(Long planId, Long orderId, String reason) {}
    public record Preview(Integer workCenterId, Long expectedVersion, List<AffectedPlan> affectedPlans) {}
    public record Applied(Integer workCenterId, Long version, Long planningRevision,
            List<AffectedPlan> affectedPlans, List<String> changeIds) {}
    private static String trim(String s) { return s==null?null:s.strip(); }
}
