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
 *   <li>{@code X-Correlation-ID} — per-request; generated if absent.</li>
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
    public static final String REQUEST_ID_HEADER = "X-Request-ID";
    public static final String CLIENT_REF_ID_HEADER = "X-Client-Ref-ID";

    public static final String MDC_CORRELATION_ID = "correlationId";
    public static final String MDC_CLIENT_REF_ID = "clientRefId";

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        // TODO (Phase 2): resolve correlationId: X-Correlation-ID → X-Request-ID → UUID v4
        // TODO (Phase 2): read clientRefId from X-Client-Ref-ID (pass-through only, null if absent)
        // TODO (Phase 2): set both in MDC and as request attributes
        // TODO (Phase 2): echo correlationId in response header
        // TODO (Phase 2): clear both MDC values in finally block
        try {
            filterChain.doFilter(request, response);
        } finally {
            MDC.remove(MDC_CORRELATION_ID);
            MDC.remove(MDC_CLIENT_REF_ID);
        }
    }

    private String resolveCorrelationId(HttpServletRequest request) {
        // TODO (Phase 2): implement resolution priority
        String correlationId = request.getHeader(CORRELATION_ID_HEADER);
        if (!StringUtils.hasText(correlationId)) {
            correlationId = request.getHeader(REQUEST_ID_HEADER);
        }
        if (!StringUtils.hasText(correlationId)) {
            correlationId = UUID.randomUUID().toString();
        }
        return correlationId;
    }
}
