package com.example.shop.order;

import jakarta.validation.constraints.NotEmpty;

import java.util.List;

public record CreateOrderRequest(@NotEmpty List<OrderItemDto> items, String note) {}
