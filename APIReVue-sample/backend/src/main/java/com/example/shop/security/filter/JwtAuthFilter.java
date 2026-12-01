package com.example.shop.security.filter;

import com.example.shop.security.JwtService;
import com.example.shop.security.TokenType;
import com.example.shop.security.UserDetailsServiceImpl;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Stateless JWT authentication in front of {@code UsernamePasswordAuthenticationFilter}:
 * <ul>
 *   <li>{@code /api/**} without a token → 401 (except login/logout and {@code .../unauthenticated/...});</li>
 *   <li>oversized payloads → 413;</li>
 *   <li>a valid access token (Bearer header or {@code accessToken} cookie) → authenticated with the user's roles;</li>
 *   <li>an invalid token → the token cookies are cleared, the request continues unauthenticated
 *       (and is rejected by the filter chain / {@code @PreAuthorize}).</li>
 * </ul>
 * Being a {@code @Component}, Spring Boot also registers it as a plain servlet filter; {@link OncePerRequestFilter}
 * makes sure it runs only once (inside the security chain, which comes first).
 */
@Component
public class JwtAuthFilter extends OncePerRequestFilter {

    private static final Logger LOG = LoggerFactory.getLogger(JwtAuthFilter.class);

    private final JwtService jwtService;
    private final UserDetailsServiceImpl userDetailsService;

    @Value("${app.max-payload-bytes:1048576}")
    private long maxPayloadBytes;

    public JwtAuthFilter(JwtService jwtService, UserDetailsServiceImpl userDetailsService) {
        this.jwtService = jwtService;
        this.userDetailsService = userDetailsService;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        var path = request.getServletPath();
        return path.startsWith("/assets/")
                || path.equals("/")
                || path.equals("/index.html")
                || path.equals("/error")
                || path.equals("/api/auth/login");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        var uri = request.getRequestURI();
        var jwt = jwtService.parseToken(request, TokenType.ACCESS_TOKEN);
        boolean publicPath = uri.matches(".*/unauthenticated(/.*)?") || uri.endsWith("/api/auth/logout");

        if (jwt == null && uri.matches(".*/api/.*") && !publicPath) {
            LOG.debug("Blocked {} {}: no token", request.getMethod(), uri);
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            return;
        }

        if (request.getContentLengthLong() > maxPayloadBytes) {
            LOG.debug("Blocked {} {}: payload too large", request.getMethod(), uri);
            response.sendError(HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE, "Request too large");
            return;
        }

        if (jwt != null && !uri.endsWith("/api/auth/logout")) {
            try {
                var userDetails = userDetailsService.loadUserByUsername(jwtService.extractUsername(jwt));
                if (jwtService.validate(jwt) && userDetails.isEnabled()) {
                    var authentication = new UsernamePasswordAuthenticationToken(
                            userDetails, null, userDetails.getAuthorities());
                    authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                    SecurityContextHolder.getContext().setAuthentication(authentication);
                }
            } catch (Exception e) {
                LOG.debug("Invalid token on {} {}: {}", request.getMethod(), uri, e.toString());
                response.addHeader(HttpHeaders.SET_COOKIE, jwtService.cookie(TokenType.ACCESS_TOKEN, null).toString());
                response.addHeader(HttpHeaders.SET_COOKIE, jwtService.cookie(TokenType.REFRESH_TOKEN, null).toString());
            }
        }
        filterChain.doFilter(request, response);
    }
}
