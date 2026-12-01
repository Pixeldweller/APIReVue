package com.example.shop.order;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record OrderDto(Long id, OrderStatus status, List<OrderItemDto> items,
                       BigDecimal total, LocalDateTime createdAt) {}
