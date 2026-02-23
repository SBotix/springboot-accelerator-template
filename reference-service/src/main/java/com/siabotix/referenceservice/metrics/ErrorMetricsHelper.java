package com.siabotix.referenceservice.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Phase 5 — Micrometer error counters for Prometheus / Grafana.
 *
 * <p>Called from {@link com.siabotix.referenceservice.handler.GlobalExceptionHandler}
 * after each exception is handled to emit a tagged counter.
 *
 * <p>Counter name: {@code app.errors.total}
 * <p>Tags: {@code errorCode} (e.g. ERR_2001), {@code httpStatus} (e.g. 404), {@code requestPath}
 *
 * <p>Powers the "API error rate" panel in the pre-provisioned Grafana dashboard.
 * Activate in Phase 5 when OTel and Prometheus scraping are fully configured.
 */
@Component
@RequiredArgsConstructor
public class ErrorMetricsHelper {

    private static final String COUNTER_NAME = "app.errors.total";

    private final MeterRegistry meterRegistry;

    /**
     * Increments the error counter with the given tags.
     *
     * @param errorCode   internal error code (e.g. "ERR_2001")
     * @param httpStatus  HTTP status code as string (e.g. "404")
     * @param requestPath the request URI (e.g. "/api/v1/reference/COUNTRY")
     */
    public void increment(String errorCode, String httpStatus, String requestPath) {
        // TODO (Phase 5): implement
        Counter.builder(COUNTER_NAME)
                .tag("errorCode", errorCode)
                .tag("httpStatus", httpStatus)
                .tag("requestPath", sanitizePath(requestPath))
                .register(meterRegistry)
                .increment();
    }

    /**
     * Strips path variable values to avoid high-cardinality tag explosion.
     * e.g. "/api/v1/reference/COUNTRY" → "/api/v1/reference/{type}"
     *
     * TODO (Phase 5): implement path template resolution via HandlerMappingIntrospector
     */
    private String sanitizePath(String path) {
        return path != null ? path : "unknown";
    }
}
