package com.example.shop.user;

import java.util.List;

public record UserDto(Long id, String username, String email, List<String> roles, boolean active) {}
