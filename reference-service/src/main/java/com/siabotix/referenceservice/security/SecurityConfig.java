package com.siabotix.referenceservice.security;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtDecoders;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.util.StringUtils;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Stateless JWT Resource Server configuration.
 *
 * <p>JWT mode selection (evaluated in order):
 * <ol>
 *   <li>{@code security.jwt.local-secret} → HMAC-SHA256 symmetric key (local dev, no IdP needed)</li>
 *   <li>{@code security.jwt.jwk-set-uri} → explicit JWK endpoint</li>
 *   <li>{@code security.jwt.issuer-uri} → OIDC discovery</li>
 * </ol>
 *
 * <p>The JWT {@code email} claim becomes the principal ({@code Authentication.getName()}).
 * No role or permission claims are extracted from the JWT — authorization is
 * deferred to Phase 6b (OPA + External Authorization Service).
 */
@Configuration
@EnableWebSecurity
@EnableConfigurationProperties(SecurityProperties.class)
public class SecurityConfig {

    private final SecurityProperties securityProperties;
    private final AppAuthenticationEntryPoint authEntryPoint;
    private final AppAccessDeniedHandler accessDeniedHandler;

    public SecurityConfig(SecurityProperties securityProperties,
                          AppAuthenticationEntryPoint authEntryPoint,
                          AppAccessDeniedHandler accessDeniedHandler) {
        this.securityProperties = securityProperties;
        this.authEntryPoint = authEntryPoint;
        this.accessDeniedHandler = accessDeniedHandler;
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        String[] publicPaths = securityProperties.getPublicPaths().toArray(String[]::new);

        http
                .csrf(csrf -> csrf.disable())
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .exceptionHandling(eh -> eh
                        .authenticationEntryPoint(authEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler)
                )
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(publicPaths).permitAll()
                        .anyRequest().authenticated()
                )
                .oauth2ResourceServer(oauth2 -> oauth2
                        .authenticationEntryPoint(authEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler)
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter()))
                )
                .formLogin(form -> form.disable())
                .httpBasic(basic -> basic.disable());

        return http.build();
    }

    @Bean
    public JwtDecoder jwtDecoder() {
        SecurityProperties.Jwt jwtProps = securityProperties.getJwt();

        if (StringUtils.hasText(jwtProps.getLocalSecret())) {
            return buildLocalDecoder(jwtProps);
        }
        if (StringUtils.hasText(jwtProps.getJwkSetUri())) {
            return buildJwkDecoder(jwtProps);
        }
        if (StringUtils.hasText(jwtProps.getIssuerUri())) {
            return buildIssuerDecoder(jwtProps);
        }

        throw new IllegalStateException(
                "JWT security is not configured. Set one of: " +
                "security.jwt.local-secret, security.jwt.jwk-set-uri, or security.jwt.issuer-uri");
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        SecurityProperties.Cors corsProps = securityProperties.getCors();
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOriginPatterns(corsProps.getAllowedOrigins());
        config.setAllowedMethods(corsProps.getAllowedMethods());
        config.setAllowedHeaders(corsProps.getAllowedHeaders());
        config.setExposedHeaders(corsProps.getExposedHeaders());
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }

    // ── JWT decoder builders ──────────────────────────────────────────────────

    private NimbusJwtDecoder buildLocalDecoder(SecurityProperties.Jwt jwtProps) {
        SecretKeySpec key = new SecretKeySpec(
                jwtProps.getLocalSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key).build();

        List<OAuth2TokenValidator<Jwt>> validators = new ArrayList<>();
        validators.add(new JwtTimestampValidator());
        validators.add(new EmailClaimValidator());
        addAudienceValidator(validators, jwtProps);
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(validators));
        return decoder;
    }

    private NimbusJwtDecoder buildJwkDecoder(SecurityProperties.Jwt jwtProps) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(jwtProps.getJwkSetUri()).build();
        applyProdValidators(decoder, jwtProps);
        return decoder;
    }

    @SuppressWarnings("unchecked")
    private NimbusJwtDecoder buildIssuerDecoder(SecurityProperties.Jwt jwtProps) {
        NimbusJwtDecoder decoder = (NimbusJwtDecoder) JwtDecoders.fromIssuerLocation(jwtProps.getIssuerUri());
        applyProdValidators(decoder, jwtProps);
        return decoder;
    }

    private void applyProdValidators(NimbusJwtDecoder decoder, SecurityProperties.Jwt jwtProps) {
        List<OAuth2TokenValidator<Jwt>> validators = new ArrayList<>();
        validators.add(new JwtTimestampValidator());
        validators.add(new EmailClaimValidator());
        addAudienceValidator(validators, jwtProps);
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(validators));
    }

    private void addAudienceValidator(List<OAuth2TokenValidator<Jwt>> validators,
                                       SecurityProperties.Jwt jwtProps) {
        if (StringUtils.hasText(jwtProps.getAudience())) {
            validators.add(new AudienceValidator(jwtProps.getAudience()));
        }
    }

    private JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setPrincipalClaimName("email");
        return converter;
    }

    // ── Token validators ──────────────────────────────────────────────────────

    /**
     * Validates that the JWT contains an {@code email} claim.
     * The email becomes the identity key for all downstream operations.
     */
    private static class EmailClaimValidator implements OAuth2TokenValidator<Jwt> {
        @Override
        public OAuth2TokenValidatorResult validate(Jwt jwt) {
            if (StringUtils.hasText(jwt.getClaimAsString("email"))) {
                return OAuth2TokenValidatorResult.success();
            }
            return OAuth2TokenValidatorResult.failure(
                    new OAuth2Error("missing_email", "JWT must contain an 'email' claim", null));
        }
    }

    /**
     * Validates that the JWT audience ({@code aud}) contains the expected value.
     */
    private static class AudienceValidator implements OAuth2TokenValidator<Jwt> {
        private final String expectedAudience;

        AudienceValidator(String expectedAudience) {
            this.expectedAudience = expectedAudience;
        }

        @Override
        public OAuth2TokenValidatorResult validate(Jwt jwt) {
            if (jwt.getAudience() != null && jwt.getAudience().contains(expectedAudience)) {
                return OAuth2TokenValidatorResult.success();
            }
            return OAuth2TokenValidatorResult.failure(
                    new OAuth2Error("invalid_audience",
                            "Required audience '" + expectedAudience + "' not found in token", null));
        }
    }
}
