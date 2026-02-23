# Enterprise Error Handling — Implementation Reference

## Purpose

Reusable blueprint for implementing consistent, production-grade error handling in any Spring Boot 3.x microservice. Covers every layer from incoming request to error response.

---

## Package Structure

```
src/main/java/com/{group}/{service}/
│
├── filter/
│   └── CorrelationIdFilter.java       ← first filter in chain; sets MDC + request attrs
│
├── exception/
│   ├── ErrorCode.java                 ← enum: all error types with HTTP status + code string
│   ├── BaseApplicationException.java  ← abstract base; carries ErrorCode + meta map
│   ├── NotFoundException.java         ← 404; factory methods forEntity / forField
│   ├── BusinessException.java         ← 422/409; domain rule violations
│   └── DownstreamException.java       ← 502/503/504; thrown by Feign decoder (future)
│
├── model/
│   └── ApiError.java                  ← standard error response body (record + @Builder)
│
├── handler/
│   └── GlobalExceptionHandler.java    ← @RestControllerAdvice; handles all exceptions
│
├── controller/
│   └── AppErrorController.java        ← implements ErrorController; fallback for /error
│
├── metrics/
│   └── ErrorMetricsHelper.java        ← Micrometer counter app.errors.total (Phase 5)
│
└── security/  (FUTURE — add when Spring Security is introduced)
    ├── AppAuthenticationEntryPoint.java   ← 401 responses
    └── AppAccessDeniedHandler.java        ← 403 responses
```

---

## Class-by-Class Guide

### `CorrelationIdFilter` — `filter/`

**What it does**: Runs at `@Order(1)` — before every other filter. Resolves two tracing identifiers per request and makes them available to every log line and every error handler.

| Header | Behaviour |
|---|---|
| `X-Correlation-ID` | Taken from request header; UUID generated server-side if absent |
| `X-Client-Ref-ID` | Pass-through only; never generated; absent if client didn't send it |

**Key implementation points**:
- Puts both values in `MDC` (for logging) AND in `request.setAttribute` (for exception handlers)
- Echoes `X-Correlation-ID` on every response header (success and error)
- Clears both MDC values in a `finally` block to prevent thread pool leakage
- Uses `StringUtils.hasText()` — not `!= null` — to handle blank headers

**Why `request.setAttribute` as well as MDC?**
Exception handlers like `ResponseEntityExceptionHandler` overrides receive a `WebRequest`, not the raw thread's MDC. Reading from request attributes is reliable in all Spring execution paths.

```java
@Component
@Order(1)
public class CorrelationIdFilter extends OncePerRequestFilter {
    public static final String CORRELATION_ID_HEADER = "X-Correlation-ID";
    public static final String CLIENT_REF_ID_HEADER  = "X-Client-Ref-ID";
    public static final String MDC_CORRELATION_ID    = "correlationId";
    public static final String MDC_CLIENT_REF_ID     = "clientRefId";
    // ... set MDC, set request attrs, echo response header, clear in finally
}
```

---

### `ErrorCode` — `exception/`

**What it does**: Single source of truth for every error type. Each constant carries the HTTP status and a unique client-facing code string grouped by category.

| Group | Range | Examples |
|---|---|---|
| Business violations | ERR_1xxx | `BUSINESS_RULE_VIOLATION` (422), `DUPLICATE_RESOURCE` (409) |
| Not found | ERR_2xxx | `RESOURCE_NOT_FOUND` (404) |
| Validation | ERR_3xxx | `VALIDATION_FAILED` (400), `INVALID_PATH_VARIABLE` (400) |
| Auth (reserved) | ERR_4xxx | `UNAUTHENTICATED` (401), `FORBIDDEN` (403) |
| Infrastructure | ERR_5xxx | `DATABASE_ERROR` (500), `DOWNSTREAM_ERROR` (502), `UNEXPECTED_ERROR` (500) |

**Why an enum and not constants?** Each constant carries both its HTTP status and code string together. The handler calls `errorCode.getHttpStatus()` and `errorCode.getCode()` — no separate mapping needed.

---

### `BaseApplicationException` — `exception/`

**What it does**: Abstract base for all domain exceptions. Decouples the error code / HTTP status from the exception class name.

**Key design decisions**:
- `clientSafeMessage` in constructor: forces every throw site to write a user-facing message with no internal details
- `withMeta(key, value)` fluent builder: attaches diagnostic context that is logged but **never sent to the client**
- `getMeta()` returns unmodifiable map: handlers can log it safely

