# Phase 2 – Security Foundation Implementation Plan
Enterprise Spring Boot Golden Template

## Objective

Implement a pluggable, production-grade security foundation that:

- Works locally without external identity provider
- Uses JWT Resource Server pattern (identity validation only)
- Supports OAuth2 / OIDC
- Can switch to Microsoft Entra ID, Ping, or custom IdP via configuration only
- Enforces policy-driven authorization via OPA with distributed Redis caching
- Is stateless, horizontally scalable, and cloud-native

---

# Security Architecture Overview

Application Type:
OAuth2 Resource Server (JWT validation only)

Authentication:
Bearer Token (JWT) — carries identity only, never roles or permissions

Authorization:
Policy-driven via Open Policy Agent (OPA) using externally resolved permissions

No session state.
No token generation inside service.
No IdP coupling in business code.
No role claims in JWT.

---

## Architectural Principles

The following principles are non-negotiable design constraints for this system:

1. Authentication and authorization are strictly separated.
2. JWT carries identity only — never roles, permissions, or groups.
3. Authorization data is dynamically resolved after token validation.
4. Policies are externalized, version-controlled, and deployed via CI/CD.
5. Caching is distributed across pods — no local in-memory authorization state.
6. Services remain stateless at all times.

---

## Component Architecture

### Core Components

| Component | Role |
|---|---|
| Identity Provider (OIDC compliant) | Issues JWT tokens containing identity claims only |
| Backend Service (Spring Boot) | Validates JWT, resolves authorization, enforces policy |
| External Authorization Service | Single source of truth for role-to-permission mapping |
| Redis (Distributed Cache) | Shared authorization cache across all pods |
| OPA Sidecar | Evaluates Rego policies per-request |

### Kubernetes Deployment Model

**Per-pod containers:**
- Application container (Spring Boot service)
- OPA sidecar container (policy engine, localhost access only)

**Shared infrastructure:**
- Redis cluster
- External Authorization Service
- Identity Provider

OPA runs as a sidecar — not as a shared service — to eliminate network hops during policy evaluation.

---

---

# Step 1 – Dependency Setup

Add dependencies:

- spring-boot-starter-security
- spring-boot-starter-oauth2-resource-server
- spring-security-oauth2-jose
- spring-boot-starter-validation
- spring-boot-starter-data-redis
- spring-boot-starter-webflux (or RestClient for Authorization Service calls)
- resilience4j-spring-boot3 (circuit breaker for Authorization Service)

Purpose:
Enable JWT decoding, signature verification, distributed authorization caching via Redis, External Authorization Service client, and OPA evaluation client.

---

# Step 2 – Security Configuration Structure

Create package:

security/
  ├── SecurityConfig.java
  ├── JwtIdentityExtractor.java          ← extracts email from validated JWT
  ├── AuthorizationServiceClient.java    ← calls External Authorization API
  ├── RedisAuthorizationCache.java       ← distributed cache for roles + permissions
  ├── OpaEvaluationClient.java           ← sends policy evaluation request to OPA sidecar
  ├── AuthorizationResolutionFilter.java ← ties together identity → cache → authz → OPA
  ├── FailureHandlerConfig.java          ← FAIL_CLOSED / FAIL_OPEN policy
  ├── CorsConfig.java
  └── SecurityProperties.java

Goal:
Centralize all security logic in one module. No authorization logic may exist outside this package.

---

# Step 3 – Stateless Security Filter Chain

Configure:

- Disable session creation
- Disable CSRF for APIs
- Enforce HTTPS (prod profile)
- Configure CORS policy
- Define public endpoints (health, docs)
- Protect all other endpoints

Policy:
Any request must have valid JWT unless explicitly whitelisted.

---

# Step 4 – JWT Resource Server Configuration

Enable:

.oauth2ResourceServer().jwt()

Configure via properties:

spring.security.oauth2.resourceserver.jwt.issuer-uri
spring.security.oauth2.resourceserver.jwt.jwk-set-uri

Key Principle:
Never hard-code IdP values. All provider-specific values must live in configuration.

---

## JWT Payload Specification

