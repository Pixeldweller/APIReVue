package com.example.shop.security;

/**
 * The sample's roles. Spring Security stores them as authorities with the "ROLE_" prefix:
 * {@code hasRole('ADMIN')} == {@code hasAuthority('ROLE_ADMIN')} == {@code @Secured("ROLE_ADMIN")}.
 */
public final class Roles {

    public static final String ADMIN = "ADMIN";       // user administration, everything
    public static final String MANAGER = "MANAGER";   // products, all orders
    public static final String USER = "USER";         // own orders, catalogue

    public static final String ROLE_ADMIN = "ROLE_" + ADMIN;
    public static final String ROLE_MANAGER = "ROLE_" + MANAGER;
    public static final String ROLE_USER = "ROLE_" + USER;

    private Roles() {}
}