```java
throw NotFoundException.forField("ReferenceType", "typeCode", typeCode)
        .withMeta("requestedBy", userId);  // in logs only, not in ApiError
```

---

### `NotFoundException` / `BusinessException` — `exception/`

Both extend `BaseApplicationException`. Key point: they do NOT accept a free-form HTTP status — they use fixed `ErrorCode` values so the status is always consistent.

**`NotFoundException`** — provides factory methods instead of a public constructor:
- `forEntity(entityName, id)` — e.g. `"ReferenceType not found: COUNTRY"`
- `forField(entityName, fieldName, value)` — e.g. `"ReferenceType not found with code: COUNTRY"`

**`BusinessException`** — direct constructor; caller chooses which `ERR_1xxx` code:
```java
throw new BusinessException(ErrorCode.DUPLICATE_RESOURCE, "Reference code already exists")
        .withMeta("code", request.getCode());
```

---

### `DownstreamException` — `exception/` (FUTURE — Feign)

Stub class; compiles but no handler in `GlobalExceptionHandler` yet. Falls through to catch-all (500) if accidentally thrown. Activation requires:
1. Add `spring-cloud-starter-openfeign` dependency
2. Implement `FeignErrorDecoder` to map Feign exceptions → `DownstreamException`
3. Add `@ExceptionHandler(DownstreamException.class)` in `GlobalExceptionHandler`

---

### `ApiError` — `model/`

**What it does**: The single standard error response body shape. A Java `record` with `@Builder` and `@JsonInclude(NON_NULL)`.

```json
{
  "timestamp": "2025-06-15T10:30:00Z",
  "status": 422,
  "error": "Unprocessable Entity",
  "code": "ERR_1002",
  "message": "Reference code already exists",
  "path": "/api/v1/reference",
  "correlationId": "f47ac10b-...",
  "clientRefId": "sess_abc123",     ← omitted entirely if header not sent
  "fieldErrors": [                   ← omitted entirely for non-validation errors
    { "field": "code", "rejectedValue": "COUNTRY", "message": "must be unique" }
  ],
  "retryable": true                  ← only set for transient failures (timeouts, optimistic lock)
}
```

**Rules**:
- `message` must always be safe for end users — no SQL, stack traces, host names
- `fieldErrors` omitted (not empty array) when not a validation error
- `clientRefId` omitted when `X-Client-Ref-ID` header was absent
- `retryable` only `true` for transient failures

---

### `GlobalExceptionHandler` — `handler/`

**What it does**: Central `@RestControllerAdvice` that catches all exceptions and converts them to `ApiError` responses. Extends `ResponseEntityExceptionHandler` to override Spring MVC's default error format.

**Critical annotation**: `@RestControllerAdvice` with **no `basePackages` scoping**. Scoping prevents overrides like `handleHttpRequestMethodNotSupported` from taking priority over Spring's internal handler.

**Handler coverage**:

| Exception | Source | Status | ErrorCode |
|---|---|---|---|
| `NotFoundException` | Domain throw | 404 | `RESOURCE_NOT_FOUND` |
| `BusinessException` | Domain throw | 422/409 | varies |
| `ConstraintViolationException` | `@Validated` params | 400 | `VALIDATION_FAILED` |
| `MethodArgumentTypeMismatchException` | Bad path var type | 400 | `INVALID_PATH_VARIABLE` |
| `MethodArgumentNotValidException` | `@Valid` body | 400 | `VALIDATION_FAILED` + fieldErrors |
| `HttpMessageNotReadableException` | Malformed JSON | 400 | `INVALID_REQUEST_FORMAT` |
| `MissingServletRequestParameterException` | Missing query param | 400 | `MISSING_REQUIRED_PARAMETER` |
| `NoResourceFoundException` | Unknown URL (Spring 6.2+) | 404 | `RESOURCE_NOT_FOUND` |
| `HttpRequestMethodNotSupportedException` | Wrong HTTP method | 405 | `UNSUPPORTED_HTTP_METHOD` |
| `HttpMediaTypeNotSupportedException` | Wrong Content-Type | 415 | `UNSUPPORTED_MEDIA_TYPE` |
| `Exception` (catch-all) | Anything else | 500 | `UNEXPECTED_ERROR` |

**Log levels**: 4xx → `WARN` (no stack trace), 5xx → `ERROR` (full stack trace via `log.error(..., ex)`)

**Spring 6.2+ pitfall**: `NoResourceFoundException` for unknown URLs is handled by `ResponseEntityExceptionHandler.handleNoResourceFoundException`. Without an override it returns RFC 9457 `ProblemDetail` JSON instead of `ApiError`. Always override it explicitly.

