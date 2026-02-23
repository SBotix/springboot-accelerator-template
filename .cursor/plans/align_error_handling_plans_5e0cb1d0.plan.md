---
name: Align Error Handling Plans
overview: Thread the enterprise error handling plan into the main accelerator plan by mapping each component to its correct phase, expanding thin Phase 2 error handling spec to the full implementation detail, and marking out-of-scope items in the error handling plan.
todos:
  - id: update-error-plan-mapping
    content: "Add phase mapping section + update todos in final_error_handling_plan_1eed60a2.plan.md (mark security/downstream items cancelled); add Section 15 (Out of Scope) and Section 16 (Future Implementation)"
    status: pending
  - id: update-main-plan-phase2
    content: "Expand Phase 2 error handling section in spring_boot_accelerator_plan_0f3e39e4.plan.md with full spec: CorrelationIdFilter, ErrorCode, exception hierarchy, ApiError, GlobalExceptionHandler, AppErrorController, logback"
    status: pending
  - id: update-main-plan-phase3
    content: Add DB layer wrapping and cache graceful degradation subsection to Phase 3 in main plan
    status: pending
  - id: update-main-plan-phase4
    content: Add AsyncConfig MDC propagation subsection to Phase 4 in main plan
    status: pending
  - id: update-main-plan-phase5
    content: Add ErrorMetricsHelper and logback prod JSON profile subsection to Phase 5 in main plan
    status: pending
isProject: false
---

# Align Error Handling Plans

## What changes in `final_error_handling_plan_1eed60a2.plan.md`

### 1. Add a **Phase Mapping** section immediately after the comparison table

```
Phase 2 (Core)   — CorrelationIdFilter, ErrorCode, exception hierarchy,
                    ApiError, GlobalExceptionHandler, AppErrorController,
                    logback-spring.xml (dev)
Phase 3 (DB)     — DB layer wrapping, cache layer graceful degradation
Phase 4 (Async)  — AsyncConfig (MDC copy to child threads)
Phase 5 (OTel)   — ErrorMetricsHelper, logback-spring.xml (prod JSON)
```

Update the frontmatter `todos` to reflect phase grouping and mark out-of-scope items as `cancelled`.

---

### 2. Add a **Section 15 — Out of Scope for This Project** at the end of the error handling plan

These components are fully specified in the plan but **not implemented** in the current `reference-service` project because their prerequisite infrastructure is absent:


| Component                                      | Reason Out of Scope                                         |
| ---------------------------------------------- | ----------------------------------------------------------- |
| `AppAuthenticationEntryPoint` (401)            | Spring Security not a dependency — no auth layer            |
| `AppAccessDeniedHandler` (403)                 | Spring Security not a dependency — no role/permission model |
| `FilterExceptionDelegate`                      | No JWT or custom security filters in this project           |
| `CorrelationIdClientInterceptor`               | No Feign/RestClient downstream HTTP calls in this project   |
| Section 11 — Downstream API error handling     | No downstream service calls in this project                 |
| `AuthorizationException` class                 | No authorization domain logic in this project               |
| Rate limiting (429 / `ERR_5xxx`)               | No rate limiter in this project                             |
| Message-driven error handling (Kafka/RabbitMQ) | No messaging infrastructure in this project                 |
| Idempotency keys on mutating endpoints         | Not required for this simple reference data service         |


---

### 3. Add a **Section 16 — Future Implementation** at the end of the error handling plan

These items should be implemented when the corresponding infrastructure is introduced — in this project or in any new microservice built from this accelerator pattern:


| When                          | Component                                                                          | What to do                                                                                                                                                                      |
| ----------------------------- | ---------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Adding Spring Security + JWT  | `AppAuthenticationEntryPoint`, `AppAccessDeniedHandler`, `FilterExceptionDelegate` | Implement all three; `ErrorCode` enum already has `ERR_4xxx` slots reserved; wire into `SecurityConfig`                                                                         |
| Adding Feign/RestClient calls | `CorrelationIdClientInterceptor`                                                   | Implement as `ClientHttpRequestInterceptor`; register on every `RestClient`/`WebClient`/`FeignClient` bean; forward `X-Client-Ref-ID` only to services that log session context |
| Adding Feign/RestClient calls | Resilience4j circuit breaker + retry                                               | Add `spring-cloud-starter-circuitbreaker-resilience4j`; retry only idempotent ops (GET/PUT); never retry 4xx; log once-on-open and once-on-recovery                             |
| Switching to Redis cache      | Redis circuit breaker                                                              | Implement full cache outage circuit breaker using Resilience4j; degrade to direct-DB mode on circuit open; emit `DOWN` on `/actuator/health`                                    |
| Adding rate limiting          | 429 handler + `ERR_5xxx` code                                                      | Add `@ExceptionHandler` for `RateLimitExceededException` (or equivalent); set `Retry-After` response header; set `retryable: true`                                              |
| Multi-service deployment      | OTel W3C Baggage for `clientRefId`                                                 | Propagate `clientRefId` as W3C Baggage instead of forwarding manually per interceptor; OTel SDK handles it automatically to all downstream services                             |
| Adding Kafka/RabbitMQ         | Message-driven error handling                                                      | Copy MDC from message headers in consumers; use dead-letter queues for failed processing; set `correlationId` from message header, not generate new                             |


