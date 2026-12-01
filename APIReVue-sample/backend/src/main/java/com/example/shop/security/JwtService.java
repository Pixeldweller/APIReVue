package com.example.shop.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;

/**
 * Issues and verifies HMAC-signed JWTs (HS256/384/512, chosen by jjwt from the key length — the sample key is 384 bit);
 * reads them from the Authorization header or the token cookies.
 */
@Service
public class JwtService {

    private static final String TYPE_CLAIM = "typ";
    private static final String ROLES_CLAIM = "roles";

    private final SecretKey key;
    private final Duration accessTokenLifetime;
    private final Duration refreshTokenLifetime;
    private final boolean secureCookies;

    public JwtService(@Value("${app.jwt.secret}") String base64Secret,
                      @Value("${app.jwt.access-token-minutes:60}") long accessMinutes,
                      @Value("${app.jwt.refresh-token-minutes:1440}") long refreshMinutes,
                      @Value("${app.cookie.secure:false}") boolean secureCookies) {
        this.key = Keys.hmacShaKeyFor(Decoders.BASE64.decode(base64Secret));
        this.accessTokenLifetime = Duration.ofMinutes(accessMinutes);
        this.refreshTokenLifetime = Duration.ofMinutes(refreshMinutes);
        this.secureCookies = secureCookies;
    }

    // ── Issue ───────────────────────────────────────────────────────────────────

    public String issue(UserDetails user, TokenType type) {
        var now = Instant.now();
        var lifetime = type == TokenType.ACCESS_TOKEN ? accessTokenLifetime : refreshTokenLifetime;
        return Jwts.builder()
                .subject(user.getUsername())
                .claim(TYPE_CLAIM, type.name())
                .claim(ROLES_CLAIM, user.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(lifetime)))
                .signWith(key)
                .compact();
    }

    public Instant expiresAt(String token) {
        return claims(token).getExpiration().toInstant();
    }

    /** HttpOnly cookie carrying the token; {@code token == null} → expired cookie that clears it. */
    public ResponseCookie cookie(TokenType type, String token) {
        var lifetime = type == TokenType.ACCESS_TOKEN ? accessTokenLifetime : refreshTokenLifetime;
        return ResponseCookie.from(type.cookieName(), token == null ? "" : token)
                .httpOnly(true)
                .secure(secureCookies)
                .sameSite("Strict")
                .path("/")
                .maxAge(token == null ? Duration.ZERO : lifetime)
                .build();
    }

    // ── Read & verify ───────────────────────────────────────────────────────────

    /** Access token: "Authorization: Bearer ..." first, then the cookie; refresh token: cookie only. */
    public String parseToken(HttpServletRequest request, TokenType type) {
        if (type == TokenType.ACCESS_TOKEN) {
            var header = request.getHeader(HttpHeaders.AUTHORIZATION);
            if (header != null && header.regionMatches(true, 0, "Bearer ", 0, 7)) {
                var token = header.substring(7).trim();
                if (!token.isEmpty()) return token;
            }
        }
        var cookies = request.getCookies();
        if (cookies == null) return null;
        for (Cookie cookie : cookies) {
            if (cookie.getName().equals(type.cookieName()) && !cookie.getValue().isBlank()) return cookie.getValue();
        }
        return null;
    }

    /** Throws {@link JwtException} for a forged, malformed or expired token. */
    public String extractUsername(String token) {
        return claims(token).getSubject();
    }

    /** Signature, expiry and token type (a refresh token must not be usable as access token). */
    public boolean validate(String token) {
        try {
            return TokenType.ACCESS_TOKEN.name().equals(claims(token).get(TYPE_CLAIM, String.class));
        } catch (JwtException | IllegalArgumentException e) {
            return false;
        }
    }

    private Claims claims(String token) {
        return Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
    }
}