---

### `AppErrorController` — `controller/`

**What it does**: Implements Spring Boot's `ErrorController` to intercept `/error` — the fallback path for errors that bypass `@RestControllerAdvice` entirely (e.g. the container rejects a request before the DispatcherServlet processes it).

**Why needed**: Without this, Spring Boot's "Whitelabel Error Page" or default `ProblemDetail` JSON is returned for some 404/500 scenarios. This controller ensures ALL error responses — including container-level ones — use `ApiError`.

**Key implementation**: Uses `@RequestMapping` (not `@GetMapping` or `@PostMapping`) on the handler method so it catches all HTTP methods.

```java
@RestController
@RequestMapping("${server.error.path:${error.path:/error}}")
public class AppErrorController implements ErrorController {
    @RequestMapping   // handles ALL methods — not @GetMapping
    public ResponseEntity<ApiError> handleError(HttpServletRequest request) { ... }
}
```

Reads status from `RequestDispatcher.ERROR_STATUS_CODE` and original URI from `RequestDispatcher.ERROR_REQUEST_URI`.

---

### `ErrorMetricsHelper` — `metrics/`

**What it does**: Wraps a Micrometer `Counter` to emit `app.errors.total` tagged by `errorCode`, `httpStatus`, and `requestPath`. Called from `GlobalExceptionHandler` after each handler.

**Phase 5 activation**: Wire it into every `@ExceptionHandler` and override in `GlobalExceptionHandler` by injecting `ErrorMetricsHelper` and calling `errorMetricsHelper.increment(code, status, path)`.

**Cardinality warning**: `requestPath` must be the path **template** (`/api/v1/reference/{type}`), not the actual path (`/api/v1/reference/COUNTRY`). Use `HandlerMappingIntrospector` to resolve the template from the raw URI. Without this, Prometheus will have millions of unique label combinations.

---

## Required Dependencies (`build.gradle.kts`)

```kotlin
implementation("org.springframework.boot:spring-boot-starter-web")         // servlet API, DispatcherServlet
implementation("org.springframework.boot:spring-boot-starter-validation")  // @Valid, @Validated, ConstraintViolation
implementation("org.springframework.boot:spring-boot-starter-actuator")    // /actuator/health, /actuator/prometheus
implementation("org.springframework.boot:spring-boot-starter-aop")         // needed if @Async or AOP used alongside
compileOnly("org.projectlombok:lombok")                                    // @Builder on ApiError
annotationProcessor("org.projectlombok:lombok")
runtimeOnly("io.micrometer:micrometer-registry-prometheus")                // exposes /actuator/prometheus
runtimeOnly("net.logstash.logback:logstash-logback-encoder:8.0")           // structured JSON logging (prod profile)
```

---

## Logback Configuration (`logback-spring.xml`)

Two profiles are required:

| Profile | Format | Used when |
|---|---|---|
| `default`, `dev`, `local` | Human-readable pattern with `%X{correlationId}` | Local development |
| `prod` | JSON via `LogstashEncoder` with `includeMdcKeyName` for `correlationId` and `clientRefId` | Docker / production |

**Pattern for dev**:
```xml
<pattern>%d{HH:mm:ss.SSS} [%thread] [%X{correlationId}] [%X{clientRefId}] %-5level %logger{36} - %msg%n</pattern>
```

**Encoder for prod** (`LogstashEncoder`):
```xml
<encoder class="net.logstash.logback.encoder.LogstashEncoder">
    <includeMdcKeyName>correlationId</includeMdcKeyName>
    <includeMdcKeyName>clientRefId</includeMdcKeyName>
</encoder>
```

---

## `application.yaml` — Phase-wise Auto-Configuration Exclusions

When DB/MongoDB/Redis dependencies are on the classpath but not yet wired, exclude their auto-configurations to prevent startup failures:

```yaml
spring:
  autoconfigure:
    exclude:
      - org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration
      - org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration
      - org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration
      - org.springframework.boot.autoconfigure.data.mongo.MongoDataAutoConfiguration
      - org.springframework.boot.autoconfigure.mongo.MongoAutoConfiguration
      - org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration
      - org.springframework.boot.autoconfigure.data.redis.RedisRepositoriesAutoConfiguration
```

Remove each exclusion in the phase where that dependency is configured.

---

## Request-to-Response Error Flow

### Layer Architecture

Every request passes through four ordered layers. An error is caught by the earliest layer that can handle it.

