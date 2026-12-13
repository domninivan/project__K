package ru.mirea.production.equipment;
import java.util.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice(assignableTypes=AdminEquipmentController.class)
public class EquipmentExceptionHandler {
    @ExceptionHandler(EquipmentApiException.class)
    public ResponseEntity<?> upstream(EquipmentApiException ex) {
        return ResponseEntity.status(ex.status()).body(Map.of("status",ex.status(),"code",ex.code(),"message",ex.getMessage(),"retryable",false));
    }
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<?> validation(MethodArgumentNotValidException ex) {
        Map<String,String> fields=new LinkedHashMap<>();
        ex.getBindingResult().getFieldErrors().forEach(e -> fields.putIfAbsent(e.getField(),e.getDefaultMessage()));
        return ResponseEntity.badRequest().body(Map.of("status",400,"code","INVALID_REQUEST","message","Проверьте поля запроса","fieldErrors",fields));
    }
    @ExceptionHandler({HttpMessageNotReadableException.class,MethodArgumentTypeMismatchException.class})
    public ResponseEntity<?> malformed(Exception ex) {
        return ResponseEntity.badRequest().body(Map.of("status",400,"code","INVALID_REQUEST","message","Некорректный JSON или параметр запроса"));
    }
}
