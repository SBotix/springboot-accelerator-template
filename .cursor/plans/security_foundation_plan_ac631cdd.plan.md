---
name: Security Foundation Plan
overview: Review the Phase 6 security plan, integrate it into the main accelerator plan as a layered Phase 6a (JWT Foundation) and Phase 6b (OPA + External Authorization), and define the implementation steps for Phase 6a to execute before finishing Phase 3 pending items.
todos:
  - id: review-update-main-plan
    content: Update spring_boot_accelerator_plan to add Phase 6a/6b sections, correct implementation order, and mark completed phases
    status: completed
  - id: step1-deps
    content: "Step 1: Add spring-boot-starter-security and spring-boot-starter-oauth2-resource-server to build.gradle.kts"
    status: completed
  - id: step2-security-config
    content: "Step 2: Create SecurityConfig.java — stateless filter chain, JWT resource server, public endpoints, wire 401/403 handlers"
    status: completed
  - id: step3-handlers
    content: "Step 3: Implement AppAuthenticationEntryPoint (401) and AppAccessDeniedHandler (403) — ApiError JSON response with correlationId"
    status: completed
  - id: step4-jwt-extractor
    content: "Step 4: Create JwtIdentityExtractor — extract email claim from validated JWT"
    status: completed
  - id: step5-properties
    content: "Step 5: Create SecurityProperties (@ConfigurationProperties) for JWT and CORS settings"
    status: completed
  - id: step6-cors
    content: "Step 6: Create CorsConfig — profile-aware CORS with configurable origins"
    status: completed
  - id: step7-local-jwt
    content: "Step 7: Local dev mode — application-local.yaml with HMAC key + generate-local-jwt.sh script"
    status: completed
  - id: step8-wire-principal
    content: "Step 8: Replace all 'system' createdBy/updatedBy in ReferenceService with SecurityContext principal email"
    status: completed
  - id: step9-yaml-config
    content: "Step 9: Add security config block to application.yaml"
    status: completed
  - id: step10-filter-order
    content: "Step 10: Verify CorrelationIdFilter runs before Spring Security filter chain"
    status: completed
  - id: step11-test
    content: "Step 11: Test — 401 without token, 200 with valid JWT, correlationId on error responses, createdBy from JWT"
    status: completed
isProject: false
---

# Security Foundation — Phase 6a Implementation Plan

## Review of `phase_6_security_implementation_plan.md`

The Phase 6 plan is architecturally sound but has several issues that need correction before implementation:

### Issues Found

- **Naming conflict**: The plan labels itself "Phase 2" but must be Phase 6 in the main accelerator plan (Phases 1-5 exist and 1/2/3/5 are completed).
- **WebFlux dependency**: Step 1 lists `spring-boot-starter-webflux` — adding this to a Spring MVC project creates a dual-stack conflict. Replace with `RestClient` (built into Spring Boot 3.2+, already available via `spring-boot-starter-web`). This applies to Phase 6b's `AuthorizationServiceClient`.
- **Build tool mismatch**: Section 16.1 shows `pom.xml` — project uses Gradle Kotlin DSL.
- **Prohibited JWT claims too strict**: The plan says `scp` (scope) "must NOT be present" — most OIDC providers (Entra ID, Ping, Auth0) include `scope` by default. Change to "ignored" (not read for authorization purposes), not "prohibited" (token rejected).
- **Missing Spring Boot 3.x API updates**: Step 4 uses the deprecated `.oauth2ResourceServer().jwt()` chain. Spring Boot 3.x requires the lambda DSL: `.oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> ...))`.
- **Local development friction**: The HMAC mock JWT approach is good, but needs a concrete token-generation script or endpoint so developers can test with Postman without external tooling.

### What Is Already In Place

- [ErrorCode.java](reference-service/src/main/java/com/siabotix/referenceservice/exception/ErrorCode.java): `UNAUTHENTICATED` (ERR_4001, 401) and `FORBIDDEN` (ERR_4002, 403) are already defined.
- [AppAuthenticationEntryPoint.java](reference-service/src/main/java/com/siabotix/referenceservice/security/AppAuthenticationEntryPoint.java): Stub with design rules documented.
- [AppAccessDeniedHandler.java](reference-service/src/main/java/com/siabotix/referenceservice/security/AppAccessDeniedHandler.java): Stub with design rules documented.
- `CorrelationIdFilter` already sets correlationId/clientRefId as request attributes, which the security handlers need.

---

## Layered Implementation Strategy

