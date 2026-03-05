package com.siabotix.referenceservice.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * Phase 2 — Resolves and propagates request tracing identifiers.
 *
 * <p>Runs before Spring Security's filter chain (order {@code -100}) so
 * MDC fields and request attributes are available in 401/403 error handlers.
 * Resolves and propagates request tracing identifiers, and emits a structured
 * access-log entry for every non-actuator request.
 * <p>Two identifiers with different scopes:
 * <ul>
 *   <li>{@code X-Correlation-ID} — per-request; generated server-side if absent.</li>
 *   <li>{@code X-Client-Ref-ID} — per-user-session; pass-through only, never generated.</li>
 * </ul>
 *
 * <p>Access logging (OWASP A09 — Security Logging and Monitoring):
 * <ul>
 *   <li>CWE-117 Log Injection: URI is sanitised before logging — strips {@code \r\n\t}.</li>
 *   <li>CWE-779 Too Much Logging: level proportional to outcome — reads at DEBUG,
 *       writes at INFO, errors add duration context without duplicating
 *       {@link com.siabotix.referenceservice.handler.GlobalExceptionHandler} entries.</li>
 *   <li>CWE-778 Too Little Logging: every non-actuator write (POST/PUT/DELETE) is
 *       logged at INFO as "higher-risk functionality" per OWASP logging cheat sheet.</li>
 *   <li>Actuator paths excluded — {@code /actuator/**} health polls would generate
 *       8,640+ useless entries per day ("alarm fog").</li>
 *   <li>Slow requests (≥ {@value #SLOW_REQUEST_THRESHOLD_MS}ms) always WARN for
 *       performance monitoring regardless of HTTP status.</li>
 * </ul>
 *
 * <p>MDC fields set per request (cleared in {@code finally} to prevent thread-pool leakage):
 * <ul>
 *   <li>{@code correlationId} — available on all log lines during the request</li>
 *   <li>{@code clientRefId}   — present only when {@code X-Client-Ref-ID} header is sent</li>
 *   <li>{@code httpStatus}    — set in the access-log entry only (after response completes)</li>
 *   <li>{@code httpMethod}    — set in the access-log entry only</li>
 * </ul>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class CorrelationIdFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(CorrelationIdFilter.class);

    public static final String CORRELATION_ID_HEADER = "X-Correlation-ID";
    public static final String CLIENT_REF_ID_HEADER  = "X-Client-Ref-ID";

    public static final String MDC_CORRELATION_ID = "correlationId";
    public static final String MDC_CLIENT_REF_ID  = "clientRefId";

    /** Requests taking longer than this threshold are always logged at WARN. */
    private static final long SLOW_REQUEST_THRESHOLD_MS = 1000L;

    /** URIs starting with this prefix are excluded from access logging to suppress poll noise. */
    private static final String ACTUATOR_PREFIX = "/actuator/";

    /** Maximum sanitised URI length written to logs — prevents oversized log values. */
    private static final int MAX_LOG_URI_LENGTH = 200;

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {

        String correlationId = resolveCorrelationId(request);
        String clientRefId   = request.getHeader(CLIENT_REF_ID_HEADER);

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

        long start = System.currentTimeMillis();
        try {
            filterChain.doFilter(request, response);
        } finally {
            long duration = System.currentTimeMillis() - start;
            logAccess(request, response.getStatus(), duration);
            // Always clear — prevents values leaking to the next request on a pooled thread
            MDC.remove(MDC_CORRELATION_ID);
            MDC.remove(MDC_CLIENT_REF_ID);
        }
    }

    /**
     * Emits a structured access-log entry after the response is committed.
     *
     * <p>Log level decision (OWASP A09 — proportionality):
     * <ol>
     *   <li>Any request ≥ {@value #SLOW_REQUEST_THRESHOLD_MS}ms → WARN (performance alert)</li>
     *   <li>5xx → WARN for duration context ({@code GlobalExceptionHandler} already logs ERROR)</li>
     *   <li>4xx → DEBUG ({@code GlobalExceptionHandler} already logs WARN with error code)</li>
     *   <li>GET / HEAD 2xx/3xx → DEBUG (high-volume reads, not a security event)</li>
     *   <li>POST / PUT / DELETE 2xx/3xx → INFO (OWASP: "higher-risk functionality" must be logged)</li>
     * </ol>
     *
     * <p>{@code httpStatus} and {@code httpMethod} are added to MDC immediately before the log
     * call so the OTel Logback appender captures them as structured Loki attributes, enabling
     * LogQL queries like {@code | attributes.httpStatus = "404"}.
     */
    private void logAccess(HttpServletRequest request, int status, long duration) {
        String uri = request.getRequestURI();

        // Skip actuator health/readiness polls — suppress alarm fog (OWASP CWE-779)
        if (uri.startsWith(ACTUATOR_PREFIX)) {
            return;
        }

        String method       = request.getMethod();
        String sanitizedUri = sanitizeForLog(uri);

        // Inject httpStatus and httpMethod into MDC so OTel captures them as Loki attributes.
        // These are set only for the duration of this log call and removed in the inner finally.
        MDC.put("httpStatus", String.valueOf(status));
        MDC.put("httpMethod", method);

        try {
            if (duration >= SLOW_REQUEST_THRESHOLD_MS) {
                // OWASP: "performance issues" must always be flagged regardless of status
                log.warn("SLOW method={} path={} status={} duration={}ms",
                        method, sanitizedUri, status, duration);

            } else if (status >= 500) {
                // GlobalExceptionHandler already logged ERROR + stack trace.
                // Log WARN here to record duration without duplicating error details.
                log.warn("method={} path={} status={} duration={}ms",
                        method, sanitizedUri, status, duration);

            } else if (status >= 400) {
                // GlobalExceptionHandler already logged WARN with error code + correlationId.
                // Log DEBUG here — still queryable in Loki but avoids duplicate WARN noise.
                log.debug("method={} path={} status={} duration={}ms",
                        method, sanitizedUri, status, duration);

            } else if ("GET".equals(method) || "HEAD".equals(method)) {
                // High-volume reads — DEBUG only; not a security event per OWASP
                log.debug("method={} path={} status={} duration={}ms",
                        method, sanitizedUri, status, duration);

            } else {
                // POST / PUT / DELETE with 2xx/3xx — OWASP: "use of higher-risk functionality"
                // must be logged. INFO is the correct level for successful writes.
                log.info("method={} path={} status={} duration={}ms",
                        method, sanitizedUri, status, duration);
            }
        } finally {
            MDC.remove("httpStatus");
            MDC.remove("httpMethod");
        }
    }

    /**
     * Sanitises a value for safe inclusion in log messages — CWE-117 (Log Injection).
     *
     * <p>An attacker can embed {@code \r\n} in a URI to inject additional fake log lines.
     * SLF4J parameterised logging substitutes values as-is and does not strip control
     * characters. This method replaces CR, LF, and TAB with underscores and caps the
     * output length to prevent oversized log values.
     */
    private static String sanitizeForLog(String value) {
        if (value == null) {
            return "-";
        }
        String safe = value.replaceAll("[\r\n\t]", "_");
        return safe.length() > MAX_LOG_URI_LENGTH
                ? safe.substring(0, MAX_LOG_URI_LENGTH) + "..."
                : safe;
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
