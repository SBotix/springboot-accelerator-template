---
name: IAM Authorization Filter Plan
overview: Add endpoint-level permission checks and data-level inclusion/exclusion filtering using a mock IAM API, with a clear migration path to OPA + Redis in Phase 6b.
todos:
  - id: iam-model
    content: "Step 1: Create IamAuthorizationResponse record with permissions, resource filter (inclusion/exclusion), and helper methods"
    status: completed
  - id: feign-deps
    content: "Step 2a: Add Spring Cloud OpenFeign + BOM to build.gradle.kts, enable @EnableFeignClients"
    status: completed
  - id: feign-infra
    content: "Step 2b: Activate Feign stubs — implement CorrelationIdFeignInterceptor, FeignErrorDecoder, FeignConfig"
    status: completed
  - id: iam-client
    content: "Step 2c: Create IamFeignClient @FeignClient interface to call IAM API"
    status: completed
  - id: mock-iam
    content: "Step 3: Create MockIamController (@Profile local/dev) with hardcoded responses for admin, editor, viewer, default"
    status: completed
  - id: authz-filter
    content: "Step 4: Create IamAuthorizationFilter — check permissions per HTTP method, store IamAuthorizationResponse in request attribute"
    status: completed
  - id: data-filter
    content: "Step 5: Add filterByResource() to ReferenceService — apply inclusion/exclusion from IamAuthorizationResponse to all read responses"
    status: completed
  - id: config-update
    content: "Step 6: Update SecurityProperties + application.yaml + docker-compose.yml with IAM base URL"
    status: completed
  - id: test-authz
    content: "Step 7: Test all 9 scenarios — admin/editor/viewer/default x GET/POST, verify data filtering"
    status: completed
isProject: false
---

# Phase 6a Extension — IAM Authorization + Data Filtering

## Architecture

Two concerns, two layers:

```mermaid
flowchart TD
    req["Request + JWT\n(email in principal)"]
    corrFilter[CorrelationIdFilter]
    springSec["Spring Security\nJWT validation"]
    
    subgraph authzLayer [Authorization Layer — security + client packages]
        authzFilter["IamAuthorizationFilter\n(OncePerRequestFilter)"]
        feignClient["IamFeignClient\n(@FeignClient interface)"]
        feignInterceptor["CorrelationIdFeignInterceptor\n(forwards X-Correlation-ID)"]
        feignDecoder["FeignErrorDecoder\n(maps errors to DownstreamException)"]
        mockIam["MockIamController\n(/mock/iam/authorize)"]
    end
    
    subgraph appLayer [Application Layer — service package]
        controller[ReferenceController]
        service["ReferenceService\n+ ResourceFilter"]
        db[(PostgreSQL)]
    end
    
    resp[Filtered API Response]
    forbidden[403 Forbidden]

    req --> corrFilter --> springSec
    springSec --> authzFilter
    authzFilter -->|"GET email"| feignClient
    feignClient -->|"HTTP call"| mockIam
    feignInterceptor -.->|"adds headers"| feignClient
    feignDecoder -.->|"handles errors"| feignClient
    mockIam -->|IamAuthorizationResponse| feignClient
    feignClient -->|store in request attribute| authzFilter
    authzFilter -->|"check permission\nvs HTTP method"| controller
    authzFilter -->|no permission| forbidden
    controller --> service
    service --> db
    service -->|"apply inclusion/exclusion\nfrom IamAuthorizationResponse"| resp
```



---

## Why Feign Client (not WebClient or RestClient)

- **Feign (chosen)**: Declarative `@FeignClient` interface — define the contract, Spring generates the HTTP call. Existing stubs (`CorrelationIdFeignInterceptor`, `FeignErrorDecoder`, `FeignConfig`) were created in Phase 2 specifically for this use case. Provides centralized error handling (`ErrorDecoder`), automatic header propagation (`RequestInterceptor`), and native Resilience4j circuit breaker support. Blocking/synchronous — matches the Spring MVC servlet model.
- **WebClient**: Reactive/non-blocking — requires `spring-boot-starter-webflux`. Adding WebFlux to a Spring MVC app creates a dual-stack (servlet + reactive) which causes subtle auto-configuration conflicts and is an anti-pattern for synchronous service-to-service calls.
- **RestClient** (Spring 6.1+): Imperative/fluent API, built into `spring-boot-starter-web`. Good for simple one-off calls, but requires manual header propagation, manual error handling per call, and no declarative interface pattern. Less suitable when you have multiple downstream services or want consistent cross-cutting concerns.

---

## IAM API Contract

### Request

```
GET /mock/iam/authorize?email={email}
```

### Response Model (`IamAuthorizationResponse`)

```json
{
  "userId": "admin@siabotix.com",
  "permissions": ["editAccess", "viewOnlyAccess"],
  "resource": {
    "filterType": "inclusion",
    "data": [
      { "type": "COUNTRY" },
      { "type": "STATUS" }
    ]
  }
}
```

- `permissions` — list of permission strings. Endpoint mapping:
  - `viewOnlyAccess` → allows `GET`, `HEAD`
  - `editAccess` → allows `GET`, `HEAD`, `POST`, `PUT`, `DELETE`
