package com.example.shop.product;

import com.example.shop.security.Roles;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.annotation.Secured;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * No ProductService and no ProductDto model in the frontend; ProductList.vue calls fetch() directly.
 * Use APIReVue's "Generate" on this controller to scaffold the service.
 * <p>
 * Security: the catalogue is public (".../unauthenticated/..." is permitted in SecurityConfig), the product API
 * needs a login, creating products is reserved to MANAGER/ADMIN ({@code @Secured} with constants).
 */
@RestController
@RequestMapping("/api/products")
public class ProductController {

    private final Map<Long, ProductDto> products = new ConcurrentHashMap<>();
    private final AtomicLong ids = new AtomicLong();

    public ProductController() {
        create(new ProductDto(null, "Keyboard", "hardware", new BigDecimal("49.90"), 12));
        create(new ProductDto(null, "IDE License", "software", new BigDecimal("199.00"), 100));
    }

    /** Public, no login — what the shop front page shows. */
    @GetMapping("/unauthenticated/catalog")
    public List<ProductDto> catalog() {
        return products.values().stream().filter(p -> p.stock() > 0).toList();
    }

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public List<ProductDto> findAll(@RequestParam(required = false) String category) {
        return products.values().stream()
                .filter(p -> category == null || category.equals(p.category()))
                .toList();
    }

    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ProductDto> findById(@PathVariable Long id) {
        return ResponseEntity.ofNullable(products.get(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Secured({Roles.ROLE_MANAGER, Roles.ROLE_ADMIN})
    public ProductDto create(@Valid @RequestBody ProductDto product) {
        var id = ids.incrementAndGet();
        var saved = new ProductDto(id, product.name(), product.category(), product.price(), product.stock());
        products.put(id, saved);
        return saved;
    }
}
