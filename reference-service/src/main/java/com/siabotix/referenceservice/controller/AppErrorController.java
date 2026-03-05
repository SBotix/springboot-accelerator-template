package com.siabotix.referenceservice.controller;

import com.siabotix.referenceservice.exception.ErrorCode;
import com.siabotix.referenceservice.filter.CorrelationIdFilter;
import com.siabotix.referenceservice.model.ApiError;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.web.servlet.error.ErrorController;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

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
 * {@link GlobalExceptionHandler} cannot (e.g. requests for unknown paths, 404s
 * before the DispatcherServlet picks a handler).
 *
 * <p>Reads {@code javax.servlet.error.status_code} attribute set by the container.
 * If absent (should not happen normally), defaults to 500.
 */
@RestController
@RequestMapping("${server.error.path:${error.path:/error}}")
public class AppErrorController implements ErrorController {

    @RequestMapping
    public ResponseEntity<ApiError> handleError(HttpServletRequest request) {
        int statusCode = resolveStatus(request);
        HttpStatus httpStatus = HttpStatus.resolve(statusCode);
        if (httpStatus == null) {
            httpStatus = HttpStatus.INTERNAL_SERVER_ERROR;
        }

        ErrorCode errorCode;
        String message;
        switch (httpStatus) {
            case NOT_FOUND -> {
                errorCode = ErrorCode.RESOURCE_NOT_FOUND;
                message = "The requested resource was not found: " + request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI);
            }
            case METHOD_NOT_ALLOWED -> {
                errorCode = ErrorCode.UNSUPPORTED_HTTP_METHOD;
                message = "The HTTP method is not allowed for this endpoint.";
            }
            case UNSUPPORTED_MEDIA_TYPE -> {
                errorCode = ErrorCode.UNSUPPORTED_MEDIA_TYPE;
                message = "The request Content-Type is not supported.";
            }
            case BAD_REQUEST -> {
                errorCode = ErrorCode.VALIDATION_FAILED;
                message = "The request is invalid or malformed.";
            }
            default -> {
                errorCode = ErrorCode.UNEXPECTED_ERROR;
                message = "An unexpected error occurred. Please try again later.";
            }
        }

        ApiError body = ApiError.builder()
                .timestamp(Instant.now())
                .status(httpStatus.value())
                .error(httpStatus.getReasonPhrase())
                .code(errorCode.getCode())
                .message(message)
                .path(resolveRequestPath(request))
                .correlationId(resolveCorrelationId(request))
                .clientRefId(resolveClientRefId(request))
                .build();

        return ResponseEntity.status(httpStatus).body(body);
    }

    private int resolveStatus(HttpServletRequest request) {
        Object statusAttr = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
        if (statusAttr instanceof Integer status) {
            return status;
        }
        return HttpStatus.INTERNAL_SERVER_ERROR.value();
    }

    private String resolveRequestPath(HttpServletRequest request) {
        // Prefer the original path that caused the error over /error
        Object originalUri = request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI);
        if (originalUri != null) {
            return originalUri.toString();
        }
        return request.getRequestURI();
    }

    private String resolveCorrelationId(HttpServletRequest request) {
        Object id = request.getAttribute(CorrelationIdFilter.MDC_CORRELATION_ID);
        return id != null ? id.toString() : "unknown";
    }

    private String resolveClientRefId(HttpServletRequest request) {
        Object id = request.getAttribute(CorrelationIdFilter.MDC_CLIENT_REF_ID);
        return id != null ? id.toString() : null;
    }
}
