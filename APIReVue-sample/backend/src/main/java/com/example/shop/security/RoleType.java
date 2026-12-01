package com.example.shop.security;

/**
 * The roles as enum, for SpEL rules like
 * {@code @PreAuthorize("hasAnyRole(T(com.example.shop.security.RoleType).MANAGER.name(), ...)")}.
 * The names match the string constants in {@link Roles} (needed where annotations require constants, e.g. {@code @Secured}).
 */
public enum RoleType {
    ADMIN,
    MANAGER,
    USER
}
