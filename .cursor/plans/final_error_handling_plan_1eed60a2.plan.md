---
name: Final Error Handling Plan
overview: A complete, enterprise-grade error handling specification for Spring Boot 3.x that merges the deep technical detail of Plan 1 with the security/filter layer coverage and architectural flow from Plan 2.
todos:
  - id: correlation-id-filter
    content: "Phase 2 — Implement CorrelationIdFilter: resolve X-Correlation-ID (from header or generate UUID), read X-Client-Ref-ID (pass-through only); set both in MDC and request attributes; echo X-Correlation-ID in response header; clear both MDC values in finally block"
    status: pending
  - id: error-code-enum
    content: Phase 2 — Define ErrorCode enum with HTTP status and internal code for all categories (ERR_1xxx–ERR_5xxx)
    status: pending
  - id: exception-hierarchy
    content: "Phase 2 — Build BaseApplicationException with fluent .withMeta() builder, and subclasses: NotFoundException, BusinessException"
    status: pending
  - id: api-error-model
    content: Phase 2 — Create immutable ApiError record/class with all standard fields including fieldErrors list and retryable flag
    status: pending
  - id: global-handler
    content: Phase 2 — Implement GlobalExceptionHandler scoped with basePackages to exclude actuator; extend ResponseEntityExceptionHandler; handle NotFoundException (404), BusinessException (422/409), ConstraintViolationException (400+fieldErrors), MethodArgumentTypeMismatchException (400); override handleMethodArgumentNotValid, handleHttpMessageNotReadable, handleMissingServletRequestParameter, handleHttpRequestMethodNotSupported, handleHttpMediaTypeNotSupported; catch-all Exception (500); all handlers read correlationId and clientRefId from request attributes
    status: pending
  - id: fallback-error-controller
    content: Phase 2 — Implement AppErrorController (implements ErrorController) as fallback safety net for container-level 404/500 errors that bypass @RestControllerAdvice
    status: pending
  - id: logback-config
    content: Phase 2 — Configure logback-spring.xml with dev (human-readable console with MDC fields) and prod (JSON via Logstash Logback Encoder — activated in Phase 5) profiles
    status: pending
  - id: db-layer-wrapping
    content: Phase 3 — Add service-layer wrapping for DataAccessException, OptimisticLockingFailureException, DataIntegrityViolationException, and TransactionSystemException
    status: pending
  - id: cache-layer-handling
    content: Phase 3 — Wrap cache get/put/evict in try/catch with graceful degradation (proceed to DB); circuit breaker for total cache outage
    status: pending
  - id: async-mdc-config
    content: Phase 4 — Implement AsyncConfig to propagate MDC values (correlationId, clientRefId) to child threads for @Async methods (required by AuditService.saveAsync)
    status: pending
  - id: error-metrics-config
    content: Phase 5 — Implement ErrorMetricsHelper using MeterRegistry; increment app.errors.total counter tagged by errorCode, httpStatus, requestPath; call from GlobalExceptionHandler after each handler
    status: pending
  - id: security-filter-layer
    content: OUT OF SCOPE — Spring Security not added to this project. Implement AppAuthenticationEntryPoint (401) and AppAccessDeniedHandler (403) when Spring Security is introduced
    status: cancelled
  - id: filter-exception-resolver
    content: OUT OF SCOPE — No JWT/custom security filters in this project. Implement FilterExceptionDelegate when Spring Security + JWT filter is introduced
    status: cancelled
  - id: downstream-client-config
    content: OUT OF SCOPE — No downstream HTTP calls in this project. Implement CorrelationIdFeignInterceptor, FeignErrorDecoder, FeignConfig, and Resilience4j circuit breaker when Feign client is added
    status: cancelled
isProject: false
---

# Final Enterprise-Grade Error Handling Plan

> Spring Boot 3.x · REST APIs · Java 21

---

## Comparison Summary


