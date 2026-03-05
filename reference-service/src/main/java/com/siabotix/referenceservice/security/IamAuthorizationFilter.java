package com.siabotix.referenceservice.security;

import com.siabotix.referenceservice.client.IamFeignClient;
import com.siabotix.referenceservice.security.iam.IamAuthorizationResponse;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.lang.NonNull;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Set;

/**
 * Authorization filter that calls the IAM API to check endpoint permissions
 * and stores the authorization response for data-level filtering.
 *
 * <p>Runs after Spring Security's JWT validation but before controllers.
 * Order is set to 0 (Spring Security filter chain defaults to -100).
 *
 * <p>Permission mapping:
 * <ul>
 *   <li>GET, HEAD → requires {@code viewOnlyAccess}</li>
 *   <li>POST, PUT, DELETE → requires {@code editAccess}</li>
 * </ul>
 *
 * <p>FAIL_CLOSED: if the IAM service is unreachable, access is denied.
 *
 * <p>The {@link IamAuthorizationResponse} is stored as a request attribute
 * ({@value #IAM_AUTHORIZATION_ATTRIBUTE}) for the service layer to apply
 * data-level inclusion/exclusion filtering.
 */
@Component
@Order(0)
public class IamAuthorizationFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(IamAuthorizationFilter.class);

    public static final String IAM_AUTHORIZATION_ATTRIBUTE = "IAM_AUTHORIZATION";

    private static final Set<String> READ_METHODS = Set.of("GET", "HEAD", "OPTIONS");

    private final IamFeignClient iamFeignClient;
    private final SecurityProperties securityProperties;
    private final AppAccessDeniedHandler accessDeniedHandler;
    private final AntPathMatcher pathMatcher = new AntPathMatcher();

    public IamAuthorizationFilter(IamFeignClient iamFeignClient,
                                  SecurityProperties securityProperties,
                                  AppAccessDeniedHandler accessDeniedHandler) {
        this.iamFeignClient = iamFeignClient;
        this.securityProperties = securityProperties;
        this.accessDeniedHandler = accessDeniedHandler;
    }

    @Override
    protected boolean shouldNotFilter(@NonNull HttpServletRequest request) {
        String path = request.getRequestURI();
        return securityProperties.getPublicPaths().stream()
                .anyMatch(pattern -> pathMatcher.match(pattern, path));
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request,
                                    @NonNull HttpServletResponse response,
                                    @NonNull FilterChain filterChain) throws ServletException, IOException {

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || "anonymousUser".equals(auth.getName())) {
            filterChain.doFilter(request, response);
            return;
        }

        String email = auth.getName();
        IamAuthorizationResponse iamResponse;

        try {
            iamResponse = iamFeignClient.authorize(email);
        } catch (Exception ex) {
            log.warn("IAM service call failed for email={} — FAIL_CLOSED (access denied)", email, ex);
            denyAccess(request, response, "IAM service unavailable — access denied");
            return;
        }

        // FAIL_CLOSED: null response or null/empty permissions → deny
        if (iamResponse == null
                || iamResponse.permissions() == null
                || iamResponse.permissions().isEmpty()) {
            log.warn("IAM returned null/empty response for email={} — FAIL_CLOSED", email);
            denyAccess(request, response, "IAM returned invalid authorization — access denied");
            return;
        }

        // Check endpoint-level permission (GET→viewOnlyAccess, POST→editAccess, etc.)
        String requiredPermission = resolveRequiredPermission(request.getMethod());
        if (!iamResponse.hasPermission(requiredPermission)) {
            log.warn("Permission denied: email={} method={} required={} had={}",
                    email, request.getMethod(), requiredPermission, iamResponse.permissions());
            denyAccess(request, response, "Insufficient permissions for " + request.getMethod());
            return;
        }

        // FAIL_CLOSED: resource filter present but malformed → deny
        if (iamResponse.resource() != null && !iamResponse.isResourceFilterValid()) {
            log.warn("IAM returned malformed resource filter for email={} resource={} — FAIL_CLOSED",
                    email, iamResponse.resource());
            denyAccess(request, response, "IAM returned malformed resource filter — access denied");
            return;
        }

        request.setAttribute(IAM_AUTHORIZATION_ATTRIBUTE, iamResponse);
        filterChain.doFilter(request, response);
    }

    private String resolveRequiredPermission(String httpMethod) {
        if (READ_METHODS.contains(httpMethod)) {
            return IamAuthorizationResponse.PERMISSION_VIEW;
        }
        return IamAuthorizationResponse.PERMISSION_EDIT;
    }

    private void denyAccess(HttpServletRequest request, HttpServletResponse response,
                            String reason) throws IOException {
        accessDeniedHandler.handle(request, response, new AccessDeniedException(reason));
    }
}
