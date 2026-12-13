package ru.mirea.production.notification;

import java.util.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import ru.mirea.production.planning.service.PlanningService;

@RestController
@RequestMapping("/api/notifications")
public class NotificationController {
    private final NotificationService notifications;
    private final PlanningService planning;
    public NotificationController(NotificationService notifications,PlanningService planning) {
        this.notifications=notifications;this.planning=planning;
    }
    @GetMapping
    public List<NotificationService.Notification> list(@RequestParam(defaultValue="false") boolean unreadOnly,
            @RequestParam(defaultValue="50") int limit,@RequestParam(defaultValue="0") int offset) {
        if(limit<1 || limit>100 || offset<0) throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST,"Некорректная страница уведомлений");
        planning.synchronizedOrders();
        return notifications.list(unreadOnly,limit,offset);
    }
    @GetMapping("/unread-count")
    public Map<String,Long> count() {
        planning.synchronizedOrders();
        return Map.of("count",notifications.unreadCount());
    }
    @PostMapping("/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void read(@PathVariable long id) { notifications.read(id); }
}