| Area                                                      | Plan 1      | Plan 2         | Final               |
| --------------------------------------------------------- | ----------- | -------------- | ------------------- |
| Correlation ID (generation, MDC, propagation)             | Full detail | Mentioned      | Plan 1              |
| Error classification + internal codes                     | Full detail | High-level     | Plan 1              |
| Exception hierarchy + infrastructure wrapping             | Full detail | Best practices | Plan 1              |
| Standard error response model + examples                  | Full detail | Field list     | Plan 1              |
| API / validation layer                                    | Full detail | Mentioned      | Plan 1              |
| DB layer (all failure cases)                              | Full detail | Not covered    | Plan 1              |
| Cache layer (degraded mode, circuit breaker)              | Full detail | Not covered    | Plan 1              |
| Downstream API / circuit breaker                          | Full detail | Not covered    | Plan 1              |
| Structured logging                                        | Full detail | Basic          | Plan 1              |
| Cross-cutting (async, health, retry)                      | Full detail | Not covered    | Plan 1              |
| Component checklist                                       | Full table  | Checklist      | Plan 1              |
| **Security/filter layer (JWT, AuthenticationEntryPoint)** | **Missing** | **Covered**    | **Add from Plan 2** |
| **Error handling architecture diagram**                   | **Missing** | **Provided**   | **Add from Plan 2** |
| **Fallback ErrorController**                              | **Missing** | **Mentioned**  | **Add from Plan 2** |
| **X-ClientRefID session tracing**                         | **Missing** | **Missing**    | **Added (new)**     |


---

## Phase Mapping — Implementation Schedule

Each component from this plan is assigned to a phase in the main accelerator plan:


| Phase                    | Components                                                                                                                                                                                                          |
| ------------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Phase 2** — Core       | `CorrelationIdFilter`, `ErrorCode` enum, `BaseApplicationException`, `NotFoundException`, `BusinessException`, `ApiError` model, `GlobalExceptionHandler`, `AppErrorController`, `logback-spring.xml` (dev profile) |
| **Phase 3** — DB + Cache | DB layer wrapping (`DataAccessException` → domain exceptions), cache graceful degradation                                                                                                                           |
| **Phase 4** — Async      | `AsyncConfig` (MDC copy to `@Async` child threads for `AuditService.saveAsync`)                                                                                                                                     |
| **Phase 5** — OTel       | `ErrorMetricsHelper` (Micrometer counters), `logback-spring.xml` prod JSON profile                                                                                                                                  |
| **Out of scope**         | `AppAuthenticationEntryPoint`, `AppAccessDeniedHandler`, `FilterExceptionDelegate` (no Spring Security), `CorrelationIdFeignInterceptor`, `FeignErrorDecoder` (no downstream calls)                                 |


---

## 1. Guiding Principles

- Every error must be **traceable** — from client to logs to downstream via a Correlation ID and a Client Ref ID.
- Every error response must be **consistent** — same shape regardless of where failure originates.
- **Client-safe messages only** — stack traces, SQL, host names, and internal details never leak.
- Errors must be **classified** — business, validation, infrastructure, and downstream errors are handled differently.
- **Fail fast at the boundary** — validate inputs before touching databases, caches, or downstream services.
- All infrastructure failures must be **wrapped** into domain-neutral exceptions before surfacing to the client.
- Security and filter-layer exceptions must be **explicitly handled** since they never reach `@ControllerAdvice`.
- **Two tracing identifiers serve different scopes**: `X-Correlation-ID` (per request) and `X-Client-Ref-ID` (per user session) — both must be captured in MDC and the error response body.

---

## 2. Error Handling Architecture

The full request-to-response error flow:

```mermaid
flowchart TD
    Client -->|HTTP Request| SecurityFilters["Security / Filters\n(JWT, CORS, CorrelationIdFilter)"]
    SecurityFilters -->|AuthenticationException| AuthEntryPoint["AuthenticationEntryPoint\n→ 401 ApiError"]
    SecurityFilters -->|AccessDeniedException| AccessDeniedHandler["AccessDeniedHandler\n→ 403 ApiError"]
    SecurityFilters -->|Other filter error| FilterErrorDelegate["Filter-level try/catch\n→ delegate to HandlerExceptionResolver"]
    SecurityFilters -->|Pass-through| DispatcherServlet
    DispatcherServlet --> Controllers
    Controllers -->|Exceptions thrown| GlobalHandler["GlobalExceptionHandler\n(@RestControllerAdvice)"]
    GlobalHandler -->|NotFoundException| R404["404 ApiError"]
    GlobalHandler -->|BusinessException| R422["422 / 409 ApiError"]
    GlobalHandler -->|ConstraintViolation| R400["400 ApiError + fieldErrors"]
    GlobalHandler -->|Catch-all Exception| R500["500 ApiError"]
    DispatcherServlet -->|No handler found| FallbackController["Fallback ErrorController\n(implements ErrorController)\n→ 404 ApiError"]
```



---

