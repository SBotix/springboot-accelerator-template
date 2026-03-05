package com.siabotix.referenceservice.handler;

import com.siabotix.referenceservice.exception.BusinessException;
import com.siabotix.referenceservice.exception.ErrorCode;
import com.siabotix.referenceservice.exception.NotFoundException;
import com.siabotix.referenceservice.filter.CorrelationIdFilter;
import com.siabotix.referenceservice.model.ApiError;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import org.apache.catalina.connector.ClientAbortException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.jpa.JpaSystemException;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Phase 2 — Centralised exception handler for all application controllers.
 *
 * <p>Extends {@link ResponseEntityExceptionHandler} so Spring MVC exceptions are
 * overridden to return our standard {@code ApiError} shape.
 *
 * <p>All handlers read {@code correlationId} and {@code clientRefId} from request
 * attributes (set by {@link CorrelationIdFilter}) — not from MDC, for reliability in edge cases.
 *
 * <p>Log levels: 4xx → WARN (no stack trace), 5xx → ERROR (full stack trace).
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    // ── Domain exceptions ─────────────────────────────────────────────────────

    @ExceptionHandler(NotFoundException.class)
    public ResponseEntity<ApiError> handleNotFound(NotFoundException ex, HttpServletRequest request) {
        log.warn("Resource not found [{}] path={} meta={}",
                ex.getErrorCode().getCode(), request.getRequestURI(), ex.getMeta());

        return buildResponse(ex.getErrorCode(), ex.getMessage(), request, null, null);
    }

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiError> handleBusiness(BusinessException ex, HttpServletRequest request) {
        log.warn("Business rule violation [{}] path={} meta={}",
                ex.getErrorCode().getCode(), request.getRequestURI(), ex.getMeta());

        // OPTIMISTIC_LOCK_CONFLICT is safe to retry — signal the client explicitly
        boolean retryable = ex.getErrorCode() == ErrorCode.OPTIMISTIC_LOCK_CONFLICT;
        return buildResponse(ex.getErrorCode(), ex.getMessage(), request, null, retryable ? true : null);
    }

    // ── Validation exceptions ─────────────────────────────────────────────────

    /**
     * {@code @Validated} on path/query params — NOT handled by ResponseEntityExceptionHandler.
     * Without this handler it falls to the catch-all and incorrectly returns 500.
     */
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiError> handleConstraintViolation(ConstraintViolationException ex,
                                                               HttpServletRequest request) {
        List<ApiError.FieldError> fieldErrors = ex.getConstraintViolations().stream()
                .map(cv -> new ApiError.FieldError(
                        extractFieldName(cv),
                        cv.getInvalidValue() != null ? cv.getInvalidValue().toString() : null,
                        cv.getMessage()))
                .collect(Collectors.toList());

        log.warn("Constraint violation path={} fields={}", request.getRequestURI(), fieldErrors.size());

        return buildResponse(ErrorCode.VALIDATION_FAILED, "Validation failed", request, fieldErrors, null);
    }

    /**
     * Wrong type in URL path variable (e.g. {@code /users/abc} for a Long ID).
     * Default Spring behaviour returns 500 for a client mistake — must explicitly override to 400.
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiError> handleTypeMismatch(MethodArgumentTypeMismatchException ex,
                                                        HttpServletRequest request) {
        String message = String.format("Invalid value '%s' for parameter '%s'",
                ex.getValue(), ex.getName());
        log.warn("Type mismatch path={} param={}", request.getRequestURI(), ex.getName());

        return buildResponse(ErrorCode.INVALID_PATH_VARIABLE, message, request, null, null);
    }

    // ── ResponseEntityExceptionHandler overrides ──────────────────────────────

    /** {@code @Valid} fails on request body — override to return standard ApiError with fieldErrors. */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
                                                                   HttpHeaders headers,
                                                                   HttpStatusCode status,
                                                                   WebRequest request) {
        List<ApiError.FieldError> fieldErrors = ex.getBindingResult().getFieldErrors().stream()
                .map(fe -> new ApiError.FieldError(
                        fe.getField(),
                        fe.getRejectedValue() != null ? fe.getRejectedValue().toString() : null,
                        fe.getDefaultMessage()))
                .collect(Collectors.toList());

        log.warn("Validation failed path={} fields={}", getPath(request), fieldErrors.size());

        ApiError body = buildApiError(ErrorCode.VALIDATION_FAILED, "Validation failed",
                getPath(request), getCorrelationId(request), getClientRefId(request),
                fieldErrors, null);
        return ResponseEntity.badRequest().body(body);
    }

    /** Malformed JSON body — override to return safe message without exposing parse details. */
    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex,
                                                                   HttpHeaders headers,
                                                                   HttpStatusCode status,
                                                                   WebRequest request) {
        log.warn("Unreadable request body path={}", getPath(request));

        ApiError body = buildApiError(ErrorCode.INVALID_REQUEST_FORMAT,
                "Request body is missing or contains invalid JSON",
                getPath(request), getCorrelationId(request), getClientRefId(request), null, null);
        return ResponseEntity.badRequest().body(body);
    }

    /** Required query param absent. */
    @Override
    protected ResponseEntity<Object> handleMissingServletRequestParameter(MissingServletRequestParameterException ex,
                                                                            HttpHeaders headers,
                                                                            HttpStatusCode status,
                                                                            WebRequest request) {
        String message = "Required parameter '" + ex.getParameterName() + "' is missing";
        log.warn("Missing parameter path={} param={}", getPath(request), ex.getParameterName());

        ApiError body = buildApiError(ErrorCode.MISSING_REQUIRED_PARAMETER, message,
                getPath(request), getCorrelationId(request), getClientRefId(request), null, null);
        return ResponseEntity.badRequest().body(body);
    }

    /**
     * No handler found for the requested path — Spring 6.2+ throws {@code NoResourceFoundException}
     * (replacing the old "No mapping found" WARN from DispatcherServlet). Without this override,
     * the parent returns RFC 9457 {@code ProblemDetail} JSON instead of our {@code ApiError} shape.
     */
    @Override
    protected ResponseEntity<Object> handleNoResourceFoundException(NoResourceFoundException ex,
                                                                     HttpHeaders headers,
                                                                     HttpStatusCode status,
                                                                     WebRequest request) {
        String message = "The requested resource was not found: " + ex.getResourcePath();
        log.warn("No resource found path={}", getPath(request));

        ApiError body = buildApiError(ErrorCode.RESOURCE_NOT_FOUND, message,
                getPath(request), getCorrelationId(request), getClientRefId(request), null, null);
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(body);
    }

    /** Wrong HTTP method (e.g. DELETE on a GET-only endpoint). */
    @Override
    protected ResponseEntity<Object> handleHttpRequestMethodNotSupported(HttpRequestMethodNotSupportedException ex,
                                                                          HttpHeaders headers,
                                                                          HttpStatusCode status,
                                                                          WebRequest request) {
        String message = "HTTP method '" + ex.getMethod() + "' is not supported for this endpoint";
        log.warn("Method not supported path={} method={}", getPath(request), ex.getMethod());

        ApiError body = buildApiError(ErrorCode.UNSUPPORTED_HTTP_METHOD, message,
                getPath(request), getCorrelationId(request), getClientRefId(request), null, null);
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).body(body);
    }

    /** Wrong Content-Type header. */
    @Override
    protected ResponseEntity<Object> handleHttpMediaTypeNotSupported(HttpMediaTypeNotSupportedException ex,
                                                                      HttpHeaders headers,
                                                                      HttpStatusCode status,
                                                                      WebRequest request) {
        String message = "Media type '" + ex.getContentType() + "' is not supported";
        log.warn("Media type not supported path={} contentType={}", getPath(request), ex.getContentType());

        ApiError body = buildApiError(ErrorCode.UNSUPPORTED_MEDIA_TYPE, message,
                getPath(request), getCorrelationId(request), getClientRefId(request), null, null);
        return ResponseEntity.status(HttpStatus.UNSUPPORTED_MEDIA_TYPE).body(body);
    }

    // ── Database / persistence exceptions (Phase 3) ───────────────────────────

    /**
     * Unique constraint or FK violation from the DB layer.
     * Translated to 409 Conflict with DUPLICATE_RESOURCE code.
     * The service layer already checks for duplicates before saving, so this handler
     * is the safety net for race conditions between the check and the INSERT.
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiError> handleDataIntegrity(DataIntegrityViolationException ex,
                                                         HttpServletRequest request) {
        log.warn("Data integrity violation [{}] path={} cause={}",
                ErrorCode.DUPLICATE_RESOURCE.getCode(), request.getRequestURI(),
                ex.getMostSpecificCause().getMessage());

        return buildResponse(ErrorCode.DUPLICATE_RESOURCE,
                "The request conflicts with existing data. A duplicate value may already exist.",
                request, null, null);
    }

    /**
     * Concurrent update detected (requires {@code @Version} on entity — added in a future phase).
     * Translated to 409 Conflict with {@code retryable = true} so clients know to back off and retry.
     */
    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<ApiError> handleOptimisticLock(OptimisticLockingFailureException ex,
                                                          HttpServletRequest request) {
        log.warn("Optimistic lock conflict [{}] path={}",
                ErrorCode.OPTIMISTIC_LOCK_CONFLICT.getCode(), request.getRequestURI());

        return buildResponse(ErrorCode.OPTIMISTIC_LOCK_CONFLICT,
                "Concurrent update detected. Please fetch the latest version and retry.",
                request, null, true);
    }

    /**
     * Wraps constraint violations that surface only at transaction commit
     * (e.g. {@code @NotNull} validated by Hibernate Validator on flush).
     * These indicate a programming error or malformed input that slipped past
     * Bean Validation — mapped to 500 so they appear in ERROR dashboards.
     */
    @ExceptionHandler({TransactionSystemException.class, JpaSystemException.class})
    public ResponseEntity<ApiError> handleTransactionSystem(RuntimeException ex,
                                                             HttpServletRequest request) {
        log.error("Transaction / JPA system error path={}", request.getRequestURI(), ex);

        return buildResponse(ErrorCode.DATABASE_ERROR,
                "A database error occurred. Please try again later.", request, null, null);
    }

    /**
     * Client disconnected mid-response (e.g. browser tab closed, mobile network drop).
     * Not an application error — logged at DEBUG to suppress alert noise.
     */
    @ExceptionHandler(ClientAbortException.class)
    public ResponseEntity<ApiError> handleClientAbort(ClientAbortException ex,
                                                       HttpServletRequest request) {
        log.debug("Client aborted connection path={}", request.getRequestURI());
        // No response body — the client is gone; the container will ignore this anyway
        return ResponseEntity.status(HttpStatus.NO_CONTENT).build();
    }

    // ── Catch-all ─────────────────────────────────────────────────────────────

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> handleUnexpected(Exception ex, HttpServletRequest request) {
        log.error("Unexpected error path={}", request.getRequestURI(), ex);

        return buildResponse(ErrorCode.UNEXPECTED_ERROR,
                "An unexpected error occurred. Please try again later.", request, null, null);
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private ResponseEntity<ApiError> buildResponse(ErrorCode errorCode,
                                                    String message,
                                                    HttpServletRequest request,
                                                    List<ApiError.FieldError> fieldErrors,
                                                    Boolean retryable) {
        ApiError body = buildApiError(errorCode, message, request.getRequestURI(),
                getCorrelationId(request), getClientRefId(request), fieldErrors, retryable);
        return ResponseEntity.status(errorCode.getHttpStatus()).body(body);
    }

    private ApiError buildApiError(ErrorCode errorCode,
                                    String message,
                                    String path,
                                    String correlationId,
                                    String clientRefId,
                                    List<ApiError.FieldError> fieldErrors,
                                    Boolean retryable) {
        return ApiError.builder()
                .timestamp(Instant.now())
                .status(errorCode.getHttpStatus().value())
                .error(errorCode.getHttpStatus().getReasonPhrase())
                .code(errorCode.getCode())
                .message(message)
                .path(path)
                .correlationId(correlationId)
                .clientRefId(clientRefId)  // null → omitted by @JsonInclude(NON_NULL)
                .fieldErrors(fieldErrors)  // null → omitted
                .retryable(retryable)      // null → omitted
                .build();
    }

    private String getCorrelationId(HttpServletRequest request) {
        Object id = request.getAttribute(CorrelationIdFilter.MDC_CORRELATION_ID);
        return id != null ? id.toString() : "unknown";
    }

    private String getClientRefId(HttpServletRequest request) {
        Object id = request.getAttribute(CorrelationIdFilter.MDC_CLIENT_REF_ID);
        return id != null ? id.toString() : null;
    }

    // WebRequest variants used by ResponseEntityExceptionHandler overrides
    private String getCorrelationId(WebRequest request) {
        Object id = request.getAttribute(CorrelationIdFilter.MDC_CORRELATION_ID,
                WebRequest.SCOPE_REQUEST);
        return id != null ? id.toString() : "unknown";
    }

    private String getClientRefId(WebRequest request) {
        Object id = request.getAttribute(CorrelationIdFilter.MDC_CLIENT_REF_ID,
                WebRequest.SCOPE_REQUEST);
        return id != null ? id.toString() : null;
    }

    private String getPath(WebRequest request) {
        if (request instanceof ServletWebRequest swr) {
            return swr.getRequest().getRequestURI();
        }
        return request.getDescription(false);
    }

    private String extractFieldName(ConstraintViolation<?> cv) {
        String path = cv.getPropertyPath().toString();
        // Strip method name prefix for @Validated controller params (e.g. "getByType.type" → "type")
        int dot = path.lastIndexOf('.');
        return dot >= 0 ? path.substring(dot + 1) : path;
    }
}