```
Simple:
Incoming HTTP Request
        │
        ▼
CorrelationIdFilter (@Order 1)
  - resolves / generates correlationId
  - reads clientRefId (pass-through)
  - sets MDC + request attributes
  - echoes X-Correlation-ID on response
        │
        ▼
DispatcherServlet → Controller
        │
        ├─ Happy path ──────────────────▶ 2xx response
        │
        ├─ Domain exception thrown ─────▶ GlobalExceptionHandler
        │   (NotFoundException,               reads request attrs
        │    BusinessException)               builds ApiError
        │                                     logs WARN/ERROR
        │
        ├─ Spring MVC exception ────────▶ GlobalExceptionHandler
        │   (MethodArgNotValid,               (overrides of ResponseEntityExceptionHandler)
        │    NoResourceFound, etc.)
        │
        ├─ Any other exception ─────────▶ GlobalExceptionHandler catch-all
        │                                     500 UNEXPECTED_ERROR
        │
        └─ Container-level error ───────▶ AppErrorController (/error)
            (before DispatcherServlet)         last line of defence
                                               same ApiError shape


Detail:
┌─────────────────────────────────────────────────────────────────────────────┐
│  LAYER 1 — Filter Chain  (always runs, even for unknown paths)              │
│  CorrelationIdFilter @Order(1)                                              │
│  · Resolve X-Correlation-ID (from header or generate UUID)                 │
│  · Read X-Client-Ref-ID (pass-through only — never generated)              │
│  · MDC.put(correlationId) + MDC.put(clientRefId)                           │
│  · request.setAttribute(correlationId) + request.setAttribute(clientRefId) │
│  · response.setHeader(X-Correlation-ID, correlationId)                     │
│  · finally: MDC.remove both — prevents thread pool leakage                 │
└────────────────────────────┬────────────────────────────────────────────────┘
                             │
              ┌──────────────┴───────────────┐
              │ Is path mapped to a handler? │
              └──────────────┬───────────────┘
                   │                   │
                  Yes                  No (path completely unknown
                   │                   before DispatcherServlet processes it)
                   │                   │
                   ▼                   ▼
┌──────────────────────┐   ┌─────────────────────────────────────────────────┐
│  LAYER 2             │   │  LAYER 4 — AppErrorController  /error fallback  │
│  DispatcherServlet   │   │  · Reads RequestDispatcher.ERROR_STATUS_CODE    │
│  routes to           │   │  · Reads RequestDispatcher.ERROR_REQUEST_URI    │
│  Controller method   │   │  · Reads correlationId from request attribute   │
└──────────┬───────────┘   │  · Builds ApiError (same shape as all errors)  │
           │               └──────────────────┬──────────────────────────────┘
    ┌──────┴──────┐                           │
    │             │                           ▼
    │ No       Exception               ApiError  404 ERR_2001
    │ exception thrown                 or 500 ERR_5099
    │             │
    ▼             ▼
 2xx        ┌─────────────────────────────────────────────────────────────────┐
Response    │  LAYER 3 — GlobalExceptionHandler  @RestControllerAdvice        │
            │                                                                 │
            │  Domain exceptions:                                             │
            │  · NotFoundException          → handleNotFound()  404          │
            │  · BusinessException          → handleBusiness()  422/409      │
            │                                                                 │
            │  Validation exceptions:                                         │
            │  · MethodArgumentNotValidException   → override  400 + fields  │
            │  · ConstraintViolationException      → direct    400 + fields  │
            │  · HttpMessageNotReadableException   → override  400           │
            │  · MissingServletRequestParameter    → override  400           │
            │  · MethodArgumentTypeMismatch        → direct    400           │
            │                                                                 │
            │  Routing exceptions:                                            │
            │  · NoResourceFoundException  → override  404  (Spring 6.2+)   │
            │  · HttpRequestMethodNotSupported → override  405               │
            │  · HttpMediaTypeNotSupported     → override  415               │
            │                                                                 │
            │  Catch-all:                                                     │
            │  · Exception                  → handleUnexpected()  500        │
            │                                                                 │
            │  Every handler:                                                 │
            │  · Reads correlationId + clientRefId from request attribute    │
            │  · Builds ApiError with ErrorCode enum                         │
            │  · 4xx → log.warn   5xx → log.error + full stack trace         │
            └─────────────────────────────────────────────────────────────────┘
```

---

### Exception-to-Response Routing