## 3. Request Tracing Strategy

Two distinct identifiers serve complementary scopes:


| Header             | Scope            | Set By                                                       | Purpose                                                              |
| ------------------ | ---------------- | ------------------------------------------------------------ | -------------------------------------------------------------------- |
| `X-Correlation-ID` | Per request      | API gateway, upstream caller, or generated server-side       | Trace a single request end-to-end across all systems                 |
| `X-Client-Ref-ID`  | Per user session | Web app client (always present, never generated server-side) | Group all requests from one user session for cross-request debugging |


### 3.1 Correlation ID — Generation and Resolution

On every incoming request, resolve in priority order:

1. Read from `X-Correlation-ID` request header.
2. Fall back to `X-Request-ID` header.
3. Generate a new UUID v4 if neither is present.

### 3.2 Client Ref ID — Resolution

- Read `X-Client-Ref-ID` from the request header as-is. It is set by the web app and must not be generated or modified server-side.
- If absent (e.g. server-to-server call or non-browser client), treat as `null` — do not generate a substitute.
- Store in MDC as `clientRefId` and as a request attribute.
- The response header already echoes it (client-set); no additional response header action needed.

### 3.3 Propagation Rules

- Store both `correlationId` and `clientRefId` in `MDC` immediately — appear on every log line automatically.
- Store both as request attributes so exception handlers can read them without touching raw headers.
- Echo `X-Correlation-ID` in the response header on **every** response (success and error).
- Include both in the standard error response body (see Section 6).
- Forward `X-Correlation-ID` to all downstream HTTP calls via a centralized interceptor. Forward `X-Client-Ref-ID` only when calling downstream services that benefit from session context.
- Forward both in async/messaging as message headers or payload fields.

### 3.4 MDC Lifecycle

- Populate MDC before any logging occurs in the request thread.
- Always clear **both** MDC values in a `finally` block to prevent thread pool leakage.
- For `@Async` methods and virtual threads, explicitly copy both MDC values to the child thread context.

---

## 4. Error Classification


| Category                | HTTP Status    | Internal Code Range | Log Level  |
| ----------------------- | -------------- | ------------------- | ---------- |
| Validation Error        | 400            | ERR_3xxx            | WARN       |
| Authentication Error    | 401            | ERR_4xxx            | WARN       |
| Authorization Error     | 403            | ERR_4xxx            | WARN       |
| Resource Not Found      | 404            | ERR_2xxx            | WARN       |
| Business Rule Violation | 422            | ERR_1xxx            | WARN       |
| Conflict                | 409            | ERR_1xxx            | WARN       |
| Rate Limit Exceeded     | 429            | ERR_5xxx            | WARN       |
| Database Error          | 500            | ERR_5xxx            | ERROR      |
| Cache Error             | 500 / degraded | ERR_5xxx            | WARN/ERROR |
| Downstream Timeout      | 504            | ERR_5xxx            | ERROR      |
| Downstream Error        | 502            | ERR_5xxx            | ERROR      |
| Unexpected Error        | 500            | ERR_5xxx            | ERROR      |


Code group conventions:

- `ERR_1xxx` — Business rule violations
- `ERR_2xxx` — Not found
- `ERR_3xxx` — Validation
- `ERR_4xxx` — Auth / Authz
- `ERR_5xxx` — Infrastructure (DB, cache, downstream)

---

## 5. Exception Hierarchy

- Abstract `BaseApplicationException` carries: `ErrorCode` (holds HTTP status + internal code), a client-safe message, and a metadata map (logged but never sent to client). Provides a fluent `.withMeta(key, value)` builder.
- `NotFoundException` — 404. Factory methods: `forEntity(name, id)` and `forField(name, fieldName, value)`.
- `BusinessException` — 422/409. Used for all domain rule violations.
- `AuthorizationException` — 403 (optional, if domain needs an explicit type).
- `ConflictException` — 409 (optional).
- **Infrastructure wrapping**: `DataAccessException`, `RedisConnectionFailureException`, `FeignException`, etc. must be caught at the service boundary and translated into domain exceptions before reaching the controller layer.

---

## 6. Standard Error Response Model

### 6.1 Fields


