package ru.mirea.production.user.controller;

import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import ru.mirea.production.user.dto.*;
import ru.mirea.production.user.service.UserService;

@RestController
@RequestMapping({"/api/admin/users", "/api/users"})
public class UserController {
    private final UserService users;
    public UserController(UserService users) { this.users = users; }

    @GetMapping
    public java.util.List<UserResponse> list() { return users.list(); }

    @PostMapping
    public ResponseEntity<UserResponse> create(@Valid @RequestBody CreateUserRequest request) {
        UserResponse response = users.create(request);
        return ResponseEntity.created(URI.create("/api/admin/users/" + response.id())).body(response);
    }
}
