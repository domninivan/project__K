package ru.mirea.production.equipment;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import ru.mirea.production.equipment.dto.EquipmentDtos.*;
import ru.mirea.production.planning.dto.response.WorkCenterResponse;

@RestController
@RequestMapping("/api/admin/work-centers")
public class AdminEquipmentController {
    private final EquipmentService equipment;
    public AdminEquipmentController(EquipmentService equipment) { this.equipment=equipment; }
    @GetMapping public List<WorkCenterResponse> list(@RequestParam(defaultValue="false") boolean includeInactive) { return equipment.list(includeInactive); }
    @GetMapping("/{id}") public WorkCenterResponse get(@PathVariable int id) { return equipment.get(id); }
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    public WorkCenterResponse create(@Valid @RequestBody Create request) { return equipment.create(request); }
    @PutMapping("/{id}") public WorkCenterResponse update(@PathVariable int id,@Valid @RequestBody Update request) { return equipment.update(id,request); }
    @PostMapping("/{id}/archive") public WorkCenterResponse archive(@PathVariable int id,@Valid @RequestBody Archive request) { return equipment.archive(id,request); }
    @GetMapping("/{id}/schedule") public Calendar calendar(@PathVariable int id,@RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate on) { return equipment.calendar(id,on); }
    @PostMapping("/{id}/schedule/preview") public Preview preview(@PathVariable int id,@Valid @RequestBody CalendarChange request) { return equipment.preview(id,request); }
    @PutMapping("/{id}/schedule") public Applied apply(@PathVariable int id,@Valid @RequestBody CalendarChange request) { return equipment.apply(id,request); }
}
