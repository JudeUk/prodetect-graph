package com.prodetect.backend.auth;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.access.HttpStatusAccessDeniedHandler;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    private final SessionAuthenticationFilter sessionFilter;
    private final ApiKeyAuthenticationFilter apiKeyFilter;

    public SecurityConfig(
            SessionAuthenticationFilter sessionFilter,
            ApiKeyAuthenticationFilter apiKeyFilter
    ) {
        this.sessionFilter = sessionFilter;
        this.apiKeyFilter = apiKeyFilter;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http)
            throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                .cors(Customizer.withDefaults())
                .sessionManagement(session ->
                        session.sessionCreationPolicy(
                                SessionCreationPolicy.STATELESS
                        ))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(
                                new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)
                        )
                        .accessDeniedHandler(
                                new HttpStatusAccessDeniedHandler(
                                        HttpStatus.FORBIDDEN
                                )
                        ))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers(
                                "/api/auth/login",
                                "/api/auth/activate-account",
                                "/api/auth/invitations/accept",
                                "/api/auth/password-reset/request",
                                "/api/auth/password-reset/confirm"
                        ).permitAll()
                        .requestMatchers(
                                HttpMethod.POST,
                                "/api/transactions/*/*"
                        ).hasRole("API_KEY")
                        .requestMatchers("/api/institutions/**")
                        .authenticated()
                        .requestMatchers("/api/users/**")
                        .authenticated()
                        .requestMatchers("/api/**")
                        .hasAnyRole(
                                "INSTITUTION_ADMIN",
                                "ANALYST",
                                "PRODETECT_SUPER_ADMIN"
                        )
                        .anyRequest().authenticated()
                )
                .addFilterBefore(
                        apiKeyFilter,
                        UsernamePasswordAuthenticationFilter.class
                )
                .addFilterBefore(
                        sessionFilter,
                        UsernamePasswordAuthenticationFilter.class
                );
        return http.build();
    }

}