- `resource.filterType` — either `"inclusion"` or `"exclusion"`
- `resource.data` — list of reference type codes to include or exclude from responses
- If `resource` is `null` → no data filtering (user sees everything)

---

## Implementation Steps

### Step 1 — IAM response model classes

New file: `security/iam/IamAuthorizationResponse.java`

```java
public record IamAuthorizationResponse(
    String userId,
    List<String> permissions,
    ResourceFilter resource
) {
    public record ResourceFilter(
        String filterType,    // "inclusion" or "exclusion"
        List<ResourceItem> data
    ) {}
    public record ResourceItem(String type) {}

    public boolean hasPermission(String permission) {
        return permissions != null && permissions.contains(permission);
    }

    public Set<String> getAllowedTypeCodes() { /* compute from inclusion/exclusion */ }
    public boolean isTypeAllowed(String typeCode) { /* check single type */ }
}
```

### Step 2a — Add Spring Cloud OpenFeign dependencies

Modify [build.gradle.kts](reference-service/build.gradle.kts):

```kotlin
// Add Spring Cloud BOM in dependencyManagement block
dependencyManagement {
    imports {
        mavenBom("org.springframework.cloud:spring-cloud-dependencies:2024.0.1")
    }
}

// Add dependency
implementation("org.springframework.cloud:spring-cloud-starter-openfeign")
```

Add `@EnableFeignClients(basePackages = "com.siabotix.referenceservice.client")` to `ReferenceServiceApplication.java`.

### Step 2b — Activate existing Feign stubs

Uncomment and implement the three existing stub files:

1. **[CorrelationIdFeignInterceptor.java](reference-service/src/main/java/com/siabotix/referenceservice/client/CorrelationIdFeignInterceptor.java)** — Implements `feign.RequestInterceptor`. Reads `correlationId` and `clientRefId` from MDC, forwards as `X-Correlation-ID` and `X-Client-Ref-ID` headers. Also propagates the JWT `Authorization` header from `SecurityContextHolder` for service-to-service calls.
2. **[FeignErrorDecoder.java](reference-service/src/main/java/com/siabotix/referenceservice/client/FeignErrorDecoder.java)** — Implements `feign.codec.ErrorDecoder`. Maps downstream errors to `DownstreamException`:
  - 4xx → `DownstreamException(ERR_5003, 502)`, not retryable
  - 5xx → `DownstreamException(ERR_5003, 502)`, retryable
  - Timeout → `DownstreamException(ERR_5004, 504)`
  - Connection refused → `DownstreamException(ERR_5005, 503)`
3. **[FeignConfig.java](reference-service/src/main/java/com/siabotix/referenceservice/config/FeignConfig.java)** — `@Configuration` registering the interceptor, error decoder, and `Request.Options` (5s connect, 30s read timeout).

### Step 2c — Create IamFeignClient interface

Replace [ExampleDownstreamClient.java](reference-service/src/main/java/com/siabotix/referenceservice/client/ExampleDownstreamClient.java) with `IamFeignClient.java`:

```java
@FeignClient(
    name = "iam-service",
    url = "${security.iam.base-url}",
    configuration = FeignConfig.class
)
public interface IamFeignClient {

    @GetMapping("/authorize")
    IamAuthorizationResponse authorize(@RequestParam("email") String email);
}
```

- URL externalized to `security.iam.base-url` in [SecurityProperties.java](reference-service/src/main/java/com/siabotix/referenceservice/security/SecurityProperties.java)
- All errors handled by `FeignErrorDecoder` → `DownstreamException`
- Correlation headers propagated automatically by `CorrelationIdFeignInterceptor`
- On Feign failure, `IamAuthorizationFilter` catches `DownstreamException` and applies FAIL_CLOSED (deny access)

### Step 3 — Mock IAM controller

New file: `security/iam/MockIamController.java`

- `@RestController` active only on `local` and `dev` profiles (`@Profile({"local", "dev"})`)
- `GET /mock/iam/authorize?email={email}` — returns hardcoded responses:
  - `admin@siabotix.com` → `editAccess` + `viewOnlyAccess`, no resource filter
  - `editor@siabotix.com` → `editAccess` + `viewOnlyAccess`, inclusion filter `["COUNTRY", "STATUS"]`
  - `viewer@siabotix.com` → `viewOnlyAccess` only, no resource filter
  - Any other email → `viewOnlyAccess` only, exclusion filter on NCPDP types

### Step 4 — Authorization filter

New file: `security/IamAuthorizationFilter.java`

- `OncePerRequestFilter`, `@Order` after Spring Security but before controllers
- Skips public paths (actuator, swagger) — reads from `SecurityProperties.publicPaths`
- Extracts `email` from `SecurityContextHolder.getContext().getAuthentication().getName()`
- Calls `IamFeignClient.authorize(email)` (injected Feign client)
- Catches `DownstreamException` from Feign → FAIL_CLOSED (deny access, log WARN)
- **Permission check**: maps HTTP method to required permission:
  - `GET`/`HEAD` → `viewOnlyAccess`
  - `POST`/`PUT`/`DELETE` → `editAccess`
  - If missing → delegates to `AppAccessDeniedHandler` (403)
