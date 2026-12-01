package com.example.shop.order;

import jakarta.validation.constraints.Positive;

public record OrderItemDto(Long productId, @Positive int quantity) {}
