package com.siabotix.referenceservice.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;

import java.time.Instant;
import java.util.List;

/**
 * Phase 2 — Standard error response body returned by all error handlers.
 *
 * <p>Rules:
 * <ul>
 *   <li>{@code message} must always be safe for end users — no stack traces, SQL, host names, or internal details.</li>
 *   <li>{@code fieldErrors} is omitted entirely (not empty array) when not a validation error.</li>
 *   <li>{@code clientRefId} is omitted entirely (not null) when the {@code X-Client-Ref-ID} header was absent.</li>
 *   <li>{@code retryable} is only set to {@code true} for transient failures (timeouts, rate limits, optimistic lock).</li>
 * </ul>
 *
 * <p>Example response:
 * <pre>{@code
 * {
 *   "timestamp": "2025-06-15T10:30:00Z",
 *   "status": 422,
 *   "error": "Unprocessable Entity",
 *   "code": "ERR_1002",
 *   "message": "Reference code already exists",
 *   "path": "/api/v1/reference",
 *   "correlationId": "f47ac10b-58cc-4372-a567-0e02b2c3d479",
 *   "clientRefId": "sess_8f3a2b91-web-2025"
 * }
 * }</pre>
 */
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiError(
        Instant timestamp,
        int status,
        String error,
        String code,
        String message,
        String path,
        String correlationId,
        String clientRefId,       // omitted when X-Client-Ref-ID header was not present
        List<FieldError> fieldErrors,  // omitted when not a validation error
        Boolean retryable         // omitted unless transient failure
) {

    /**
     * Individual field-level validation failure, included in {@code fieldErrors} list.
     *
     * @param field         the request field that failed validation
     * @param rejectedValue the submitted value (omit for sensitive fields)
     * @param message       why the value was rejected
     */
    public record FieldError(String field, String rejectedValue, String message) {}
}