| Field           | Type         | Required | Description                                                                                                          |
| --------------- | ------------ | -------- | -------------------------------------------------------------------------------------------------------------------- |
| `timestamp`     | ISO-8601 UTC | Yes      | When the error occurred                                                                                              |
| `status`        | Integer      | Yes      | HTTP status code                                                                                                     |
| `error`         | String       | Yes      | HTTP reason phrase                                                                                                   |
| `code`          | String       | Yes      | Internal error code (e.g. `ERR_2001`)                                                                                |
| `message`       | String       | Yes      | Client-safe description                                                                                              |
| `path`          | String       | Yes      | Request URI                                                                                                          |
| `correlationId` | String       | Yes      | Correlation ID for this specific request                                                                             |
| `clientRefId`   | String       | No       | Client session reference ID (`X-Client-Ref-ID`); present when supplied by caller, omitted for server-to-server calls |
| `fieldErrors`   | Array        | No       | Validation failures only                                                                                             |
| `retryable`     | Boolean      | No       | Hint: retrying may succeed                                                                                           |


### 6.2 Field Error Object


| Field           | Type   | Description                                 |
| --------------- | ------ | ------------------------------------------- |
| `field`         | String | Request field that failed                   |
| `rejectedValue` | String | Submitted value (omit for sensitive fields) |
| `message`       | String | Why the value was rejected                  |


### 6.3 Rules

- `message` must always be safe for end users.
- Never include exception class names, stack traces, SQL, host names, or table names.
- `fieldErrors` must be omitted entirely (not empty array) when not applicable.
- `retryable: true` only for transient failures (timeouts, rate limits, optimistic lock).
- `clientRefId` must be omitted entirely (not `null`) when the `X-Client-Ref-ID` header was not present on the incoming request.
- `clientRefId` is passed through from the client — never validate or transform it; treat it as an opaque string.

### 6.4 Example Error Response (with both tracing IDs)

```json
{
  "timestamp": "2025-06-15T10:30:00Z",
  "status": 422,
  "error": "Unprocessable Entity",
  "code": "ERR_1003",
  "message": "Order cannot be placed: insufficient account balance",
  "path": "/api/orders",
  "correlationId": "f47ac10b-58cc-4372-a567-0e02b2c3d479",
  "clientRefId": "sess_8f3a2b91-web-2025"
}
```

---

## 7. API Layer Error Handling

### 7.1 Input Validation

- Use Bean Validation (`@Valid` / `@Validated`) on request bodies → `MethodArgumentNotValidException` → 400 with `fieldErrors`.
- Use constraint annotations on path variables/query params with `@Validated` at class level → `ConstraintViolationException`.
- Never perform manual null checks for things Bean Validation can enforce.

### 7.2 Spring MVC Exceptions Requiring Explicit Handling

The following exceptions are commonly encountered in REST APIs. Some are handled by `ResponseEntityExceptionHandler` but return the wrong format or status without an explicit override; others are not handled at all.


| Exception                                 | Trigger                                                            | Default Behavior Without Override                                               | Correct Response                                                |
| ----------------------------------------- | ------------------------------------------------------------------ | ------------------------------------------------------------------------------- | --------------------------------------------------------------- |
| `MethodArgumentNotValidException`         | `@Valid` fails on request body                                     | Handled by `ResponseEntityExceptionHandler` but wrong format                    | Override → 400 + `fieldErrors`                                  |
| `ConstraintViolationException`            | `@Validated` fails on path/query params                            | NOT handled — falls to catch-all → 500                                          | Explicit `@ExceptionHandler` → 400 + `fieldErrors`              |
| `HttpMessageNotReadableException`         | Malformed JSON body (bad syntax, wrong type)                       | Handled by `ResponseEntityExceptionHandler` but wrong format                    | Override `handleHttpMessageNotReadable` → 400 with safe message |
| `MethodArgumentTypeMismatchException`     | Wrong type in URL path variable (e.g. `/users/abc` for Integer ID) | Caught as `ConversionNotSupportedException` → **500 by default** — wrong status | Explicit `@ExceptionHandler` → 400 with safe message            |
| `MissingServletRequestParameterException` | Required query param absent                                        | Handled by `ResponseEntityExceptionHandler` but wrong format                    | Override → 400                                                  |
| `HttpRequestMethodNotSupportedException`  | Wrong HTTP method (e.g. GET on a POST endpoint)                    | Handled by `ResponseEntityExceptionHandler` but wrong format                    | Override → 405                                                  |
| `HttpMediaTypeNotSupportedException`      | Wrong `Content-Type` header                                        | Handled by `ResponseEntityExceptionHandler` but wrong format                    | Override → 415                                                  |


