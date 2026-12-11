package com.prodetect.backend;

import com.prodetect.backend.config.CorsConfig;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CorsConfigTest {

    @Test
    void allowsVercelPreviewOriginForSchemaRequests() throws Exception {
        String origin = "https://prodetect-graph-frontend-890jes6d5-judes-projects-8c67e02e.vercel.app";
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setMethod("OPTIONS");
        request.setRequestURI("/api/schemas");
        request.addHeader("Origin", origin);
        request.addHeader("Access-Control-Request-Method", "GET");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = (servletRequest, servletResponse) -> {};

        new CorsConfig(
                "http://localhost:4200,https://prodetect-graph-frontend*.vercel.app"
        ).corsFilter().doFilter(request, response, chain);

        assertEquals(200, response.getStatus());
        assertEquals(origin, response.getHeader("Access-Control-Allow-Origin"));
    }
}