```mermaid
flowchart LR
    subgraph exThrown["Exception Thrown in Controller or Service"]
        e1["NotFoundException"]
        e2["BusinessException"]
        e3["ConstraintViolationException"]
        e4["MethodArgumentTypeMismatchException"]
        e5["MethodArgumentNotValidException"]
        e6["HttpMessageNotReadableException"]
        e7["MissingServletRequestParameterException"]
        e8["NoResourceFoundException"]
        e9["HttpRequestMethodNotSupportedException"]
        e10["HttpMediaTypeNotSupportedException"]
        e11["Exception — catch-all"]
    end

    subgraph geh["GlobalExceptionHandler — Handler Method"]
        h1["handleNotFound()"]
        h2["handleBusiness()"]
        h3["handleConstraintViolation()"]
        h4["handleTypeMismatch()"]
        h5["handleMethodArgumentNotValid()"]
        h6["handleHttpMessageNotReadable()"]
        h7["handleMissingServletRequestParameter()"]
        h8["handleNoResourceFoundException()"]
        h9["handleHttpRequestMethodNotSupported()"]
        h10["handleHttpMediaTypeNotSupported()"]
        h11["handleUnexpected()"]
    end

    subgraph apiResp["ApiError Response"]
        r1["404  ERR_2001  WARN"]
        r2["422 or 409  ERR_1001-1003  WARN"]
        r3["400  ERR_3001 + fieldErrors  WARN"]
        r4["400  ERR_3003  WARN"]
        r5["400  ERR_3001 + fieldErrors  WARN"]
        r6["400  ERR_3002  WARN"]
        r7["400  ERR_3004  WARN"]
        r8["404  ERR_2001  WARN"]
        r9["405  ERR_3005  WARN"]
        r10["415  ERR_3006  WARN"]
        r11["500  ERR_5099  ERROR + stack trace"]
    end

    e1 --> h1 --> r1
    e2 --> h2 --> r2
    e3 --> h3 --> r3
    e4 --> h4 --> r4
    e5 --> h5 --> r5
    e6 --> h6 --> r6
    e7 --> h7 --> r7
    e8 --> h8 --> r8
    e9 --> h9 --> r9
    e10 --> h10 --> r10
    e11 --> h11 --> r11
```

---

### What Every `ApiError` Response Contains

Regardless of which layer or handler produces the error, the response shape is always identical:

**Always present** (no exceptions):

| Field | Source | Example |
|---|---|---|
| `timestamp` | `Instant.now()` at handler time | `"2026-02-23T10:30:00Z"` |
| `status` | `ErrorCode.getHttpStatus().value()` | `404` |
| `error` | `ErrorCode.getHttpStatus().getReasonPhrase()` | `"Not Found"` |
| `code` | `ErrorCode.getCode()` | `"ERR_2001"` |
| `message` | Client-safe string — no SQL/stack traces/hostnames | `"Reference type not found with typeCode: INVALID"` |
| `path` | Original request URI — never `/error` | `"/api/v1/reference/INVALID"` |
| `correlationId` | From `request.getAttribute(MDC_CORRELATION_ID)` — always a UUID | `"f47ac10b-58cc-..."` |

**Conditionally present** (omitted by `@JsonInclude(NON_NULL)` when not applicable):

| Field | Present when | Example |
|---|---|---|
| `clientRefId` | `X-Client-Ref-ID` header was sent | `"sess_8f3a2b91"` |
| `fieldErrors[]` | Validation errors only (`ERR_3001`) | `[{"field":"code","message":"must not be blank"}]` |
| `retryable` | Transient failures only — timeouts, optimistic lock | `true` |

---

## Checklist for a New Service

- [ ] Add all dependencies listed above to `build.gradle.kts`
- [ ] Create `filter/CorrelationIdFilter.java` — copy exactly, change package
- [ ] Create `exception/ErrorCode.java` — add domain-specific codes to ERR_1xxx range
- [ ] Create `exception/BaseApplicationException.java` — copy exactly
- [ ] Create `exception/NotFoundException.java` and `BusinessException.java` — copy exactly
- [ ] Create `exception/DownstreamException.java` stub if Feign planned
- [ ] Create `model/ApiError.java` — copy exactly
- [ ] Create `handler/GlobalExceptionHandler.java` — copy exactly, no `basePackages` on `@RestControllerAdvice`
- [ ] Create `controller/AppErrorController.java` — copy exactly
- [ ] Configure `logback-spring.xml` with `dev`/`local`/`prod` profiles
- [ ] Add `autoconfigure.exclude` to `application.yaml` for any unready dependencies
- [ ] Add `server.error.whitelabel.enabled: false` to `application.yaml` (optional but clean)