### Required claims

```json
{
  "email": "user@company.com",
  "iss": "https://idp.example.com",
  "aud": "api",
  "exp": 9999999999
}
```

### Prohibited claims

The following claims must NOT be present in any JWT accepted by this service:

- `roles`
- `permissions`
- `groups`
- `scp` (used only for OAuth2 scope-bearing tokens, not role-bearing tokens)

JWT carries identity only. Authorization data is resolved dynamically after token validation.

---

## JWT Validation Sequence

Validation must occur in this exact order:

1. Validate signature using JWK endpoint (configured via `jwk-set-uri`)
2. Validate issuer (`iss` claim matches `issuer-uri`)
3. Validate audience (`aud` claim matches configured audience)
4. Validate expiration (`exp` claim is not in the past, with configured clock skew)
5. Extract `email` claim — this becomes the identity key for all downstream authorization lookups

If any step fails, return `401 Unauthorized` immediately. Do not proceed to authorization.

---

# Step 5 – Local Development Mode (No External IdP)

## Option A – Embedded Mock JWT Mode (Recommended)

Create a local profile:

application-local.yml

Disable external issuer validation.
Configure a symmetric test key.

Example:
- Define local HMAC secret
- Accept locally signed JWT tokens

Use a small CLI or Postman script to generate test tokens.

This avoids needing external identity provider.

---

## Option B – Local Keycloak (Optional)

Run containerized IdP locally.
Used only for integration testing.

Not required for basic development.

---

# Step 6 – Identity Extraction and Authorization Resolution

After JWT validation succeeds, extract the `email` claim from the token.

This value becomes the identity key used for:
- Redis cache lookup: `authz:{email}`
- External Authorization Service call: `GET /authorization/roles?email={email}`
- OPA input payload construction

The `email` claim is the only identity claim needed. No role or group claims are read from the JWT.

### JwtIdentityExtractor

Implement a lightweight extractor that:

- Reads `email` from the validated `Jwt` object
- Returns it as a typed identity object passed through the security context
- Throws `401` if `email` claim is absent

There is no `JwtAuthenticationConverter` role-mapping step. Provider pluggability is achieved by keeping JWT identity-only — not by making the role claim name configurable.

---

# Step 6a – External Authorization Service

## Responsibility

Central source of truth for role-to-permission mapping. Owns all entitlement logic.

## API Contract

```
GET /authorization/roles?email=user@company.com
```

Response:

```json
{
  "roles": ["ADMIN", "USER"],
  "permissions": [
    "order.read",
    "order.create",
    "payment.execute"
  ]
}
```

## Permission Naming Convention

All permissions must follow `resource.action` notation:

- `order.read`
- `order.create`
- `payment.execute`
- `admin.manage`

This naming convention is enforced in Rego policies and in all authorization service responses.

## Non-Functional Requirements

- Stateless
- Horizontally scalable
- Target response time: < 50ms per call
- Must support high-concurrency without degradation

---

# Step 6b – Redis Distributed Cache

All authorization data resolved from the External Authorization Service must be stored in Redis.

## Key Format

```
authz:{email}
```

Example: `authz:john.smith@company.com`

## TTL Strategy

Recommended TTL: 5–15 minutes.

Configurable via:

```yaml
security:
  authorization:
    cache-ttl-seconds: 600
```

## Why Redis (Not Local Cache)

Local in-memory caching is explicitly prohibited for authorization data:
- In multi-pod deployments, each pod would have inconsistent state
- A role change would not propagate until each pod's TTL expired independently
- Redis guarantees consistent state across all running pods

## Optional Enhancements

- Background cache refresh before TTL expiry
- Event-driven cache invalidation on role changes (via message broker)
- Login-time cache prefetch (populate cache on authentication event)

---

# Step 6c – Authorization Resolution Flow

Every protected request follows this processing pipeline:

1. Request arrives with JWT Bearer token
2. Spring Security validates JWT (signature, issuer, audience, expiry)
3. `JwtIdentityExtractor` extracts `email` from validated token
4. `RedisAuthorizationCache` performs lookup: `GET authz:{email}`

