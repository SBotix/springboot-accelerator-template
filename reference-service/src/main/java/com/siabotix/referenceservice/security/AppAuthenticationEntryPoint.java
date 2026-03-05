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
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.Instant;

/**
 * Handles authentication failures (401 Unauthorized).
 *
 * <p>Spring Security exceptions bypass {@code @RestControllerAdvice} entirely,
 * so this handler writes the standard {@link ApiError} JSON directly to the response.
 *
 * <p>Reads {@code correlationId} and {@code clientRefId} from request attributes
 * set by {@link CorrelationIdFilter} (which runs before the security filter chain).
 */
@Component
public class AppAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private static final Logger log = LoggerFactory.getLogger(AppAuthenticationEntryPoint.class);
    private final ObjectMapper objectMapper;

    public AppAuthenticationEntryPoint(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public void commence(HttpServletRequest request,
                         HttpServletResponse response,
                         AuthenticationException authException) throws IOException {

        String correlationId = getAttribute(request, CorrelationIdFilter.MDC_CORRELATION_ID, "unknown");
        String clientRefId = getAttribute(request, CorrelationIdFilter.MDC_CLIENT_REF_ID, null);

        log.warn("Authentication failed [{}] path={} correlationId={} reason={}",
                ErrorCode.UNAUTHENTICATED.getCode(), request.getRequestURI(),
                correlationId, authException.getMessage());

        response.setHeader(CorrelationIdFilter.CORRELATION_ID_HEADER, correlationId);

        ApiError body = ApiError.builder()
                .timestamp(Instant.now())
                .status(HttpStatus.UNAUTHORIZED.value())
                .error(HttpStatus.UNAUTHORIZED.getReasonPhrase())
                .code(ErrorCode.UNAUTHENTICATED.getCode())
                .message("Authentication is required to access this resource")
                .path(request.getRequestURI())
                .correlationId(correlationId)
                .clientRefId(clientRefId)
                .build();

        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), body);
    }

    private String getAttribute(HttpServletRequest request, String name, String fallback) {
        Object value = request.getAttribute(name);
        return value != null ? value.toString() : fallback;
    }
}
