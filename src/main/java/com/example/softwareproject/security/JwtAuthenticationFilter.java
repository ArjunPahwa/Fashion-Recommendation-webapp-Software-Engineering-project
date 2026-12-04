package com.example.softwareproject.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * Reads a bearer token and populates the security context.
 *
 * A missing or unusable token is not an error here: the filter simply leaves
 * the context empty and lets the authorization rules decide. That keeps the
 * decision about which paths need authentication in one place —
 * SecurityConfiguration — rather than split between here and there.
 */
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtService jwtService;

    public JwtAuthenticationFilter(JwtService jwtService) {
        this.jwtService = jwtService;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {

        String token = extractToken(request);

        if (token != null && SecurityContextHolder.getContext().getAuthentication() == null) {
            try {
                AuthenticatedCustomer customer = jwtService.verify(token);

                // Spring's hasRole("ADMIN") looks for the authority
                // "ROLE_ADMIN". Without this prefix every hasRole check would
                // silently fail while hasAuthority checks passed.
                var authority = new SimpleGrantedAuthority("ROLE_" + customer.role().name());

                var authentication = new UsernamePasswordAuthenticationToken(
                        customer, null, List.of(authority));

                SecurityContextHolder.getContext().setAuthentication(authentication);

            } catch (InvalidTokenException exception) {
                SecurityContextHolder.clearContext();
            }
        }

        filterChain.doFilter(request, response);
    }

    private String extractToken(HttpServletRequest request) {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header == null || !header.startsWith(BEARER_PREFIX)) {
            return null;
        }
        String token = header.substring(BEARER_PREFIX.length()).trim();
        return token.isEmpty() ? null : token;
    }
}
