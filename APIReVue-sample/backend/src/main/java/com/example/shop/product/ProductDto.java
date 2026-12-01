package com.example.shop.product;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;

public record ProductDto(Long id, @NotBlank String name, String category,
                         @PositiveOrZero BigDecimal price, int stock) {}
