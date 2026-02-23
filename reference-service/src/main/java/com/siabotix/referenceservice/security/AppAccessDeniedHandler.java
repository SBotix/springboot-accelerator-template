package com.siabotix.referenceservice.security;

/**
 * FUTURE (Spring Security) — Handles authorisation failures (403 Forbidden).
 *
 * <p>This class is a stub. It will be fully implemented when Spring Security is introduced.
 *
 * <p>Activation steps:
 * <ol>
 *   <li>Add {@code spring-boot-starter-security} to {@code build.gradle.kts}</li>
 *   <li>Create {@code SecurityConfig} and wire this bean via
 *       {@code http.exceptionHandling(e -> e.accessDeniedHandler(this))}</li>
 * </ol>
 *
 * <p>Design rules:
 * <ul>
 *   <li>Implements {@code AccessDeniedHandler}</li>
 *   <li>Writes {@code ApiError} JSON with status 403 and {@code ErrorCode.FORBIDDEN}
 *       directly to {@code HttpServletResponse}</li>
 *   <li>Called when an authenticated user lacks the required role/permission</li>
 *   <li>Reads {@code correlationId} and {@code clientRefId} from request attributes</li>
 * </ul>
 *
 * <p>Note: Spring Security exceptions bypass {@code @RestControllerAdvice} entirely —
 * they must be handled here, not in {@code GlobalExceptionHandler}.
 */
// TODO (FUTURE — Spring Security): implement when spring-boot-starter-security is added
public class AppAccessDeniedHandler {
    // Stub — see Javadoc for activation instructions
}
