package com.siabotix.referenceservice.client;

import com.siabotix.referenceservice.filter.CorrelationIdFilter;
import feign.RequestInterceptor;
import feign.RequestTemplate;
import org.slf4j.MDC;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
/**
 * Forwards tracing headers and the JWT Authorization header on every outbound Feign call.
 *
 * <p>Headers propagated:
 * <ul>
 *   <li>{@code X-Correlation-ID} — from MDC (set by {@link CorrelationIdFilter})</li>
 *   <li>{@code X-Client-Ref-ID}  — from MDC (only if present)</li>
 *   <li>{@code Authorization}     — Bearer token from SecurityContext (service-to-service propagation)</li>
 * </ul>
 *
 * <p>Never generates or modifies correlation IDs — only forwards what was set by
 * {@link CorrelationIdFilter}.
 *
 * <p>Registered as a bean via {@link com.siabotix.referenceservice.config.FeignConfig}.
 */
public class CorrelationIdFeignInterceptor implements RequestInterceptor {

    @Override
    public void apply(RequestTemplate template) {
        String correlationId = MDC.get(CorrelationIdFilter.MDC_CORRELATION_ID);
        if (correlationId != null) {
            template.header(CorrelationIdFilter.CORRELATION_ID_HEADER, correlationId);
        }

        String clientRefId = MDC.get(CorrelationIdFilter.MDC_CLIENT_REF_ID);
        if (clientRefId != null) {
            template.header(CorrelationIdFilter.CLIENT_REF_ID_HEADER, clientRefId);
        }

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof JwtAuthenticationToken jwtAuth) {
            template.header("Authorization", "Bearer " + jwtAuth.getToken().getTokenValue());
        }
    }
}
