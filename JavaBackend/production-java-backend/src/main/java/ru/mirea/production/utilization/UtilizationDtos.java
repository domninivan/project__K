package ru.mirea.production.utilization;

import java.math.BigDecimal;
import java.time.*;
import java.util.List;

public final class UtilizationDtos {
    private UtilizationDtos() {}
    public record Totals(long availableSeconds,long acceptedSeconds,long proposedSeconds,long freeSeconds,BigDecimal utilizationPercent) {}
    public record Row(int workCenterId,String workCenterCode,String workCenterTitle,long availableSeconds,long acceptedSeconds,long proposedSeconds,long freeSeconds,BigDecimal utilizationPercent) {}
    public record Summary(OffsetDateTime from,OffsetDateTime to,String timezone,Long planningRevision,OffsetDateTime calculatedAt,List<Row> workCenters,Totals totals) {}
    public record Day(LocalDate date,long availableSeconds,long acceptedSeconds,long proposedSeconds,long freeSeconds,BigDecimal utilizationPercent) {}
    public record Days(int workCenterId,String workCenterCode,String workCenterTitle,OffsetDateTime from,OffsetDateTime to,String timezone,Long planningRevision,OffsetDateTime calculatedAt,List<Day> days,Totals totals) {}
    public record Interval(OffsetDateTime startAt,OffsetDateTime endAt) {}
    public record Operation(int scheduledOperationId,int orderId,int orderItemId,int productId,String operationType,int sequenceNumber,OffsetDateTime startAt,OffsetDateTime finishAt,String planStatus) {}
    public record Machine(int workCenterId,String workCenterCode,String workCenterTitle,List<Interval> workingIntervals,List<Operation> operations) {}
    public record Schedule(OffsetDateTime from,OffsetDateTime to,String timezone,Long planningRevision,OffsetDateTime calculatedAt,List<Machine> workCenters) {}
}
