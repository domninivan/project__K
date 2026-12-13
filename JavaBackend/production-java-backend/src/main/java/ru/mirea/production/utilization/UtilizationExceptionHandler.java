package ru.mirea.production.utilization;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
@RestControllerAdvice
public class UtilizationExceptionHandler {
    @ExceptionHandler(UtilizationException.class)
    public ResponseEntity<Map<String,Object>> handle(UtilizationException ex) { return ResponseEntity.status(ex.status).body(ex.body); }
}
