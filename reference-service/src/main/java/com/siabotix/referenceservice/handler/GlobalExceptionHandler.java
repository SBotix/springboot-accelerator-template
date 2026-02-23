package com.siabotix.referenceservice.handler;

import com.siabotix.referenceservice.exception.BusinessException;
import com.siabotix.referenceservice.exception.NotFoundException;
import com.siabotix.referenceservice.filter.CorrelationIdFilter;
import com.siabotix.referenceservice.model.ApiError;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Phase 2 — Centralised exception handler for all application controllers.
 *
 * <p>Scoped to {@code com.siabotix.referenceservice} to exclude Spring Boot Actuator
 * controllers. Without scoping, this advice would intercept actuator endpoints and
 * return {@code ApiError} JSON instead of Prometheus metrics or health JSON.
 *
 * <p>Extends {@link ResponseEntityExceptionHandler} so Spring MVC exceptions
 * (e.g. {@code MethodArgumentNotValidException}) are overridden to return our
 * standard {@code ApiError} shape instead of the default Spring response.
 *
 * <p>All handlers read {@code correlationId} and {@code clientRefId} from request
 * attributes (set by {@link CorrelationIdFilter}) — never from MDC directly, as
 * MDC may be absent in edge cases.
 *
 * <p>Log levels:
 * <ul>
 *   <li>4xx — WARN, no stack trace (client mistake, not a system failure)</li>
 *   <li>5xx — ERROR, full stack trace</li>
 * </ul>
 */
@RestControllerAdvice(basePackages = "com.siabotix.referenceservice")
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    // ── Domain exceptions ─────────────────────────────────────────────────────

    // TODO (Phase 2): @ExceptionHandler(NotFoundException.class) → 404 ApiError, log WARN

    // TODO (Phase 2): @ExceptionHandler(BusinessException.class) → 422/409 ApiError, log WARN

    // ── Validation exceptions ─────────────────────────────────────────────────

    // TODO (Phase 2): @ExceptionHandler(ConstraintViolationException.class) → 400 + fieldErrors
    //   NOTE: NOT handled by ResponseEntityExceptionHandler — falls to catch-all (500) without this

    // TODO (Phase 2): @ExceptionHandler(MethodArgumentTypeMismatchException.class) → 400
    //   NOTE: Default Spring returns 500 for wrong path variable type — must override to 400

    // ── ResponseEntityExceptionHandler overrides ──────────────────────────────

    // TODO (Phase 2): override handleMethodArgumentNotValid → 400 + fieldErrors

    // TODO (Phase 2): override handleHttpMessageNotReadable → 400 (malformed JSON body)

    // TODO (Phase 2): override handleMissingServletRequestParameter → 400

    // TODO (Phase 2): override handleHttpRequestMethodNotSupported → 405

    // TODO (Phase 2): override handleHttpMediaTypeNotSupported → 415

    // ── Catch-all ─────────────────────────────────────────────────────────────

    // TODO (Phase 2): @ExceptionHandler(Exception.class) → 500 ApiError, log ERROR with full stack trace

    // ── Future ───────────────────────────────────────────────────────────────

    // TODO (FUTURE — Feign): @ExceptionHandler(DownstreamException.class) → 502/503/504 ApiError

    // ── Helper ───────────────────────────────────────────────────────────────

    private String getCorrelationId(HttpServletRequest request) {
        Object id = request.getAttribute(CorrelationIdFilter.MDC_CORRELATION_ID);
        return id != null ? id.toString() : "unknown";
    }

    private String getClientRefId(HttpServletRequest request) {
        Object id = request.getAttribute(CorrelationIdFilter.MDC_CLIENT_REF_ID);
        return id != null ? id.toString() : null;
    }
}