- **Stores** `IamAuthorizationResponse` as a request attribute (`IAM_AUTHORIZATION`) for the service layer to read

### Step 5 — Data filtering in service layer

Modify [ReferenceService.java](reference-service/src/main/java/com/siabotix/referenceservice/service/ReferenceService.java):

- New private method: `filterByResource(List<ReferenceValueDto> values)` and `filterTypesByResource(List<ReferenceTypeDto> types)`
- Reads `IamAuthorizationResponse` from `RequestContextHolder` (request attribute)
- If `resource` is `null` → return unfiltered
- If `filterType = "inclusion"` → keep only types in the `data` list
- If `filterType = "exclusion"` → remove types in the `data` list
- Applied as a post-processing step after DB query, before returning from service methods
- **Caching impact**: Cache keys must now include the user's resource filter hash, OR data filtering must happen AFTER the cache (filter the cached result). The second approach is simpler and avoids cache fragmentation — filter the cached list on every read.

### Step 6 — SecurityProperties update

Add to existing [SecurityProperties.java](reference-service/src/main/java/com/siabotix/referenceservice/security/SecurityProperties.java):

```java
@Data
public static class Iam {
    private String baseUrl = "http://localhost:8080/mock/iam";
}
```

Add to [application.yaml](reference-service/src/main/resources/application.yaml):

```yaml
security:
  iam:
    base-url: ${IAM_BASE_URL:http://localhost:8080/mock/iam}
```

### Step 7 — Test all scenarios


| Scenario                      | User                                              | Method | Expected                                      |
| ----------------------------- | ------------------------------------------------- | ------ | --------------------------------------------- |
| Admin GET /types              | [admin@siabotix.com](mailto:admin@siabotix.com)   | GET    | 200, all types (no filter)                    |
| Admin POST /reference         | [admin@siabotix.com](mailto:admin@siabotix.com)   | POST   | 201                                           |
| Viewer GET /types             | [viewer@siabotix.com](mailto:viewer@siabotix.com) | GET    | 200, all types (no filter)                    |
| Viewer POST /reference        | [viewer@siabotix.com](mailto:viewer@siabotix.com) | POST   | 403 Forbidden                                 |
| Editor GET /types             | [editor@siabotix.com](mailto:editor@siabotix.com) | GET    | 200, only COUNTRY + STATUS (inclusion filter) |
| Editor GET /NCPDP_REJECT_CODE | [editor@siabotix.com](mailto:editor@siabotix.com) | GET    | 403 or empty (type not in inclusion)          |
| Editor POST /reference        | [editor@siabotix.com](mailto:editor@siabotix.com) | POST   | 201 (has editAccess)                          |
| Default user GET /types       | [unknown@test.com](mailto:unknown@test.com)       | GET    | 200, types minus NCPDP (exclusion filter)     |
| Default user PUT              | [unknown@test.com](mailto:unknown@test.com)       | PUT    | 403 (viewOnlyAccess only)                     |


---

## Migration Path to Phase 6b (OPA + Redis)

When moving to Phase 6b:

- `IamFeignClient` → add Redis caching layer (`RedisAuthorizationCache`) with configurable TTL; Feign client stays as the HTTP transport
- `IamAuthorizationFilter` permission check → replaced by OPA sidecar evaluation
- `MockIamController` → replaced by real External Authorization Service; `IamFeignClient` URL changes to real IAM URL
- Data filtering in service layer → stays unchanged (OPA handles endpoint access, not data filtering)
- `IamAuthorizationResponse` model → stays unchanged (OPA input includes the same permissions + resources)
- `CorrelationIdFeignInterceptor` → stays unchanged; all downstream calls continue to propagate correlation headers
- `FeignErrorDecoder` → stays unchanged; error mapping applies to any Feign client

---

## Files Summary

**New files:**

- `security/iam/IamAuthorizationResponse.java` — response model (record)
- `security/iam/MockIamController.java` — local mock (`@Profile("local","dev")`)
- `security/IamAuthorizationFilter.java` — permission check + stores authz in request
- `client/IamFeignClient.java` — `@FeignClient` interface (replaces `ExampleDownstreamClient`)

**Modified files (activate stubs):**

- `client/CorrelationIdFeignInterceptor.java` — uncomment and implement `feign.RequestInterceptor`
- `client/FeignErrorDecoder.java` — uncomment and implement `feign.codec.ErrorDecoder`
- `config/FeignConfig.java` — uncomment and register interceptor, decoder, timeouts
- `build.gradle.kts` — add Spring Cloud BOM + `spring-cloud-starter-openfeign`
- `ReferenceServiceApplication.java` — add `@EnableFeignClients`

**Modified files (configuration + logic):**

- `security/SecurityProperties.java` — add `Iam` inner class with `baseUrl`
- `application.yaml` — add `security.iam.base-url`
- `service/ReferenceService.java` — add `filterByResource()` post-processing
- `docker-compose.yml` — add `IAM_BASE_URL` env var for Docker