---

## What changes in `spring_boot_accelerator_plan_0f3e39e4.plan.md`

### Phase 2 — expand error handling section (biggest change)

Replace the current 2-line error handling summary with the full implementation spec:

- **Package layout** — `exception/`, `model/`, `filter/`, `handler/`, `controller/` under `com.siabotix.referenceservice`
- `**ErrorCode` enum** — all categories (`ERR_1xxx`–`ERR_5xxx`) with HTTP status + internal code
- **Exception hierarchy** — `BaseApplicationException` (with `.withMeta()` builder), `NotFoundException` (factory methods), `BusinessException`
- `**ApiError` model** — all 9 fields including `correlationId`, `clientRefId`, `fieldErrors`, `retryable`; note `clientRefId` omitted (not null) when absent
- `**CorrelationIdFilter`** — resolve `X-Correlation-ID` (header → fallback → UUID), read `X-Client-Ref-ID` (pass-through only), set both in MDC + request attributes, echo `X-Correlation-ID` on every response, clear MDC in `finally`
- `**GlobalExceptionHandler`** — `@RestControllerAdvice(basePackages = "com.siabotix.referenceservice")` scoped to exclude actuator; extends `ResponseEntityExceptionHandler`; explicit handlers for `NotFoundException` (404), `BusinessException` (422/409), `ConstraintViolationException` (400 + fieldErrors), `MethodArgumentTypeMismatchException` (400 — dangerous default is 500); overrides for `handleMethodArgumentNotValid`, `handleHttpMessageNotReadable`, `handleMissingServletRequestParameter`, `handleHttpRequestMethodNotSupported`, `handleHttpMediaTypeNotSupported`; catch-all `Exception` (500, full stack at ERROR); all read `correlationId`/`clientRefId` from request attributes
- `**AppErrorController**` — implements `ErrorController`, returns standard `ApiError` for container-level 404/500 that bypass `@RestControllerAdvice`
- `**logback-spring.xml**` — dev profile: human-readable console with MDC fields; prod profile: Logstash JSON encoder (placeholder — activated in Phase 5)

### Phase 3 — add DB and cache error handling subsection

New subsection **"Error Handling additions for Phase 3"**:

- Wrap `DataAccessException`, `DataIntegrityViolationException` (→ `BusinessException` 409), `OptimisticLockingFailureException` (→ `BusinessException`, `retryable:true`), `TransactionSystemException` (→ 500) at the service boundary — never let JPA exceptions reach the controller
- Cache: wrap get/put/evict in try/catch; log WARN and degrade gracefully (proceed to DB) on any `CacheException`; never propagate cache failure to the client

### Phase 4 — add AsyncConfig subsection

New subsection **"MDC propagation for @Async"**:

- Implement `AsyncConfig` extending `AsyncConfigurerSupport`; override `getAsyncExecutor()` to return a `TaskDecorator`-wrapped thread pool that copies MDC snapshot to child thread and restores/clears it after execution
- Reason: `AuditService.saveAsync()` runs on a background thread; without this, `correlationId` and `clientRefId` will be blank in audit log lines

### Phase 5 — add ErrorMetricsHelper subsection

New subsection **"Error Metrics"**:

- `ErrorMetricsHelper` uses `MeterRegistry` to increment `app.errors.total` counter tagged by `errorCode`, `httpStatus`, `requestPath`
- Called from `GlobalExceptionHandler` after each handler; replaces the Grafana dashboard placeholder "API error rate" panel with real data
- Activate logback prod JSON profile: add `SPRING_PROFILES_ACTIVE=prod` or `--spring.profiles.active=prod` in the Docker Compose `reference-service` env block

---

## Files to change

- `[final_error_handling_plan_1eed60a2.plan.md](.cursor/plans/final_error_handling_plan_1eed60a2.plan.md)` — add phase mapping section, update todos
- `[spring_boot_accelerator_plan_0f3e39e4.plan.md](.cursor/plans/spring_boot_accelerator_plan_0f3e39e4.plan.md)` — expand Phase 2 error handling, add subsections to Phase 3, 4, 5

