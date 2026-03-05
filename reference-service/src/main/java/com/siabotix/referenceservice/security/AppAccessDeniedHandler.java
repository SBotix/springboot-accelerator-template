package com.siabotix.referenceservice.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.siabotix.referenceservice.exception.ErrorCode;
import com.siabotix.referenceservice.filter.CorrelationIdFilter;
import com.siabotix.referenceservice.model.ApiError;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.Instant;

/**
 * Handles authorization failures (403 Forbidden).
 *
 * <p>Called when an authenticated user lacks the required role/permission.
 * Writes standard {@link ApiError} JSON directly to the response since
 * Spring Security exceptions bypass {@code @RestControllerAdvice}.
 */
@Component
public class AppAccessDeniedHandler implements AccessDeniedHandler {

    private static final Logger log = LoggerFactory.getLogger(AppAccessDeniedHandler.class);
    private final ObjectMapper objectMapper;

    public AppAccessDeniedHandler(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public void handle(HttpServletRequest request,
                       HttpServletResponse response,
                       AccessDeniedException accessDeniedException) throws IOException {

        String correlationId = getAttribute(request, CorrelationIdFilter.MDC_CORRELATION_ID, "unknown");
        String clientRefId = getAttribute(request, CorrelationIdFilter.MDC_CLIENT_REF_ID, null);
        String principal = request.getUserPrincipal() != null ? request.getUserPrincipal().getName() : "unknown";

        log.warn("Access denied [{}] path={} principal={} correlationId={}",
                ErrorCode.FORBIDDEN.getCode(), request.getRequestURI(), principal, correlationId);

        response.setHeader(CorrelationIdFilter.CORRELATION_ID_HEADER, correlationId);

        ApiError body = ApiError.builder()
                .timestamp(Instant.now())
                .status(HttpStatus.FORBIDDEN.value())
                .error(HttpStatus.FORBIDDEN.getReasonPhrase())
                .code(ErrorCode.FORBIDDEN.getCode())
                .message("You do not have permission to access this resource")
                .path(request.getRequestURI())
                .correlationId(correlationId)
                .clientRefId(clientRefId)
                .build();

        response.setStatus(HttpStatus.FORBIDDEN.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), body);
    }

    private String getAttribute(HttpServletRequest request, String name, String fallback) {
        Object value = request.getAttribute(name);
        return value != null ? value.toString() : fallback;
    }
}