```mermaid
flowchart TD
    subgraph phase6a [Phase 6a — JWT Security Foundation]
        deps[Add security dependencies]
        secConfig[SecurityConfig filter chain]
        jwtExtract[JwtIdentityExtractor]
        entryPoint[Wire 401/403 handlers]
        cors[CorsConfig]
        localJwt["Local mock JWT (HMAC)"]
        secHeaders[Secure defaults + headers]
        principal["Wire SecurityContext to createdBy/updatedBy"]
    end

    subgraph phase6b [Phase 6b — OPA + Authorization]
        opaDocker[OPA in Docker Compose]
        authzService[External Auth Service mock]
        redisAuthz[Redis authorization cache]
        opaClient[OPA evaluation client]
        authzFilter[AuthorizationResolutionFilter]
        resilience[Resilience4j circuit breaker]
        authzMetrics[Authorization observability]
    end

    subgraph phase3Pending [Phase 3 Pending]
        cacheValidate[Step 7 — Cache validation]
        dockerRebuild[Step 8 — Docker rebuild]
        commitAll[Step 9/G — Commit]
    end

    phase6a --> phase3Pending
    phase3Pending --> phase6b
```



---

## Phase 6a — JWT Security Foundation (Implement Now)

### Step 1 — Add Dependencies

In [build.gradle.kts](reference-service/build.gradle.kts), add:

```kotlin
implementation("org.springframework.boot:spring-boot-starter-security")
implementation("org.springframework.boot:spring-boot-starter-oauth2-resource-server")
```

`spring-security-oauth2-jose` is transitively included by `spring-boot-starter-oauth2-resource-server` — no need to add explicitly. `Resilience4j` is deferred to Phase 6b.

### Step 2 — SecurityConfig.java

New file: `security/SecurityConfig.java`

Core filter chain configuration:

- Stateless session (`SessionCreationPolicy.STATELESS`)
- CSRF disabled (stateless API)
- Public endpoints: `/actuator/health`, `/actuator/info`, `/actuator/prometheus`, `/v3/api-docs/**`, `/swagger-ui/**`
- All other endpoints require authentication
- JWT resource server with `jwtDecoder` bean
- Wire `AppAuthenticationEntryPoint` and `AppAccessDeniedHandler`
- Security headers: `X-Content-Type-Options`, `X-Frame-Options`, HSTS (prod profile)
- No form login, no HTTP Basic

### Step 3 — Implement 401/403 Handlers

Convert existing stubs in [AppAuthenticationEntryPoint.java](reference-service/src/main/java/com/siabotix/referenceservice/security/AppAuthenticationEntryPoint.java) and [AppAccessDeniedHandler.java](reference-service/src/main/java/com/siabotix/referenceservice/security/AppAccessDeniedHandler.java):

Both handlers must:

- Implement `AuthenticationEntryPoint` / `AccessDeniedHandler` respectively
- Write `ApiError` JSON directly to `HttpServletResponse` using `ObjectMapper`
- Use `ErrorCode.UNAUTHENTICATED` (ERR_4001) / `ErrorCode.FORBIDDEN` (ERR_4002) from existing enum
- Read `correlationId` and `clientRefId` from request attributes (set by `CorrelationIdFilter`)
- Echo `X-Correlation-ID` in response header
- Log at WARN level with correlationId (not ERROR — these are client-caused)

### Step 4 — JwtIdentityExtractor

New file: `security/JwtIdentityExtractor.java`

- Reads `email` claim from validated `Jwt` object
- Returns it as the principal identity used downstream
- Throws 401 if `email` claim is absent
- No role/permission extraction from JWT (deferred to Phase 6b)

### Step 5 — SecurityProperties

New file: `security/SecurityProperties.java`

`@ConfigurationProperties(prefix = "security")` for:

- `jwt.issuer-uri`, `jwt.jwk-set-uri`, `jwt.audience`, `jwt.local-secret`
- `cors.allowed-origins`, `cors.allowed-methods`
- `public-paths` (list of paths exempt from authentication)

### Step 6 — CorsConfig

New file: `security/CorsConfig.java`

- Configurable origins via `SecurityProperties.cors`
- `local` profile: allow `localhost:*` origins
- `prod` profile: restrict to explicit origins from config
- Standard headers + `X-Correlation-ID` in exposed headers

### Step 7 — Local Development Mode (Mock JWT)

Add `application-local.yaml` configuration for local JWT:

- Symmetric HMAC key (HS256) for local token signing
- Disable external issuer validation in `local` profile
- Audience set to `reference-service`

Create a utility script (`scripts/generate-local-jwt.sh`) that generates a valid test JWT with `email` claim using the local HMAC secret. This lets developers get a token for Postman without any external IdP.

