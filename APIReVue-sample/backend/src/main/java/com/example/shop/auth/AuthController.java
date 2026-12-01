package com.example.shop.auth;

import com.example.shop.security.JwtService;
import com.example.shop.security.TokenType;
import com.example.shop.security.UserDetailsServiceImpl;
import com.example.shop.user.UserDto;
import com.example.shop.user.UserStore;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * Contract fully implemented by the frontend (AuthService) — shows up green in APIReVue.
 * <p>
 * Login returns the access token in the body (the frontend sends it as Bearer header) and additionally sets
 * HttpOnly cookies (accessToken / refreshToken) — {@code JwtAuthFilter} accepts both.
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final UserStore users;
    private final UserDetailsServiceImpl userDetailsService;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthController(UserStore users, UserDetailsServiceImpl userDetailsService,
                          PasswordEncoder passwordEncoder, JwtService jwtService) {
        this.users = users;
        this.userDetailsService = userDetailsService;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    @PostMapping("/login")
    public ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
        UserDetails user;
        try {
            user = userDetailsService.loadUserByUsername(request.username());
        } catch (UsernameNotFoundException e) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        if (!user.isEnabled() || !passwordEncoder.matches(request.password(), user.getPassword())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }

        var accessToken = jwtService.issue(user, TokenType.ACCESS_TOKEN);
        var refreshToken = jwtService.issue(user, TokenType.REFRESH_TOKEN);
        var roles = users.findByUsername(user.getUsername()).map(UserDto::roles).orElseThrow();
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, jwtService.cookie(TokenType.ACCESS_TOKEN, accessToken).toString())
                .header(HttpHeaders.SET_COOKIE, jwtService.cookie(TokenType.REFRESH_TOKEN, refreshToken).toString())
                .body(new LoginResponse(accessToken, user.getUsername(), roles, jwtService.expiresAt(accessToken)));
    }

    /** Stateless: nothing to invalidate on the server, only the cookies are cleared. */
    @PostMapping("/logout")
    public ResponseEntity<Void> logout() {
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, jwtService.cookie(TokenType.ACCESS_TOKEN, null).toString())
                .header(HttpHeaders.SET_COOKIE, jwtService.cookie(TokenType.REFRESH_TOKEN, null).toString())
                .build();
    }

    @GetMapping("/me")
    @PreAuthorize("isAuthenticated()")
    public UserDto me(@AuthenticationPrincipal UserDetails principal) {
        return users.findByUsername(principal.getUsername())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }
}