**Cache Hit path:**
- Use cached `roles` and `permissions`
- Proceed to OPA evaluation

**Cache Miss path:**
- Call `AuthorizationServiceClient`: `GET /authorization/roles?email={email}`
- Receive `roles` and `permissions`
- Store in Redis: `SET authz:{email}` with configured TTL
- Proceed to OPA evaluation

5. `OpaEvaluationClient` sends policy input to OPA sidecar
6. OPA returns `allow` or `deny`
7. If `deny` → return `403 Forbidden`
8. If `allow` → continue to controller

No authorization logic exists inside controllers or service classes.

---

# Step 7 – OPA Policy Enforcement

OPA (Open Policy Agent) is the primary authorization enforcement mechanism.

Enable `@EnableMethodSecurity` only for coarse-grained authentication gates (e.g. `@PreAuthorize("isAuthenticated()")`).
Do not use `@PreAuthorize` with role or permission expressions — all fine-grained decisions are owned by OPA.

## OPA Sidecar

OPA runs as a sidecar container in the same pod as the application.
The application communicates with OPA via `localhost` only.
OPA is never exposed externally.

## OPA Input Structure

For each request, the application sends the following input to OPA:

```json
{
  "user": {
    "email": "user@company.com",
    "roles": ["ADMIN"],
    "permissions": ["order.read", "order.create"]
  },
  "request": {
    "method": "GET",
    "path": "/orders/123"
  }
}
```

**Critical principle:** The application resolves and supplies `roles` and `permissions` to OPA.
OPA does not fetch external data at evaluation time.

## OPA Decision

OPA returns:

```json
{ "allow": true }
```

or

```json
{ "allow": false }
```

A `false` response must result in `403 Forbidden`. Do not pass the request to the controller.

---

# Step 8 – Policy-as-Code (Rego Policies)

Authorization policies are written in Rego and managed independently of application code.

## Sample Rego Policy

```rego
package httpapi.authz

default allow = false

allow {
  input.request.method == "GET"
  "order.read" in input.user.permissions
}

allow {
  input.request.method == "POST"
  "order.create" in input.user.permissions
}

allow {
  input.user.roles[_] == "ADMIN"
}
```

## Permission Taxonomy

Permissions use `resource.action` notation:

| Permission | Meaning |
|---|---|
| `order.read` | Read order resources |
| `order.create` | Create new orders |
| `order.delete` | Delete orders |
| `payment.execute` | Execute payment operations |
| `admin.manage` | Administrative management |

## Policy Governance Rules

- All policies must be stored in version control
- Every policy must have corresponding unit tests
- Policies are deployed via CI/CD pipeline — never manually
- Policy changes must go through code review
- Deny scenarios must be explicitly tested, not just allow scenarios

## Policy Validation

Before deployment, validate policies using `opa test` and `opa check`.
Failed policy tests must block deployment.

---

# Step 9 – CORS Configuration

Create dedicated CorsConfig class.

Policy:
- Allow configurable origins
- Allow standard headers
- Restrict wildcard usage in production
- Disable in local if needed

All origins must be configurable via properties.

---

# Step 10 – Secure Defaults

Enforce:

- Stateless session policy
- No HTTP Basic authentication
- No form login
- No default login page
- Security headers enabled:
  - X-Content-Type-Options
  - X-Frame-Options
  - Strict-Transport-Security (prod)

---

# Step 11 – Environment-Based Configuration Strategy

Define profiles:

application-local.yml
application-dev.yml
application-qa.yml
application-prod.yml

Only configuration differs between environments.

No code changes.

---

# Example Configuration Abstraction

Common properties:

```yaml
security:
  jwt:
    issuer-uri:
    jwk-set-uri:
    audience:
    local-secret:
  authorization:
    service-url:
    cache-ttl-seconds: 600
    failure-mode: FAIL_CLOSED
  opa:
    endpoint: http://localhost:8181/v1/data/httpapi/authz
```

Local profile:

