package com.siabotix.referenceservice.controller;

import com.siabotix.referenceservice.exception.ErrorCode;
import com.siabotix.referenceservice.filter.CorrelationIdFilter;
import com.siabotix.referenceservice.model.ApiError;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.web.servlet.error.ErrorController;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;


import java.time.Instant;

/**
 * Phase 2 — Fallback error controller for errors that bypass {@code @RestControllerAdvice}.
 *
 * <p>Spring Boot routes container-level errors (e.g. no handler found, 404 before
 * dispatcher, uncaught servlet exceptions) to {@code /error}. Without this controller
 * those responses would use Spring Boot's default Whitelabel format instead of
 * our standard {@code ApiError} shape.
 *
 * <p>This controller is the last line of defence — it catches what
 * {@link GlobalExceptionHandler} cannot.
 */
@RestController
@RequestMapping("${server.error.path:${error.path:/error}}")
public class AppErrorController implements ErrorController {

    @GetMapping
    @PostMapping
    @PutMapping
    @DeleteMapping
    @PatchMapping
    public ResponseEntity<ApiError> handleError(HttpServletRequest request) {
        // TODO (Phase 2): read javax.servlet.error.status_code attribute for HTTP status
        // TODO (Phase 2): determine if 404 or 500 and build appropriate ApiError
        // TODO (Phase 2): read correlationId from request attribute set by CorrelationIdFilter
        return ResponseEntity.status(500).body(
                ApiError.builder()
                        .timestamp(Instant.now())
                        .status(500)
                        .error("Internal Server Error")
                        .code(ErrorCode.UNEXPECTED_ERROR.getCode())
                        .message("An unexpected error occurred")
                        .path(request.getRequestURI())
                        .correlationId(resolveCorrelationId(request))
                        .build()
        );
    }

    private String resolveCorrelationId(HttpServletRequest request) {
        Object id = request.getAttribute(CorrelationIdFilter.MDC_CORRELATION_ID);
        return id != null ? id.toString() : "unknown";
    }
}
