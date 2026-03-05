package com.siabotix.referenceservice.exception;

import org.springframework.http.HttpStatus;

/**
 * Phase 2 — Central registry of all application error types.
 *
 * <p>Each constant carries an HTTP status and a unique internal code. Clients receive the
 * internal code in the {@code code} field of {@code ApiError} and can use it for precise
 * error handling without relying on HTTP status alone.
 *
 * <p>Code group conventions:
 * <ul>
 *   <li>{@code ERR_1xxx} — Business rule violations</li>
 *   <li>{@code ERR_2xxx} — Not found</li>
 *   <li>{@code ERR_3xxx} — Validation</li>
 *   <li>{@code ERR_4xxx} — Auth / Authz (reserved — Spring Security future)</li>
 *   <li>{@code ERR_5xxx} — Infrastructure: DB, cache, downstream</li>
 * </ul>
 */
public enum ErrorCode {

    // ── Business rule violations (ERR_1xxx) ──────────────────────────────────
    BUSINESS_RULE_VIOLATION(HttpStatus.UNPROCESSABLE_ENTITY, "ERR_1001"),
    DUPLICATE_RESOURCE(HttpStatus.CONFLICT, "ERR_1002"),
    INVALID_STATE_TRANSITION(HttpStatus.UNPROCESSABLE_ENTITY, "ERR_1003"),
    /** Concurrent write conflict detected — client should retry with latest ETag/version. */
    OPTIMISTIC_LOCK_CONFLICT(HttpStatus.CONFLICT, "ERR_1004"),

    // ── Not found (ERR_2xxx) ─────────────────────────────────────────────────
    RESOURCE_NOT_FOUND(HttpStatus.NOT_FOUND, "ERR_2001"),

    // ── Validation (ERR_3xxx) ────────────────────────────────────────────────
    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "ERR_3001"),
    INVALID_REQUEST_FORMAT(HttpStatus.BAD_REQUEST, "ERR_3002"),
    INVALID_PATH_VARIABLE(HttpStatus.BAD_REQUEST, "ERR_3003"),
    MISSING_REQUIRED_PARAMETER(HttpStatus.BAD_REQUEST, "ERR_3004"),
    UNSUPPORTED_HTTP_METHOD(HttpStatus.METHOD_NOT_ALLOWED, "ERR_3005"),
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "ERR_3006"),

    // ── Auth / Authz (ERR_4xxx) — reserved for Spring Security ──────────────
    UNAUTHENTICATED(HttpStatus.UNAUTHORIZED, "ERR_4001"),
    FORBIDDEN(HttpStatus.FORBIDDEN, "ERR_4002"),

    // ── Infrastructure (ERR_5xxx) ────────────────────────────────────────────
    DATABASE_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "ERR_5001"),
    CACHE_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "ERR_5002"),
    DOWNSTREAM_ERROR(HttpStatus.BAD_GATEWAY, "ERR_5003"),
    DOWNSTREAM_TIMEOUT(HttpStatus.GATEWAY_TIMEOUT, "ERR_5004"),
    DOWNSTREAM_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "ERR_5005"),
    UNEXPECTED_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "ERR_5099");

    private final HttpStatus httpStatus;
    private final String code;

    ErrorCode(HttpStatus httpStatus, String code) {
        this.httpStatus = httpStatus;
        this.code = code;
    }

    public HttpStatus getHttpStatus() {
        return httpStatus;
    }

    public String getCode() {
        return code;
    }
}
