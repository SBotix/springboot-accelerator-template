package com.siabotix.referenceservice.security;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * Externalised security configuration bound from {@code security.*} properties.
 *
 * <p>JWT mode is determined by which properties are set:
 * <ul>
 *   <li>{@code security.jwt.local-secret} present → HMAC symmetric key (local/dev)</li>
 *   <li>{@code security.jwt.issuer-uri} present → OIDC discovery (prod)</li>
 *   <li>{@code security.jwt.jwk-set-uri} present → explicit JWK endpoint (prod fallback)</li>
 * </ul>
 */
@Data
@ConfigurationProperties(prefix = "security")
public class SecurityProperties {

    private Jwt jwt = new Jwt();
    private Cors cors = new Cors();

    private List<String> publicPaths = List.of(
            "/actuator/**",
            "/v3/api-docs/**",
            "/swagger-ui/**",
            "/mock/**"
    );

    private Iam iam = new Iam();

    @Data
    public static class Jwt {
        /** OIDC issuer URI for provider discovery (prod). */
        private String issuerUri;
        /** Explicit JWK Set URI when discovery is not available. */
        private String jwkSetUri;
        /** Expected audience claim value. */
        private String audience;
        /** HMAC-SHA256 symmetric key for local dev (min 32 chars). */
        private String localSecret;
    }

    @Data
    public static class Cors {
        private List<String> allowedOrigins = List.of("http://localhost:4200", "http://localhost:3000");
        private List<String> allowedMethods = List.of("GET", "POST", "PUT", "DELETE", "OPTIONS");
        private List<String> allowedHeaders = List.of("*");
        private List<String> exposedHeaders = List.of("X-Correlation-ID");
    }

    @Data
    public static class Iam {
        /** Base URL for the IAM Authorization API. Defaults to the in-process mock endpoint. */
        private String baseUrl = "http://localhost:8080/mock/iam";
    }
}
