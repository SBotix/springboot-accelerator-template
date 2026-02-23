package com.siabotix.referenceservice.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * Phase 2 — Resolves and propagates request tracing identifiers.
 *
 * <p>Runs before any other filter ({@code @Order(1)}) so MDC fields are available
 * on every log line in the request thread.
 *
 * <p>Two identifiers with different scopes:
 * <ul>
 *   <li>{@code X-Correlation-ID} — per-request; generated server-side if absent.</li>
 *   <li>{@code X-Client-Ref-ID} — per-user-session; pass-through only, never generated server-side.</li>
 * </ul>
 *
 * <p>MDC lifecycle:
 * <ol>
 *   <li>Resolve both IDs and set in MDC + request attributes (before chain).</li>
 *   <li>Echo {@code X-Correlation-ID} on the response header (every response).</li>
 *   <li>Clear both MDC values in {@code finally} to prevent thread pool leakage.</li>
 * </ol>
 */
@Component
@Order(1)
public class CorrelationIdFilter extends OncePerRequestFilter {

    public static final String CORRELATION_ID_HEADER = "X-Correlation-ID";
    public static final String CLIENT_REF_ID_HEADER  = "X-Client-Ref-ID";

    public static final String MDC_CORRELATION_ID = "correlationId";
    public static final String MDC_CLIENT_REF_ID  = "clientRefId";

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {

        String correlationId = resolveCorrelationId(request);
        String clientRefId   = request.getHeader(CLIENT_REF_ID_HEADER); // null if absent — never generate

        // Set in MDC so every log line in this thread carries the IDs automatically
        MDC.put(MDC_CORRELATION_ID, correlationId);
        if (StringUtils.hasText(clientRefId)) {
            MDC.put(MDC_CLIENT_REF_ID, clientRefId);
        }

        // Set as request attributes so exception handlers can read them without touching headers
        request.setAttribute(MDC_CORRELATION_ID, correlationId);
        if (StringUtils.hasText(clientRefId)) {
            request.setAttribute(MDC_CLIENT_REF_ID, clientRefId);
        }

        // Echo correlationId on every response (success and error)
        response.setHeader(CORRELATION_ID_HEADER, correlationId);

        try {
            filterChain.doFilter(request, response);
        } finally {
            // Always clear — prevents values leaking to the next request on a pooled thread
            MDC.remove(MDC_CORRELATION_ID);
            MDC.remove(MDC_CLIENT_REF_ID);
        }
    }

    /**
     * Resolves the correlation ID from the {@code X-Correlation-ID} request header.
     * Generates a new UUID v4 if the header is absent or blank.
     */
    private String resolveCorrelationId(HttpServletRequest request) {
        String correlationId = request.getHeader(CORRELATION_ID_HEADER);
        return StringUtils.hasText(correlationId) ? correlationId : UUID.randomUUID().toString();
    }
}