**Key rule**: `MethodArgumentTypeMismatchException` is the most dangerous here — without an explicit handler it returns 500 for a client mistake. It must be registered as an explicit `@ExceptionHandler` returning 400.

### 7.3 Global Exception Handler

- `@RestControllerAdvice` extending `ResponseEntityExceptionHandler`, **scoped to your application's base package** (e.g. `basePackages = "com.example"`) to exclude Spring Boot Actuator's internal controller package from interception (see Section 7.5).
- Register explicit `@ExceptionHandler` methods for: `NotFoundException`, `BusinessException`, `ConstraintViolationException`, `MethodArgumentTypeMismatchException`, and a catch-all `Exception`.
- Override all relevant `ResponseEntityExceptionHandler` methods (`handleHttpMessageNotReadable`, `handleMethodArgumentNotValid`, `handleMissingServletRequestParameter`, `handleHttpRequestMethodNotSupported`, `handleHttpMediaTypeNotSupported`, etc.) to return the standard `ApiError` shape.
- Catch-all logs the full stack trace at ERROR. All other handlers log at WARN with structured fields, no stack trace.
- Read Correlation ID and Client Ref ID from request attributes (not MDC) for reliability in edge cases.

### 7.4 Fallback ErrorController *(from Plan 2)*

- Implement `ErrorController` (Spring Boot's `BasicErrorController` replacement) as a final safety net for errors that bypass `@RestControllerAdvice` (e.g., no handler found, 404 from the servlet container before dispatcher).
- Returns the standard `ApiError` shape with a 404 or 500 status.

### 7.5 Actuator Endpoint Isolation

`@RestControllerAdvice` applies to all Spring MVC controllers by default, including Spring Boot Actuator endpoints (`/actuator/`**). If an uncaught exception occurs inside an actuator endpoint, the global handler will intercept it and return an `ApiError` JSON — which breaks:

- Prometheus scraping (`/actuator/prometheus` expects the Prometheus text format, not JSON)
- Kubernetes liveness/readiness probes (`/actuator/health` expects Spring Boot's native health format)
- Load balancer health checks

**Two approaches — choose based on architecture:**

1. **Scope `@RestControllerAdvice` to your application package** (preferred):

```java
   @RestControllerAdvice(basePackages = "com.example.yourapp")
   

```

   This excludes `org.springframework.boot.actuate` from the advice scope entirely. Actuator's own error handling takes over for actuator paths.

1. **Path-prefix guard in catch-all handler** (fallback if base package scoping is not possible):
  Check `request.getRequestURI().startsWith("/actuator")` in the catch-all `Exception` handler and rethrow or let it propagate to the servlet container if it matches.

**Recommendation**: Use approach 1. Also consider exposing actuator on a separate management port (`management.server.port`) in production so it is never reachable by public clients at all.

---

## 8. Security and Filter Layer *(from Plan 2)*

**Critical**: Exceptions thrown inside Spring Security filters and pre-controller filters do **not** reach `@RestControllerAdvice`. They must be handled separately.

### 8.1 Spring Security Handlers

- `AuthenticationEntryPoint` — handle `AuthenticationException` (missing/invalid token) → write `ApiError` JSON with 401 directly to the response.
- `AccessDeniedHandler` — handle `AccessDeniedException` (valid user, wrong role) → write `ApiError` JSON with 403 directly to the response.
- Both must include the `X-Correlation-ID` response header and populate `clientRefId` in the `ApiError` body if the request attribute is present (set earlier by `CorrelationIdFilter`).

### 8.2 Custom Filter Exceptions (e.g., JWT filter)

- Wrap filter logic in try/catch.
- On exception, either:
  - Write `ApiError` JSON directly to the `HttpServletResponse`, OR
  - Delegate to `HandlerExceptionResolver` (inject `HandlerExceptionResolver` bean named `handlerExceptionResolver`) so the global handler processes it.
- Never let a raw `RuntimeException` escape a filter uncaught — the servlet container will return its own non-standard error format.

---

## 9. Database Layer Error Handling

- Never let `DataAccessException`, `JpaSystemException`, or Hibernate-specific exceptions propagate past the service boundary. Wrap at the service level, not the repository.
- **Duplicate key**: `DataIntegrityViolationException` → `BusinessException(ErrorCode.DUPLICATE_RESOURCE)` → 409.
- **Entity not found**: Use `findById()` + explicit `Optional` handling → `NotFoundException`. Never use `getById()`.
- **Connection/pool exhaustion**: → 503/500, `retryable: true`, log at ERROR with pool state.
- **Optimistic lock conflict**: `OptimisticLockingFailureException` → `BusinessException` with specific code, `retryable: true`.
- **Transaction rollback**: `TransactionSystemException` → 500, log at ERROR with full stack trace.
- **Query timeout**: Configure at JPA/JDBC level; on breach → 504/500.

---

## 10. Cache Layer Error Handling

Treat cache as an optimization, not a source of truth. Cache failures must never fail a request if the database is available.

- **Cache miss**: Not an error. Fetch from DB, repopulate cache. Log at DEBUG.
- **Cache read failure**: Log at WARN, degrade gracefully (proceed without cache). Do not surface to client.
- **Cache write failure**: Log at WARN. DB write already succeeded; cache will self-heal.
- **Cache eviction failure**: Log at WARN. Accept temporary inconsistency.
- **Total cache outage**: Log at ERROR on first occurrence. Implement circuit breaker to suppress repeated stack traces. Degrade to direct-DB mode. Emit health check failure.

---

## 11. Downstream API / Service Call Error Handling

- Forward `X-Correlation-ID` on every outbound HTTP call via a centralized interceptor, not manually.
- Always configure explicit connection and read timeouts. Never use defaults.
- Retry only idempotent operations (GET, PUT) on transient 5xx/timeout. Never retry 4xx.
- Implement circuit breaker (Resilience4j) to prevent cascading failures.


| Downstream Response | Action                                                  | Client Status |
| ------------------- | ------------------------------------------------------- | ------------- |
| 400                 | Bug in your request — log ERROR, no retry               | 500           |
| 401/403             | Credentials/permissions issue — log ERROR, alert        | 502           |
| 404                 | Context-dependent — own 404 or bug                      | 404 / 500     |
| 422                 | Downstream business rule — map to 422 with safe message | 422           |
| 429                 | Rate limited — respect `Retry-After`, `retryable: true` | 429 / 503     |
| 5xx                 | Downstream failure — log ERROR with response body       | 502           |
| Timeout             | Log ERROR with elapsed time                             | 504           |
| Connection refused  | Circuit breaker triggers                                | 503           |


---

## 12. Structured Logging Strategy

- **ERROR**: System broken. DB failures, downstream outages, unexpected exceptions, data integrity issues.
- **WARN**: Wrong but functioning. Business violations, auth failures, degraded cache, retries.
- **INFO**: Normal operations. Request received, major business events.
- **DEBUG**: Diagnostic detail. Cache hits, query params, downstream payloads. Off in production.

### 12.1 MDC Field Naming — Do NOT Alias to traceId / spanId

Use actual semantic names. Do **not** map `correlationId` → `traceId` or `clientRefId` → `spanId`.

`traceId` and `spanId` are OpenTelemetry / W3C Trace Context protocol terms with fixed technical meanings (128-bit and 64-bit hex, per-operation scope). Overriding them with custom values:

- Breaks APM correlation in Datadog, Grafana Tempo, Jaeger, and Zipkin.
- Is semantically incorrect — `spanId` is per-operation, not per-session.
- Misleads any developer familiar with distributed tracing standards.

**Mandatory MDC fields** (set by `CorrelationIdFilter`):


| MDC Key         | Source                                      | Scope            | Purpose                                  |
| --------------- | ------------------------------------------- | ---------------- | ---------------------------------------- |
| `correlationId` | `X-Correlation-ID` header or generated UUID | Per request      | Find all logs for one specific API call  |
| `clientRefId`   | `X-Client-Ref-ID` header (omit if absent)   | Per user session | Find all API calls in one user's session |
| `requestMethod` | Servlet request                             | Per request      | HTTP method for log filtering            |
| `requestPath`   | Servlet request                             | Per request      | URI for log filtering                    |


If OpenTelemetry auto-instrumentation is used (recommended), the OTel SDK also injects `traceId` and `spanId` into MDC automatically. These coexist alongside your custom fields, giving four independent query dimensions:

```json
{
  "traceId": "4bf92f3577b34da6a3ce929d0e0e4736",
  "spanId": "00f067aa0ba902b7",
  "correlationId": "f47ac10b-58cc-4372-a567-0e02b2c3d479",
  "clientRefId": "sess_8f3a2b91-web-2025",
  "requestMethod": "POST",
  "requestPath": "/api/orders"
}
```


| Query Need                                       | Use Field        |
| ------------------------------------------------ | ---------------- |
| Trace one request across all downstream services | `traceId` (OTel) |
| Isolate one DB call or span that was slow        | `spanId` (OTel)  |
| Find all logs for one specific API request       | `correlationId`  |
| Find every API call a user made in their session | `clientRefId`    |


### 12.2 Optional: OTel Baggage for clientRefId

With OpenTelemetry, `clientRefId` can be propagated as W3C Baggage (`baggage: clientRefId=sess_xxx`). This makes it automatically flow to all downstream services without manual forwarding in each HTTP client interceptor. Evaluate based on whether downstream services need session context in their logs.

### 12.3 Log Format

**Dev**: Human-readable — `[timestamp] [thread] [correlationId] [clientRefId] LEVEL logger - message`.

**Production**: Structured JSON (Logstash Logback Encoder). Each field is a top-level JSON key for querying in Datadog, ELK, Loki, or CloudWatch.

### 12.4 What to Include in Error Logs

`correlationId`, `clientRefId` (auto from MDC), error code, HTTP status, request path/method, exception type, metadata map (for WARN), full stack trace (for ERROR only). Never log passwords, tokens, PII, or sensitive request bodies.

### 12.5 Noise Suppression

Log 4xx at WARN without stack trace. Use circuit breaker to log once-on-open and once-on-recovery for repeated downstream failures.

---

## 13. Cross-Cutting Concerns

- **Security**: Never expose stack traces, SQL, table/column names, host names, connection strings, cache keys, or Spring/Hibernate internals.
- **Idempotency**: Tag transient errors with `retryable: true`. Design mutating endpoints with idempotency keys where relevant.
- **Observability**: `/actuator/health` checks DB, cache, and critical downstream services. Emit error metrics by error code, HTTP status, and path (Micrometer + Prometheus/Datadog). Alert on error rate spikes and circuit breaker state changes.
- **Async/Messaging**: Copy MDC to child threads for `@Async`. Set Correlation ID from message headers in Kafka/RabbitMQ consumers. Use dead-letter queues for failed message processing.
- **Spring MVC Async controllers** (`DeferredResult`, `CompletableFuture`, `Callable` return types): exceptions that are properly surfaced onto the result object (e.g. `CompletableFuture.exceptionally(...)`, `DeferredResult.setErrorResult(...)`) will be routed to `@RestControllerAdvice` normally. However, exceptions swallowed inside a callback — not set on the result — will produce no response and a timed-out request. Ensure all async controller callbacks explicitly propagate exceptions onto the result; never swallow them silently.

---

## 14. Final Component Checklist


| Component                       | Location                               | Purpose                                                                                                                                         |
| ------------------------------- | -------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------- |
| `CorrelationIdFilter`           | `filter/CorrelationIdFilter`           | Generate/resolve `X-Correlation-ID`; read `X-Client-Ref-ID`; set both in MDC and request attributes; echo `X-Correlation-ID` in response header |
| `ErrorCode` enum                | `exception/ErrorCode`                  | Central registry of all error types with HTTP status                                                                                            |
| `BaseApplicationException`      | `exception/BaseApplicationException`   | Abstract base with metadata fluent builder                                                                                                      |
| `NotFoundException`             | `exception/NotFoundException`          | 404 factory methods                                                                                                                             |
| `BusinessException`             | `exception/BusinessException`          | 422/409 factory methods                                                                                                                         |
| `ApiError` model                | `model/ApiError`                       | Standard response shape, immutable, builder                                                                                                     |
| `GlobalExceptionHandler`        | `handler/GlobalExceptionHandler`       | `@RestControllerAdvice` extending `ResponseEntityExceptionHandler`                                                                              |
| `AppAuthenticationEntryPoint`   | `security/AppAuthenticationEntryPoint` | Writes 401 `ApiError` for Spring Security auth failures — **FUTURE (Spring Security)**                                                          |
| `AppAccessDeniedHandler`        | `security/AppAccessDeniedHandler`      | Writes 403 `ApiError` for access denied — **FUTURE (Spring Security)**                                                                          |
| `AppErrorController`            | `controller/AppErrorController`        | Fallback `ErrorController` for container-level 404/500 — **Phase 2**                                                                            |
| `CorrelationIdFeignInterceptor` | `client/CorrelationIdFeignInterceptor` | Implements `feign.RequestInterceptor`; forwards `X-Correlation-ID` and `X-Client-Ref-ID` on every Feign call — **FUTURE (Feign)**               |
| `FeignErrorDecoder`             | `client/FeignErrorDecoder`             | Translates `FeignException` to `DownstreamException` domain exception — **FUTURE (Feign)**                                                      |
| `FilterExceptionDelegate`       | `filter/FilterExceptionDelegate`       | Delegates filter exceptions to `HandlerExceptionResolver` — **FUTURE (Spring Security + JWT filter)**                                           |
| `ErrorMetricsHelper`            | `metrics/ErrorMetricsHelper`           | Micrometer counters tagged by `errorCode`, `httpStatus`, `requestPath`; called from `GlobalExceptionHandler` — **Phase 5**                      |
| `logback-spring.xml`            | `resources/logback-spring.xml`         | Dev console + prod JSON profiles — **Phase 2 (dev), Phase 5 (prod)**                                                                            |
| `AsyncConfig`                   | `config/AsyncConfig`                   | Copies MDC to child threads for `@Async` — **Phase 4**                                                                                          |


---

## 15. Out of Scope — This Project

These components are fully specified above but **not implemented** in the current `reference-service` because their prerequisite infrastructure is absent:


| Component                                      | Reason Out of Scope                                                 |
| ---------------------------------------------- | ------------------------------------------------------------------- |
| `AppAuthenticationEntryPoint` (401)            | Spring Security is not a dependency — no auth layer in this project |
| `AppAccessDeniedHandler` (403)                 | Spring Security is not a dependency — no role/permission model      |
| `FilterExceptionDelegate`                      | No JWT or custom security filters in this project                   |
| `CorrelationIdFeignInterceptor`                | No Feign client downstream HTTP calls in this project               |
| `FeignErrorDecoder`                            | No Feign client in this project                                     |
| Section 11 — Downstream API error handling     | No downstream service calls in this project                         |
| `DownstreamException` class                    | Created as a stub only — no Feign client to throw it yet            |
| `AuthorizationException` class                 | No authorization domain logic in this project                       |
| Rate limiting (429 / `ERR_5xxx`)               | No rate limiter in this project                                     |
| Message-driven error handling (Kafka/RabbitMQ) | No messaging infrastructure in this project                         |
| Idempotency keys on mutating endpoints         | Not required for this reference data service                        |


---

## 16. Future Implementation

Implement these when the corresponding infrastructure is introduced — in this project or in any new microservice built from this accelerator pattern:


| Trigger                                    | Components                                                                                 | Notes                                                                                                                                                               |
| ------------------------------------------ | ------------------------------------------------------------------------------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Adding **Spring Security + JWT**           | `AppAuthenticationEntryPoint`, `AppAccessDeniedHandler`, `FilterExceptionDelegate`         | `ErrorCode` enum already has `ERR_4xxx` slots reserved; wire all three into `SecurityConfig`                                                                        |
| Adding **Feign client** (downstream calls) | `CorrelationIdFeignInterceptor`, `FeignErrorDecoder`, `FeignConfig`, `DownstreamException` | Add `spring-cloud-starter-openfeign`; stub classes already exist in `client/`; interceptor implements `feign.RequestInterceptor` not `ClientHttpRequestInterceptor` |
| Adding **Resilience4j** (circuit breaker)  | Circuit breaker config, retry policy                                                       | Add `spring-cloud-starter-circuitbreaker-resilience4j`; retry only idempotent ops (GET/PUT); never retry 4xx; log once-on-open and once-on-recovery                 |
| Switching to **Redis as active cache**     | Redis circuit breaker                                                                      | Implement full cache outage circuit breaker; degrade to direct-DB mode on circuit open; emit `DOWN` on `/actuator/health`                                           |
| Adding **rate limiting**                   | 429 handler in `GlobalExceptionHandler`, `ERR_5xxx` code                                   | Add `@ExceptionHandler` for rate limit exception; set `Retry-After` response header; set `retryable: true`                                                          |
| **Multi-service deployment**               | OTel W3C Baggage for `clientRefId`                                                         | Propagate `clientRefId` as W3C Baggage so OTel SDK auto-forwards it to all downstream services                                                                      |
| Adding **Kafka / RabbitMQ**                | Message-driven MDC + DLQ handling                                                          | Copy MDC from message headers in consumers; use dead-letter queues for failed processing; set `correlationId` from message header, not generated                    |