### Step 8 — Wire SecurityContext Principal

Update [ReferenceService.java](reference-service/src/main/java/com/siabotix/referenceservice/service/ReferenceService.java) — replace all `"system"` placeholders for `createdBy`/`updatedBy` with the authenticated user's email from `SecurityContextHolder`:

```java
// Lines 175, 214, 269, etc. currently have:
entity.setCreatedBy("system"); // Phase 4+: replace with SecurityContext principal
// Replace with:
entity.setCreatedBy(SecurityContextHolder.getContext().getAuthentication().getName());
```

### Step 9 — application.yaml Security Config

Add to existing [application.yaml](reference-service/src/main/resources/application.yaml):

```yaml
security:
  jwt:
    issuer-uri: ${JWT_ISSUER_URI:}
    audience: ${JWT_AUDIENCE:reference-service}
    local-secret: ${JWT_LOCAL_SECRET:}
  cors:
    allowed-origins: ${CORS_ALLOWED_ORIGINS:http://localhost:4200,http://localhost:3000}
```

Profile-specific `application-local.yaml`:

```yaml
security:
  jwt:
    local-secret: this-is-a-local-dev-secret-minimum-32-chars-long
  cors:
    allowed-origins: "*"
```

### Step 10 — Update CorrelationIdFilter Order

Ensure [CorrelationIdFilter](reference-service/src/main/java/com/siabotix/referenceservice/filter/CorrelationIdFilter.java) runs BEFORE Spring Security's filter chain so that `correlationId` is available in the 401/403 handlers. Current `@Order(1)` should be verified as `Ordered.HIGHEST_PRECEDENCE + 1` or equivalent.

### Step 11 — Test

- `GET /actuator/health` — 200 (public, no token needed)
- `GET /api/v1/reference/types` without token — 401 with `ApiError` JSON containing `ERR_4001` and `correlationId`
- `GET /api/v1/reference/types` with valid local JWT — 200
- `GET /api/v1/reference/types` with expired JWT — 401
- `POST /api/v1/reference` with valid JWT — 201, `createdBy` shows email from JWT
- Verify `X-Correlation-ID` header is present on 401 responses

---

## Changes to Main Plan (`spring_boot_accelerator_plan`)

The main plan needs these updates:

- **Add Phase 6a** section after Phase 5 — JWT Security Foundation (as detailed above)
- **Add Phase 6b** section — OPA + External Authorization + Redis Auth Cache (future, references the full Phase 6 plan)
- **Update Phase 2 description**: Remove "FUTURE stubs" label from security package files since Phase 6a activates them
- **Update implementation order**: Phase 1 (done) -> Phase 2 (done) -> Phase 5 (done) -> Phase 3 (mostly done) -> **Phase 6a** -> Phase 3 pending (cache/Docker/commit) -> Phase 4 -> Phase 6b
- **Update dependencies section** in Phase 2: add `spring-boot-starter-security` and `spring-boot-starter-oauth2-resource-server`
- **Remove `spring-boot-starter-webflux`** from any future dependency list — use `RestClient` instead (Phase 6b)
- **Update Docker Compose section**: Add OPA service placeholder for Phase 6b

---

## Phase 3 Pending Items (After Phase 6a)

These items from the Phase 3 plans remain to be completed after security is in place:

- **Phase 3 Implementation Step 7** — Cache validation (verify cache hit/miss/evict behavior)
- **Phase 3 Implementation Step 8** — Docker rebuild with secured endpoints
- **Phase 3 Implementation Step 9** — Commit Phase 3 changes
- **Phase 3 Extensions Step G** — Docker rebuild + full 14-endpoint integration test + commit
- **TODO line 86** in `ReferenceService.getByType()` — decide if single-type endpoint should also accept `activeOnly` and date-window params (the bulk endpoints already cover this use case)

---

## Files Created/Modified Summary

**New files (Phase 6a):**

- `security/SecurityConfig.java`
- `security/JwtIdentityExtractor.java`
- `security/SecurityProperties.java`
- `security/CorsConfig.java`
- `src/main/resources/application-local.yaml`
- `scripts/generate-local-jwt.sh`

**Modified files:**

- `build.gradle.kts` — 2 new dependencies
- `application.yaml` — security config block
- `security/AppAuthenticationEntryPoint.java` — implement from stub
- `security/AppAccessDeniedHandler.java` — implement from stub
- `service/ReferenceService.java` — replace `"system"` with SecurityContext principal
- `filter/CorrelationIdFilter.java` — verify filter ordering
- Main plan `.plan.md` — add Phase 6a/6b sections