```yaml
security:
  jwt:
    local-secret: test-secret-minimum-32-characters-long
  authorization:
    service-url: http://localhost:8090
    cache-ttl-seconds: 60
    failure-mode: FAIL_CLOSED
  opa:
    endpoint: http://localhost:8181/v1/data/httpapi/authz
```

Prod profile (Microsoft Entra ID example):

```yaml
security:
  jwt:
    issuer-uri: https://login.microsoftonline.com/{tenant}/v2.0
    audience: api://my-api-client-id
  authorization:
    service-url: https://authz.internal.company.com
    cache-ttl-seconds: 600
    failure-mode: FAIL_CLOSED
```

Switching provider:
Only change `issuer-uri` and `audience`. No code change required.

---

# Step 12 – Audience Validation

Add optional audience validation filter.

Make audience configurable.

This ensures token is meant for this API.

---

# Step 13 – Public Endpoints Policy

Allow unauthenticated access to:

- /actuator/health
- /actuator/info
- /v3/api-docs
- /swagger-ui/** (optional)

Everything else requires authentication.

---

# Step 14 – Security Testing Strategy

## Unit Tests

- Test `JwtIdentityExtractor` email extraction from valid and invalid JWT
- Test Redis cache hit and miss behaviour
- Test `AuthorizationServiceClient` response parsing
- Test OPA input construction
- Test FAIL_CLOSED and FAIL_OPEN behaviour when Authorization Service is unavailable

## Integration Tests

Use `@WithMockJwt` style configuration with `email` claim set.
Use `MockJwtDecoder` for local profile — does not require external IdP.
Use embedded Redis for cache integration tests.
Mock External Authorization Service via WireMock or similar.
Mock OPA sidecar with a stub endpoint returning configurable decisions.

## OPA Policy Tests

Every Rego policy file must have a corresponding `_test.rego` file.
Run `opa test` as part of CI pipeline.
Test both `allow` and `deny` paths for all policy rules.

Do not rely on external IdP, live Redis, or live OPA for unit or integration test execution.

---

# Step 15 – Production Hardening Checklist

Before v1 release ensure:

**JWT / Token Security:**
- HTTPS enforced at gateway
- Token expiration validated
- Clock skew handled
- Signature algorithm restricted (RS256 only)
- No debug logs for JWT content
- No role or permission claims present in JWT

**CORS:**
- CORS locked down
- No wildcard origins in production

**Infrastructure Security:**
- TLS enabled for Redis connections
- OPA endpoint restricted to localhost access only — never exposed externally
- mTLS enabled between internal services (Authorization Service, Redis) where applicable
- Rate limiting applied on External Authorization Service
- Denied access attempts logged with structured log fields

**Authorization Failure Policy:**
- `security.authorization.failure-mode` set to `FAIL_CLOSED` in all non-local environments

---

# Step 15a – Failure Handling Strategy

The application must define explicit behaviour when the External Authorization Service is unavailable.

## FAIL_CLOSED (Recommended Default)

Deny all protected endpoint requests when the Authorization Service cannot be reached.
Return `403 Forbidden`.

This is the correct posture for security-sensitive systems.

## FAIL_OPEN (Restricted Use Only)

Permit access to a pre-approved list of read-only endpoints only.
All other endpoints must still return `403`.

This mode requires explicit approval and must be documented with business justification.

## Configuration

```yaml
security:
  authorization:
    failure-mode: FAIL_CLOSED
```

Valid values: `FAIL_CLOSED`, `FAIL_OPEN`.
Default must always be `FAIL_CLOSED`.

---

# Step 15b – Latency Optimization Strategy

## Latency Sources

| Source | Cause |
|---|---|
| External Authorization API call | Network round-trip + service processing |
| OPA policy evaluation | Rego evaluation per request |

## Mitigation Techniques

1. **Redis distributed caching** — eliminates Authorization API call on cache hit
2. **HTTP connection pooling** — reuse connections to Authorization Service
3. **Circuit breaker** — fail fast when Authorization Service is unhealthy (Resilience4j)
4. **Timeout configuration** — hard timeout on Authorization API calls (recommended: 200ms)
5. **Fail-fast design** — apply FAIL_CLOSED immediately on timeout, never block threads

## Expected Latency Profile

| Scenario | Target Latency |
|---|---|
| Cache hit (Redis) | 1–3 ms |
| Cache miss + Authorization API call | 20–80 ms |
| OPA sidecar evaluation | < 5 ms |

## Circuit Breaker Configuration (Resilience4j)

```yaml
resilience4j:
  circuitbreaker:
    instances:
      authorizationService:
        failure-rate-threshold: 50
        wait-duration-in-open-state: 10s
        sliding-window-size: 10
```

---

# Step 16 – Pluggability Validation Matrix

Test switching:

Local → Entra ID
Local → Ping
Local → Custom OIDC

Validation criteria:

- No code change required
- Only `issuer-uri` and `audience` property changes required
- `email` claim present in JWT from each provider
- Authorization resolution flow unchanged
- OPA policy evaluation unchanged
- Method-level authentication gates still valid

---

# Step 17 – Observability and Monitoring

All authorization operations must be observable via metrics, structured logs, and distributed traces.

## Metrics

Expose the following custom metrics via Micrometer:

| Metric | Description |
|---|---|
| `authz_cache_hits_total` | Redis cache hits on authorization lookups |
| `authz_cache_misses_total` | Redis cache misses requiring external API call |
| `authz_external_api_latency_ms` | Latency histogram for Authorization Service calls |
| `authz_opa_latency_ms` | Latency histogram for OPA sidecar evaluations |
| `authz_denied_requests_total` | Total count of requests denied by OPA or failure policy |

## Structured Logging

Every authorization decision must emit a structured log entry containing:

- `email` — user identity
- `endpoint` — HTTP method + path
- `decision` — `allow` or `deny`
- `matched_policy_rule` — OPA rule that matched (if available)
- `cache_hit` — `true` or `false`

Do not log JWT token content, raw permission arrays, or sensitive header values.

## Distributed Tracing

Create a dedicated trace span for each authorization evaluation:

- Span name: `Authorization Evaluation`
- Tags:
  - `cache_hit=true/false`
  - `external_api_duration_ms={n}` (only on cache miss)
  - `opa_duration_ms={n}`
  - `decision=allow/deny`

This span must be a child of the incoming request span.

---

# Deliverables of Phase 2

By end of Phase 2 the template must provide:

- Stateless JWT Resource Server (identity-only token validation)
- Pluggable IdP configuration (change via `issuer-uri` and `audience` only)
- Local development security mode (mock JWT with `email` claim)
- Email-based identity extraction replacing role-claim mapping
- External Authorization Service client with circuit breaker
- Redis distributed authorization cache (multi-pod safe)
- OPA sidecar policy enforcement
- Rego policy sample with unit tests
- FAIL_CLOSED failure handling policy
- Secure default policies (stateless, no login, HTTPS enforcement)
- Full observability (metrics, structured logs, distributed traces)
- Integration test utilities (mock JWT, embedded Redis, mock Authorization Service, stub OPA)

---

# Implementation Roadmap

## Phase 1 – Infrastructure Setup

- Deploy Redis (local: Docker; cloud: managed Redis cluster)
- Configure OPA sidecar in local Docker Compose
- Configure local IdP (mock JWT generator or local Keycloak)

## Phase 2 – Backend Implementation

- JWT validation filter with `email` extraction
- Redis client integration (`RedisAuthorizationCache`)
- External Authorization Service client with Resilience4j circuit breaker
- OPA evaluation client (`OpaEvaluationClient`)
- `AuthorizationResolutionFilter` wiring all components

## Phase 3 – Policy Development

- Define complete permission taxonomy (`resource.action` notation)
- Write initial Rego policies covering all API endpoints
- Add unit tests (`_test.rego`) for all allow and deny scenarios
- Validate deny scenarios explicitly

## Phase 4 – Hardening and Scale

- Load testing under multi-pod deployment
- Failure simulation (Authorization Service down, Redis down, OPA down)
- Validate FAIL_CLOSED behaviour under each failure scenario
- Observability dashboard creation (metrics + traces)
- Security penetration test of JWT validation and authorization flow

---

# What Must NOT Be Included

- No login endpoint
- No token generation logic
- No embedded IdP code
- No provider-specific logic inside controllers
- No business authorization logic in config
- No role claims, permission claims, or group claims in JWT
- No local in-memory caching of authorization data (Redis only)
- No OPA endpoint exposed outside localhost
- No role-to-permission mapping logic inside the application (owned by External Authorization Service only)
- No hardcoded role or permission strings in application code

Security must remain an infrastructure-level concern.
Authorization policy must remain an externalized, version-controlled concern.

---

# Outcome

After Phase 2:

- Service is secure by default.
- Developers cannot accidentally expose endpoints.
- Identity provider can be changed by updating `issuer-uri` and `audience` configuration only.
- Local development works without external identity provider dependency.
- Authorization permissions update in real-time (constrained by Redis TTL).
- Authorization logic is centralized in the External Authorization Service — not scattered across codebases.
- Policy changes are deployed independently of application code.
- Multi-pod deployments have consistent authorization state via Redis.
- Horizontal scalability is a first-class property — not an afterthought.
- Enterprise security readiness achieved.

---

# Sequence Diagrams

## Authentication + Authorization (Cache Hit)

```mermaid
sequenceDiagram
    participant U as User
    participant IDP as Identity Provider
    participant APP as Backend Service
    participant REDIS as Redis Cache
    participant OPA as OPA Sidecar

    U->>IDP: Authenticate
    IDP-->>U: JWT (email only)
    U->>APP: API Request + JWT
    APP->>APP: Validate JWT (sig, iss, aud, exp)
    APP->>APP: Extract email claim
    APP->>REDIS: GET authz:{email}
    REDIS-->>APP: Roles + Permissions (Cache Hit)
    APP->>OPA: Evaluate Policy (user + request)
    OPA-->>APP: allow
    APP-->>U: 200 API Response
```

---

## Authentication + Authorization (Cache Miss)

```mermaid
sequenceDiagram
    participant U as User
    participant IDP as Identity Provider
    participant APP as Backend Service
    participant REDIS as Redis Cache
    participant AUTHZ as Authorization Service
    participant OPA as OPA Sidecar

    U->>IDP: Authenticate
    IDP-->>U: JWT (email only)
    U->>APP: API Request + JWT
    APP->>APP: Validate JWT (sig, iss, aud, exp)
    APP->>APP: Extract email claim
    APP->>REDIS: GET authz:{email}
    REDIS-->>APP: Cache Miss
    APP->>AUTHZ: GET /authorization/roles?email={email}
    AUTHZ-->>APP: Roles + Permissions
    APP->>REDIS: SET authz:{email} with TTL
    APP->>OPA: Evaluate Policy (user + request)
    OPA-->>APP: allow
    APP-->>U: 200 API Response
```

---

## External Authorization Failure (FAIL_CLOSED)

```mermaid
sequenceDiagram
    participant U as User
    participant APP as Backend Service
    participant REDIS as Redis Cache
    participant AUTHZ as Authorization Service

    U->>APP: API Request + JWT
    APP->>APP: Validate JWT
    APP->>REDIS: GET authz:{email}
    REDIS-->>APP: Cache Miss
    APP->>AUTHZ: GET /authorization/roles?email={email}
    AUTHZ-->>APP: Timeout / Error
    APP->>APP: Apply FAIL_CLOSED Policy
    APP-->>U: 403 Forbidden
```

---

## Multi-Pod Distributed Cache Behaviour

```mermaid
sequenceDiagram
    participant U as User
    participant APP1 as Backend Pod A
    participant APP2 as Backend Pod B
    participant REDIS as Redis Cluster
    participant AUTHZ as Authorization Service

    U->>APP1: Request (email=user@company.com)
    APP1->>REDIS: GET authz:{email}
    REDIS-->>APP1: Cache Miss
    APP1->>AUTHZ: Fetch Roles + Permissions
    AUTHZ-->>APP1: Roles + Permissions
    APP1->>REDIS: SET authz:{email} with TTL
    APP1-->>U: 200 Response

    U->>APP2: Next Request (same user)
    APP2->>REDIS: GET authz:{email}
    REDIS-->>APP2: Cache Hit
    APP2-->>U: 200 Response
```

# 16. Enterprise Standard Project Folder Structure (Golden Template)

This section defines a recommended enterprise-grade project structure aligned with:

- Spring Boot best practices
- OWASP secure coding guidance
- Clean Architecture principles
- Separation of concerns
- Policy-as-code integration (OPA)

---

## 16.1 High-Level Structure

```
golden-template-service/
│
├── src/
│   ├── main/
│   │   ├── java/com/company/service/
│   │   │   ├── config/
│   │   │   ├── security/
│   │   │   ├── controller/
│   │   │   ├── service/
│   │   │   ├── domain/
│   │   │   ├── repository/
│   │   │   ├── client/
│   │   │   ├── authorization/
│   │   │   ├── exception/
│   │   │   └── util/
│   │   │
│   │   └── resources/
│   │       ├── application.yml
│   │       ├── application-local.yml
│   │       ├── application-prod.yml
│   │       ├── logback-spring.xml
│   │       └── opa/
│   │           └── policies/
│   │
│   └── test/
│       ├── java/
│       └── resources/
│
├── docker/
│   ├── Dockerfile
│   └── docker-compose.yml
│
├── k8s/
│   ├── deployment.yaml
│   ├── service.yaml
│   ├── configmap.yaml
│   └── redis.yaml
│
├── policy-tests/
│   └── rego-tests/
│
├── scripts/
│
├── pom.xml
└── README.md
```

---

## 16.2 Package-Level Responsibilities

### config/
- Security configuration
- Redis configuration
- OPA client configuration
- HTTP client configuration
- Bean definitions

### security/
- JWT validation filter
- Authentication entry points
- Security filter chain
- Token utilities

### authorization/
- Redis cache service
- External Authorization API client
- OPA evaluation client
- Authorization orchestration logic

### controller/
- REST controllers
- No business logic

### service/
- Business logic layer
- Transaction boundaries

### domain/
- Domain models
- Aggregates
- Enums
- Value objects

### repository/
- Data access layer
- JPA or other persistence adapters

### client/
- External API clients
- Feign/RestTemplate/WebClient adapters

### exception/
- Custom exceptions
- Global exception handler (@ControllerAdvice)

### util/
- Stateless helper classes

---

## 16.3 OWASP Alignment Recommendations

To align with OWASP secure coding principles:

1. Centralized exception handling
2. Input validation at controller boundary
3. Output encoding where required
4. No sensitive data in logs
5. Strict CORS configuration
6. CSRF disabled only for stateless APIs
7. Secure headers enabled
8. Rate limiting (gateway or filter)
9. Dependency scanning integrated (OWASP Dependency-Check)
10. Secrets externalized (Vault / environment variables)

---

## 16.4 Security-Specific Structure Additions

For OPA + Redis architecture, include:

```
authorization/
│
├── AuthorizationService.java
├── RedisAuthorizationCache.java
├── ExternalAuthorizationClient.java
├── OpaPolicyClient.java
└── AuthorizationDecision.java
```

OPA policies stored separately under:

```
resources/opa/policies/
```

Rego unit tests:

```
policy-tests/rego-tests/
```

---

## 16.5 Testing Strategy Structure

```
src/test/java/
│
├── unit/
├── integration/
├── security/
└── authorization/
```

Recommended:

- Unit tests for service layer
- Integration tests with embedded Redis
- Security tests for JWT validation
- Policy tests for OPA

---

## 16.6 Enterprise DevSecOps Additions

Include:

- SAST scanning in CI
- DAST scanning in staging
- Dependency vulnerability scanning
- Container image scanning
- SBOM generation

---

## 16.7 Golden Template Characteristics

A compliant enterprise golden template must provide:

- Opinionated folder structure
- Built-in security defaults
- Centralized authorization module
- Observability pre-configured
- CI/CD-ready configuration
- Kubernetes deployment manifests
- Policy-as-code support

---

End of Document


