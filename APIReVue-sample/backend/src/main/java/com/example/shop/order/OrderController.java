package com.example.shop.order;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * OrderService exists, but: GET /api/orders is never called, getOrder() is typed with the wrong
 * model and the frontend calls a cancel endpoint that does not exist here.
 * <p>
 * Security: all orders for MANAGER/ADMIN, a single order for any logged-in user, ordering needs the USER role.
 */
@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final Map<Long, OrderDto> orders = new ConcurrentHashMap<>();
    private final AtomicLong ids = new AtomicLong();

    // SpEL type references instead of string literals (enum names)
    @GetMapping
    @PreAuthorize("hasAnyRole(" +
            "T(com.example.shop.security.RoleType).MANAGER.name(), " +
            "T(com.example.shop.security.RoleType).ADMIN.name())")
    public List<OrderDto> findAll() {
        return List.copyOf(orders.values());
    }

    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<OrderDto> findById(@PathVariable Long id) {
        return ResponseEntity.ofNullable(orders.get(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority(T(com.example.shop.security.Roles).ROLE_USER)") // SpEL reference to a String constant
    public OrderDto create(@Valid @RequestBody CreateOrderRequest request) {
        var id = ids.incrementAndGet();
        var total = BigDecimal.valueOf(request.items().stream().mapToInt(OrderItemDto::quantity).sum() * 10L);
        var order = new OrderDto(id, OrderStatus.NEW, request.items(), total, LocalDateTime.now());
        orders.put(id, order);
        return order;
    }
}
