package ru.mirea.production.utilization;

import java.time.OffsetDateTime;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;
import static ru.mirea.production.utilization.UtilizationDtos.*;

@RestController
public class UtilizationController {
    private final UtilizationService service;
    public UtilizationController(UtilizationService service) { this.service=service; }
    @GetMapping("/api/planner/utilization")
    public Summary summary(@RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
            @RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
            @RequestParam(required=false) Integer workCenterId,@RequestParam(required=false) String operationType) {
        return service.summary(from,to,workCenterId,operationType);
    }
    @GetMapping("/api/planner/work-centers/{id}/utilization/days")
    public Days days(@PathVariable int id,@RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
            @RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to) {
        return service.days(id,from,to);
    }
    @GetMapping("/api/reports/work-center-utilization")
    public Summary report(@RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
            @RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
            @RequestParam(required=false) Integer workCenterId,@RequestParam(required=false) String operationType) {
        return service.report(from,to,workCenterId,operationType);
    }
}
