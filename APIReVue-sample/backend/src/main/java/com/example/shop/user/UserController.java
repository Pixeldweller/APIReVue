package com.example.shop.user;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Consumed by the frontend, but via "UserApi" instead of "UserService" (naming deviation);
 * DELETE is not called at all and UpdateUserRequest differs from the frontend model.
 * <p>
 * Security: ADMIN only (class level); reading is also allowed for MANAGER (method level overrides the class).
 */
@RestController
@RequestMapping("/api/users")
@PreAuthorize("hasRole('ADMIN')")
public class UserController {

    private final UserStore users;

    public UserController(UserStore users) {
        this.users = users;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'MANAGER')")
    public List<UserDto> findAll() {
        return users.findAll();
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'MANAGER')")
    public ResponseEntity<UserDto> findById(@PathVariable Long id) {
        return ResponseEntity.of(users.findById(id));
    }

    @PutMapping("/{id}")
    public ResponseEntity<UserDto> update(@PathVariable Long id, @RequestBody UpdateUserRequest request) {
        return ResponseEntity.of(users.findById(id).map(user -> users.save(new UserDto(
                user.id(), user.username(), request.getEmail() != null ? request.getEmail() : user.email(),
                user.roles(), user.active()))));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        users.delete(id);
        return ResponseEntity.noContent().build();
    }
}
