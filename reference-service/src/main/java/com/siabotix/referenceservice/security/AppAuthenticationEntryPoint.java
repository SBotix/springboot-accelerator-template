package com.siabotix.referenceservice.security;

/**
 * FUTURE (Spring Security) — Handles authentication failures (401 Unauthorized).
 *
 * <p>This class is a stub. It will be fully implemented when Spring Security is introduced.
 *
 * <p>Activation steps:
 * <ol>
 *   <li>Add {@code spring-boot-starter-security} to {@code build.gradle.kts}</li>
 *   <li>Create {@code SecurityConfig} and wire this bean via
 *       {@code http.exceptionHandling(e -> e.authenticationEntryPoint(this))}</li>
 * </ol>
 *
 * <p>Design rules:
 * <ul>
 *   <li>Implements {@code AuthenticationEntryPoint}</li>
 *   <li>Writes {@code ApiError} JSON with status 401 and {@code ErrorCode.UNAUTHENTICATED}
 *       directly to {@code HttpServletResponse} — does NOT forward to any URL</li>
 *   <li>Reads {@code correlationId} and {@code clientRefId} from request attributes
 *       (set by {@link com.siabotix.referenceservice.filter.CorrelationIdFilter})</li>
 *   <li>Echoes {@code X-Correlation-ID} in the response header</li>
 * </ul>
 *
 * <p>Note: Spring Security exceptions bypass {@code @RestControllerAdvice} entirely —
 * they must be handled here, not in {@code GlobalExceptionHandler}.
 */
// TODO (FUTURE — Spring Security): implement when spring-boot-starter-security is added
public class AppAuthenticationEntryPoint {
    // Stub — see Javadoc for activation instructions
}
