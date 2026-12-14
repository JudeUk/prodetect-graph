package com.prodetect.backend.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

@Component
public class ApiKeyAuthenticationFilter extends OncePerRequestFilter {

    private final ApiKeyService apiKeyService;

    public ApiKeyAuthenticationFilter(ApiKeyService apiKeyService) {
        this.apiKeyService = apiKeyService;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (isTransactionSubmission(request)) {
            String rawKey = request.getHeader("X-API-Key");
            if (rawKey != null && !rawKey.isBlank()) {
                try {
                    AuthenticatedIdentity identity =
                            apiKeyService.authenticate(rawKey);
                    UsernamePasswordAuthenticationToken authentication =
                            new UsernamePasswordAuthenticationToken(
                                    identity,
                                    null,
                                    List.of(new SimpleGrantedAuthority(
                                            "ROLE_API_KEY"
                                    ))
                            );
                    SecurityContextHolder.getContext()
                            .setAuthentication(authentication);
                } catch (IllegalArgumentException ignored) {
                    SecurityContextHolder.clearContext();
                }
            }
        }
        filterChain.doFilter(request, response);
    }

    private boolean isTransactionSubmission(HttpServletRequest request) {
        return "POST".equalsIgnoreCase(request.getMethod())
                && request.getServletPath().matches(
                        "/api/transactions/[^/]+/[^/]+"
                );
    }
}