package ru.mirea.production.product.exception;
import java.util.Map;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import ru.mirea.production.product.controller.*;

@RestControllerAdvice(assignableTypes = {ProductController.class, AdminProductController.class})
public class ProductWriteExceptionHandler {
    @ExceptionHandler(org.springframework.web.server.ResponseStatusException.class)
    public ResponseEntity<?> status(org.springframework.web.server.ResponseStatusException ex) {
        return ResponseEntity.status(ex.getStatusCode()).body(Map.of("status", ex.getStatusCode().value(),
                "message", ex.getReason() == null ? "Запрос не выполнен" : ex.getReason()));
    }
    @ExceptionHandler({org.springframework.web.bind.MethodArgumentNotValidException.class,
            org.springframework.http.converter.HttpMessageNotReadableException.class})
    public ResponseEntity<?> validation(Exception ex) {
        return ResponseEntity.badRequest().body(Map.of("status", 400, "message", "Проверьте поля запроса"));
    }
    @ExceptionHandler(org.springframework.dao.DataIntegrityViolationException.class)
    public ResponseEntity<?> duplicate(Exception ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("status", 409,
                "message", "Артикул или название детали уже существует"));
    }
}
