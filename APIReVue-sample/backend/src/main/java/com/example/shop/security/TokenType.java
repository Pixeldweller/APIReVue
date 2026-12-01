package com.example.shop.security;

/** Access tokens authenticate API calls, refresh tokens only renew them; each lives in its own HttpOnly cookie. */
public enum TokenType {
    ACCESS_TOKEN("accessToken"),
    REFRESH_TOKEN("refreshToken");

    private final String cookieName;

    TokenType(String cookieName) {
        this.cookieName = cookieName;
    }

    public String cookieName() {
        return cookieName;
    }
}
