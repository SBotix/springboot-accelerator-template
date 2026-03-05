---
name: Phase 3 Implementation
overview: Step-by-step implementation of Phase 3 — replacing the in-memory stub with real PostgreSQL persistence via JPA + Flyway, adding Caffeine caching, and extending entities/DTOs to match the new production schema. Each step ends with a specific test before moving on.
todos:
  - id: step1-config
    content: "Step 1: Unlock DB in application.yaml — remove 3 exclusions, add datasource/JPA/Flyway/Caffeine config. Test: app starts, Flyway applies V1/V2/V3, pgAdmin shows tables and seed data"
    status: completed
  - id: step2-entities
    content: "Step 2: Update ReferenceType and ReferenceValue JPA entities to match full V1 schema (all 14/17 columns, JSONB metadata, LocalDate date window). Test: app starts with ddl-auto=validate, no Hibernate errors"
    status: completed
  - id: step3-dtos
    content: "Step 3: Extend ReferenceValueDto, add ReferenceTypeDto (new), extend CreateReferenceRequest, add UpdateReferenceRequest (new). Test: compiles cleanly"
    status: completed
  - id: step4-repos
    content: "Step 4: Fix ReferenceValueRepository JPQL date-window query, add findByTypeCodeAndCode, add ReferenceTypeRepository findAllActive. Test: Spring Data validates JPQL at startup"
    status: completed
  - id: step5-service
    content: "Step 5: (5a) Replace ReferenceService stub — 7 methods with DB wrapping. (5b) Add OPTIMISTIC_LOCK_CONFLICT to ErrorCode. (5c) Add 3 new DB handlers to GlobalExceptionHandler (DataIntegrityViolation→409, OptimisticLock→409 retryable, TransactionSystem→500 ERROR). Test: app starts, no wiring errors"
    status: completed
  - id: step6-controller
    content: "Step 6: Update ReferenceController — add 5 new endpoints (listTypes, getByTypeAndCode, getBySystem, update, deactivate). Test: all 7 Postman scenarios pass"
    status: in_progress
  - id: step7-cache
    content: "Step 7: Validate Caffeine caching — cache miss on first call, cache hit on second, eviction after POST/PUT/DELETE"
    status: pending
  - id: step8-docker
    content: "Step 8: Uncomment SPRING_DATASOURCE_* in docker-compose.yml, rebuild Docker. Test: Flyway runs, all 7 endpoints work, traces in Grafana"
    status: pending
  - id: step9-commit
    content: "Step 9: Commit all Phase 3 changes"
    status: pending
isProject: false
---

# Phase 3 — Step-by-Step Implementation Plan

## Endpoints — Phase 3 delivers 7 REST endpoints


| #   | Method   | Path                                  | Purpose                                                  | Status                     |
| --- | -------- | ------------------------------------- | -------------------------------------------------------- | -------------------------- |
| 1   | `GET`    | `/api/v1/reference/types`             | List all active reference types — Angular type-selector  | New                        |
| 2   | `GET`    | `/api/v1/reference/{typeCode}`        | Get active values for a type — dropdown population       | Exists (enriched response) |
| 3   | `GET`    | `/api/v1/reference/{typeCode}/{code}` | Resolve single code → description — NCPDP code lookup    | New                        |
| 4   | `GET`    | `/api/v1/reference/ncpdp/{typeCode}`  | NCPDP-scoped lookup via `fn_get_active_values_by_system` | New                        |
| 5   | `POST`   | `/api/v1/reference`                   | Create a new reference value                             | Exists (enriched request)  |
| 6   | `PUT`    | `/api/v1/reference/{typeCode}/{code}` | Update an existing value (admin)                         | New                        |
| 7   | `DELETE` | `/api/v1/reference/{typeCode}/{code}` | Soft-delete — sets `active=false`, no data loss          | New                        |


> Spring MVC path resolution note: literal `/types` and `/ncpdp/{typeCode}` have precedence over `/{typeCode}` so there are no routing conflicts.

---

## OWASP Security Controls — Phase 3


| OWASP Risk                                  | Control                                                                                                               | Where applied                                 | Status            |
| ------------------------------------------- | --------------------------------------------------------------------------------------------------------------------- | --------------------------------------------- | ----------------- |
| A03 Injection — SQL                         | JPQL named params (`:typeCode`, `:code`)                                                                              | Step 4 — Repositories                         | ✓ Built-in        |
| A03 Injection — SQL                         | Spring Data derived query auto-binding                                                                                | Step 4 — Repositories                         | ✓ Built-in        |
| A03 Injection — SQL                         | Parameterized native query for PG functions                                                                           | Step 5 — Service                              | Added to plan     |
| A03 Injection — Input                       | `@Pattern` on typeCode/code (uppercase alphanumeric only)                                                             | Step 3 — DTOs + Step 6 — Controller path vars | Added to plan     |
| A03 Injection — Input                       | `@Size` bounds on all string fields (description 2000, tooltip 500, category 100)                                     | Step 3 — DTOs                                 | Added to plan     |
| A03 Injection — Input                       | metadata Map max 50 keys enforced in service                                                                          | Step 5 — Service                              | Added to plan     |
| A03 Injection — Input                       | `effectiveTo >= effectiveFrom` cross-field check                                                                      | Step 5 — Service                              | Added to plan     |
| A01 Broken Access Control — Mass Assignment | Explicit field-by-field mapping in `update()`; immutable fields (`id`, `type_id`, `code`, `created_at`) never touched | Step 5 — Service                              | Added to plan     |
| A02 Sensitive Data                          | Generic error messages; no constraint names in responses                                                              | Step 5c — GlobalExceptionHandler              | ✓ Already safe    |
| A02 Sensitive Data                          | `show-sql: false` in prod                                                                                             | Step 1 — Config                               | ✓ Already in plan |
| A02 Sensitive Data                          | `meta` map in exceptions logged only, never in API response                                                           | Phase 2 — BaseApplicationException            | ✓ Already safe    |
| A05 Misconfiguration                        | `ddl-auto: validate` (Flyway owns schema)                                                                             | Step 1 — Config                               | ✓ Already in plan |
| A05 Misconfiguration                        | `open-in-view: false`                                                                                                 | Step 1 — Config                               | ✓ Already in plan |
| A09 Logging                                 | INFO-level logging for all write operations (CREATE/UPDATE/DEACTIVATE)                                                | Step 5 — Service                              | Added to plan     |
| A09 Logging                                 | WARN for 4xx, ERROR with stack trace for 5xx                                                                          | Phase 2 — GlobalExceptionHandler              | ✓ Already safe    |


---

## Files touched in this phase

**Config:**

- `[application.yaml](reference-service/src/main/resources/application.yaml)` — unlock DB, add datasource/JPA/Flyway/cache config

**Entities:**

- `[ReferenceType.java](reference-service/src/main/java/com/siabotix/referenceservice/entity/ReferenceType.java)` — add all 14 V1 columns
- `[ReferenceValue.java](reference-service/src/main/java/com/siabotix/referenceservice/entity/ReferenceValue.java)` — add all 17 V1 columns incl. JSONB metadata + date window

**DTOs — existing (extend):**

- `[ReferenceValueDto.java](reference-service/src/main/java/com/siabotix/referenceservice/dto/ReferenceValueDto.java)` — add description, tooltip, category, externalCode, metadata
- `[CreateReferenceRequest.java](reference-service/src/main/java/com/siabotix/referenceservice/dto/CreateReferenceRequest.java)` — add optional new fields

**DTOs — new files:**

- `[ReferenceTypeDto.java](reference-service/src/main/java/com/siabotix/referenceservice/dto/ReferenceTypeDto.java)` — response for `GET /types` (id, code, name, description, tooltip, externalSystem, externalVersion, displayOrder, active)
- `[UpdateReferenceRequest.java](reference-service/src/main/java/com/siabotix/referenceservice/dto/UpdateReferenceRequest.java)` — request body for `PUT /{typeCode}/{code}` (all fields optional — partial update)

**Repositories:**

- `[ReferenceValueRepository.java](reference-service/src/main/java/com/siabotix/referenceservice/repository/ReferenceValueRepository.java)` — JPQL date-window query, add `findByType_CodeAndCode`, `existsByType_CodeAndCode`
- `[ReferenceTypeRepository.java](reference-service/src/main/java/com/siabotix/referenceservice/repository/ReferenceTypeRepository.java)` — add `findAllByActiveTrueOrderByDisplayOrderAscCodeAsc`

**Service + exception handling:**

- `[ReferenceService.java](reference-service/src/main/java/com/siabotix/referenceservice/service/ReferenceService.java)` — replace stub, implement all 7 service methods
- `[GlobalExceptionHandler.java](reference-service/src/main/java/com/siabotix/referenceservice/handler/GlobalExceptionHandler.java)` — add 3 new DB exception handlers (see Step 5 detail below)
- `[ErrorCode.java](reference-service/src/main/java/com/siabotix/referenceservice/exception/ErrorCode.java)` — add `OPTIMISTIC_LOCK_CONFLICT (ERR_1004, 409 CONFLICT)`

**Controller:**

- `[ReferenceController.java](reference-service/src/main/java/com/siabotix/referenceservice/controller/ReferenceController.java)` — add 5 new endpoint methods, update Javadoc

---

## Step 1 — Unlock DB and run Flyway migrations

**What changes:**

- `application.yaml`: remove 3 DB autoconfigure exclusions, add datasource + JPA + Flyway + Caffeine config
- Keep all other exclusions (MongoDB, Redis) — they are unlocked in later phases

```yaml
spring:
  datasource:
    url: ${SPRING_DATASOURCE_URL:jdbc:postgresql://localhost:5432/referencedb}
    username: ${SPRING_DATASOURCE_USERNAME:postgres}
    password: ${SPRING_DATASOURCE_PASSWORD:${POSTGRES_PASSWORD}}
  jpa:
    hibernate:
      ddl-auto: validate
    show-sql: false
    open-in-view: false
  flyway:
    enabled: true
    locations: classpath:db/migration
  cache:
    type: caffeine
    caffeine:
      spec: maximumSize=500,expireAfterWrite=10m
```

**Test before moving on:**

- Run `./gradlew :reference-service:bootRun` (ensure `POSTGRES_PASSWORD=secret` is exported)
- App must start — Flyway log lines confirm: `Successfully applied 3 migrations`
- Hit `GET /actuator/health` → `{"status":"UP"}`
- In pgAdmin (`http://localhost:5050`): verify tables `reference_type`, `reference_value`, views `v_active_reference_values`, `v_reference_lookup`, functions `fn_get_active_values`, `fn_get_active_values_by_system`, and seed rows exist
- Run in pgAdmin: `SELECT * FROM fn_get_active_values('COUNTRY');` → 5 rows (AUS, NZL, GBR, USA, CAN)
- Run: `SELECT * FROM fn_get_active_values_by_system('NCPDP', 'NCPDP_REJECT_CODE');` → 10 rows

---

## Step 2 — Update JPA entities to match V1 schema

**What changes — `ReferenceType`:** Add all columns from V1 DDL:
`description`, `tooltip`, `externalSystem`, `externalVersion`, `active`, `displayOrder`, `createdBy`, `updatedAt` (trigger-managed: `insertable=false, updatable=false`), `updatedBy`

**What changes — `ReferenceValue`:** Add all columns from V1 DDL:
`description`, `tooltip`, `category`, `externalCode`, `metadata` (JSONB → `Map<String, Object>`), `effectiveFrom` (LocalDate), `effectiveTo` (LocalDate), audit columns

```java
// JSONB mapping using Hibernate 6 native JSON support
@JdbcTypeCode(SqlTypes.JSON)
@Column(columnDefinition = "jsonb")
private Map<String, Object> metadata;
```

**Test before moving on:**

- Restart the app — `hibernate.ddl-auto: validate` must pass (schema matches entities exactly)
- App starts cleanly, no Hibernate mapping errors in logs
- Entities do NOT need to match views or functions — only base tables

---

## Step 3 — Update DTOs and Request (OWASP A01/A03 input validation)

`**ReferenceValueDto`** — extend record (used by endpoints 2, 3, 4, 5, 6):

- Add: `description`, `tooltip`, `category`, `externalCode`, `metadata` (`Map<String, Object>`)
- Keep: `id`, `typeCode`, `code`, `name`, `displayOrder`, `active`

`**ReferenceTypeDto`** — new record (used by endpoint 1 `GET /types`):

```java
public record ReferenceTypeDto(
    Long id, String code, String name,
    String description, String tooltip,
    String externalSystem, String externalVersion,
    Integer displayOrder, boolean active
) {}
```

`**CreateReferenceRequest**` — extend with OWASP A03 `@Size` and `@Pattern` constraints:

```java
// Existing fields — add @Pattern for defense-in-depth (JPQL already prevents SQL injection,
// but @Pattern prevents unexpected characters reaching the DB at all)
@NotBlank @Size(max = 50)
@Pattern(regexp = "[A-Z][A-Z0-9_]*", message = "typeCode must be uppercase alphanumeric/underscore")
private String typeCode;

@NotBlank @Size(max = 50)
@Pattern(regexp = "[A-Z0-9_-]+", message = "code must be uppercase alphanumeric/dash/underscore")
private String code;

// New optional fields — all bounded to prevent oversized payloads (DoS defense)
@NotBlank @Size(max = 255)  private String name;
@Size(max = 2000)           private String description;
@Size(max = 500)            private String tooltip;
@Size(max = 100)
@Pattern(regexp = "[A-Za-z0-9/ ]*") private String category;
@Min(0) @Max(9999)          private Integer displayOrder;
private Map<String, Object> metadata;   // size validated in service (see Step 5)
```

`**UpdateReferenceRequest**` — new class (endpoint 6 `PUT`); all fields optional.

> **OWASP A01 — Mass Assignment prevention:** Only the fields listed below can be updated.
> The service **must never** copy all request fields onto the entity blindly (no `BeanUtils.copyProperties`).
> The following fields are **permanently immutable** after creation and must never appear in this class:
> `id`, `type_id`, `code` (business key — changing it would break all downstream references),
> `external_system`, `external_version` (standard-mandated), `created_at`, `created_by`.

```java
// OWASP A01: explicit whitelist — only these fields may be updated
@Size(max = 255)            String name;
@Size(max = 2000)           String description;
@Size(max = 500)            String tooltip;
@Size(max = 100)
@Pattern(regexp = "[A-Za-z0-9/ ]*") String category;
@Min(0) @Max(9999)          Integer displayOrder;
Boolean active;
Map<String, Object> metadata;
LocalDate effectiveFrom;
LocalDate effectiveTo;
// Cross-field constraint validated in service: effectiveTo must be null OR >= effectiveFrom
```

**Path variable constraints** — on controller methods (OWASP A03 defense-in-depth):

```java
// @Validated on controller class activates ConstraintViolationException → 400 via existing handler
@PathVariable @Pattern(regexp = "[A-Z][A-Z0-9_]*") @Size(max = 50) String typeCode
@PathVariable @Pattern(regexp = "[A-Z0-9_-]+")     @Size(max = 50) String code
```

**Test before moving on:**

- App starts, no compilation errors
- `POST /api/v1/reference` with `typeCode="1invalid"` → 400, fieldError on `typeCode`
- `GET /api/v1/reference/lowercase_type` → 400, constraintViolation on typeCode path variable

---

## Step 4 — Fix repositories

`**ReferenceValueRepository`** — replace the incorrect stub and add new methods:

```java
// Active + date-window query (supports endpoints 2 and 4)
@Query("""
    SELECT rv FROM ReferenceValue rv JOIN rv.type rt
    WHERE rt.code = :typeCode
      AND rv.active = true AND rt.active = true
      AND (rv.effectiveFrom IS NULL OR rv.effectiveFrom <= CURRENT_DATE)
      AND (rv.effectiveTo   IS NULL OR rv.effectiveTo   >= CURRENT_DATE)
    ORDER BY rv.displayOrder, rv.code
""")
List<ReferenceValue> findActiveByTypeCode(@Param("typeCode") String typeCode);

// Single value lookup (endpoint 3)
Optional<ReferenceValue> findByType_CodeAndCode(String typeCode, String code);

// Duplicate check (endpoint 5 POST)
boolean existsByType_CodeAndCode(String typeCode, String code);
```

Note: `findByTypeCodeAndActiveTrue` in the stub was wrong — `typeCode` is not a direct field; it lives on the `@ManyToOne` `type` relationship. The corrected derived query syntax uses `Type_Code` (underscore = navigate the association).

`**ReferenceTypeRepository**` — add active-types query (endpoint 1):

```java
// All active types ordered for Angular type-selector (endpoint 1)
List<ReferenceType> findAllByActiveTrueOrderByDisplayOrderAscCodeAsc();
```

`findByCode` and `existsByCode` are already correct — just remove TODO comment.

**Test before moving on:**

- App starts — Spring Data validates all JPQL and derived queries at startup; errors appear in logs immediately

---

## Step 5 — Replace in-memory stub in ReferenceService

**What changes:**

- Inject `ReferenceTypeRepository` and `ReferenceValueRepository`
- Remove `SEED_DATA` map and `idCounter`
- Implement all 7 service methods:


| Service method                     | Used by    | Cache annotation                                                     |
| ---------------------------------- | ---------- | -------------------------------------------------------------------- |
| `listTypes()`                      | Endpoint 1 | `@Cacheable("referenceTypes")`                                       |
| `getByType(typeCode)`              | Endpoint 2 | `@Cacheable("referenceValues")` — existing                           |
| `getByTypeAndCode(typeCode, code)` | Endpoint 3 | `@Cacheable("referenceValue")`                                       |
| `getBySystem(system, typeCode)`    | Endpoint 4 | `@Cacheable("referenceValues")`                                      |
| `create(request)`                  | Endpoint 5 | `@CacheEvict({"referenceValues","referenceTypes"})`                  |
| `update(typeCode, code, request)`  | Endpoint 6 | `@CacheEvict({"referenceValues","referenceValue","referenceTypes"})` |
| `deactivate(typeCode, code)`       | Endpoint 7 | `@CacheEvict({"referenceValues","referenceValue","referenceTypes"})` |


**OWASP A01 — Mass assignment prevention in `update()`:**
The service must **never** do `BeanUtils.copyProperties(request, entity)`. Apply only non-null fields explicitly:

```java
// SAFE — explicit field-by-field mapping; immutable fields (id, type_id, code,
// external_system, created_at, created_by) are never touched
if (request.getName()        != null) entity.setName(request.getName());
if (request.getDescription() != null) entity.setDescription(request.getDescription());
if (request.getTooltip()     != null) entity.setTooltip(request.getTooltip());
if (request.getCategory()    != null) entity.setCategory(request.getCategory());
if (request.getMetadata()    != null) entity.setMetadata(request.getMetadata());
if (request.getDisplayOrder()!= null) entity.setDisplayOrder(request.getDisplayOrder());
if (request.getActive()      != null) entity.setActive(request.getActive());
// Cross-field date window validation (OWASP A03)
if (request.getEffectiveFrom() != null || request.getEffectiveTo() != null) {
    LocalDate from = request.getEffectiveFrom() != null
        ? request.getEffectiveFrom() : entity.getEffectiveFrom();
    LocalDate to = request.getEffectiveTo() != null
        ? request.getEffectiveTo() : entity.getEffectiveTo();
    if (from != null && to != null && to.isBefore(from)) {
        throw new BusinessException(ErrorCode.VALIDATION_FAILED,
            "effectiveTo must not be before effectiveFrom");
    }
    entity.setEffectiveFrom(request.getEffectiveFrom());
    entity.setEffectiveTo(request.getEffectiveTo());
}
```

**OWASP A03 — metadata size validation in service** (Bean Validation cannot express Map depth):

```java
// Guard against oversized metadata payloads (DoS prevention)
if (request.getMetadata() != null && request.getMetadata().size() > 50) {
    throw new BusinessException(ErrorCode.VALIDATION_FAILED,
        "metadata must not contain more than 50 keys");
}
```

**OWASP A03 — Parameterized native query for PostgreSQL functions:**

```java
// SAFE — named parameter binding, never string concatenation
@Query(value = "SELECT * FROM fn_get_active_values_by_system(:system, :typeCode)",
       nativeQuery = true)
List<Object[]> findByExternalSystem(
    @Param("system") String system,
    @Param("typeCode") String typeCode);
```

**OWASP A09 — INFO-level logging for write operations:**

```java
// Reads: DEBUG only (high volume, not security-relevant)
log.debug("getByType typeCode={}", typeCode);

// Writes: INFO (security-relevant — auditable operations)
log.info("CREATE reference value typeCode={} code={}", request.getTypeCode(), request.getCode());
log.info("UPDATE reference value typeCode={} code={} fields={}", typeCode, code, changedFields);
log.info("DEACTIVATE reference value typeCode={} code={}", typeCode, code);
```

**DB exception wrapping at the service boundary:**

```java
try {
    return referenceValueRepository.save(entity);
} catch (DataIntegrityViolationException ex) {
    throw new BusinessException(ErrorCode.DUPLICATE_RESOURCE,
        "Reference value '" + code + "' already exists for type '" + typeCode + "'", ex);
} catch (OptimisticLockingFailureException ex) {
    throw new BusinessException(ErrorCode.OPTIMISTIC_LOCK_CONFLICT,
        "Concurrent update detected. Please retry.", ex);
}
// TransactionSystemException is NOT caught here — propagates to GlobalExceptionHandler
```

---

### 5b — ErrorCode.java

Add one new code in the `ERR_1xxx` Business rule group (after `INVALID_STATE_TRANSITION`):

```java
OPTIMISTIC_LOCK_CONFLICT(HttpStatus.CONFLICT, "ERR_1004"),
// 409 Conflict — concurrent update detected; client should retry
```

---

### 5c — GlobalExceptionHandler.java

**Integration analysis — Phase 2 handlers vs Phase 3 additions:**


| Exception                                   | Phase 2                                   | Phase 3 action                                                                     |
| ------------------------------------------- | ----------------------------------------- | ---------------------------------------------------------------------------------- |
| `NotFoundException`                         | ✓ 404 ERR_2001                            | No change — service throws for unknown typeCode/code                               |
| `BusinessException`                         | ✓ ErrorCode-driven                        | No change — service wraps DataIntegrity + OptimisticLock into this                 |
| `DataIntegrityViolationException`           | ✗ falls to catch-all → 500                | New safety-net handler → 409 DUPLICATE_RESOURCE                                    |
| `OptimisticLockingFailureException`         | ✗ falls to catch-all → 500                | New dedicated handler → 409 OPTIMISTIC_LOCK_CONFLICT, `retryable=true`             |
| `TransactionSystemException`                | ✗ falls to catch-all → 500 logged at INFO | New dedicated handler → 500 DATABASE_ERROR, log at **ERROR** with full stack trace |
| All Spring MVC exceptions (405/415/400/404) | ✓                                         | No change                                                                          |
| `Exception` catch-all                       | ✓ 500 ERR_5099                            | No change                                                                          |


**Add a new `// ── DB / persistence exceptions ──` section** between the existing `BusinessException` handler and the validation section:

```java
// ── DB / persistence exceptions ─────────────────────────────────────────────

/**
 * Safety net: DataIntegrityViolationException that escaped service-layer wrapping.
 * Service should catch this first and re-throw as BusinessException(DUPLICATE_RESOURCE).
 * This handler prevents a missed catch from returning a raw 500 for a client error.
 */
@ExceptionHandler(DataIntegrityViolationException.class)
public ResponseEntity<ApiError> handleDataIntegrity(
        DataIntegrityViolationException ex, HttpServletRequest request) {
    log.warn("Data integrity violation [ERR_1002] path={} cause={}",
            request.getRequestURI(), ex.getMostSpecificCause().getMessage());
    return buildResponse(ErrorCode.DUPLICATE_RESOURCE,
            "A record with the same key already exists.", request, null, null);
}

/**
 * Safety net: OptimisticLockingFailureException that escaped service-layer wrapping.
 * retryable=true — the client should retry the request.
 * Spring Data wraps Hibernate's StaleObjectStateException as ObjectOptimisticLockingFailureException
 * (subclass of OptimisticLockingFailureException) — this handler catches both.
 */
@ExceptionHandler(OptimisticLockingFailureException.class)
public ResponseEntity<ApiError> handleOptimisticLock(
        OptimisticLockingFailureException ex, HttpServletRequest request) {
    log.warn("Optimistic lock conflict [ERR_1004] path={}", request.getRequestURI());
    return buildResponse(ErrorCode.OPTIMISTIC_LOCK_CONFLICT,
            "Concurrent update detected. Please retry.", request, null, true);
}

/**
 * Transaction commit/rollback failure — infrastructure error.
 * Logged at ERROR with full stack trace (unlike 4xx handlers logged at WARN).
 * TransactionSystemException is NOT caught in the service — it propagates here directly.
 */
@ExceptionHandler(TransactionSystemException.class)
public ResponseEntity<ApiError> handleTransactionSystem(
        TransactionSystemException ex, HttpServletRequest request) {
    log.error("Transaction system error path={}", request.getRequestURI(), ex);
    return buildResponse(ErrorCode.DATABASE_ERROR,
            "A database error occurred. Please try again later.", request, null, null);
}
```

**New imports for GlobalExceptionHandler:**

```java
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.transaction.TransactionSystemException;
```

**Test before moving on:** App starts cleanly — service, handler, and ErrorCode all compile, no wiring errors

---

## Step 6 — Update ReferenceController

**What changes:** Add 5 new endpoint methods; update Javadoc from Phase 2 → Phase 3

```java
// Endpoint 1 — NEW
GET /api/v1/reference/types
@GetMapping("/types")
ResponseEntity<List<ReferenceTypeDto>> listTypes()
→ 200 list of all active types

// Endpoint 2 — EXISTS (no code change; richer response via DTO)
GET /api/v1/reference/{typeCode}
@GetMapping("/{typeCode}")
ResponseEntity<List<ReferenceValueDto>> getByType(@PathVariable String typeCode)
→ 200 / 404

// Endpoint 3 — NEW
GET /api/v1/reference/{typeCode}/{code}
@GetMapping("/{typeCode}/{code}")
ResponseEntity<ReferenceValueDto> getByTypeAndCode(
    @PathVariable String typeCode, @PathVariable String code)
→ 200 / 404

// Endpoint 4 — NEW
GET /api/v1/reference/ncpdp/{typeCode}
@GetMapping("/ncpdp/{typeCode}")
ResponseEntity<List<ReferenceValueDto>> getBySystem(@PathVariable String typeCode)
→ 200 / 404  (system='NCPDP' is hardcoded; can be made a path variable later)

// Endpoint 5 — EXISTS (no code change; richer request/response via DTOs)
POST /api/v1/reference
@PostMapping
ResponseEntity<ReferenceValueDto> create(@RequestBody @Valid CreateReferenceRequest request)
→ 201 + Location header

// Endpoint 6 — NEW
PUT /api/v1/reference/{typeCode}/{code}
@PutMapping("/{typeCode}/{code}")
ResponseEntity<ReferenceValueDto> update(
    @PathVariable String typeCode, @PathVariable String code,
    @RequestBody @Valid UpdateReferenceRequest request)
→ 200 / 404

// Endpoint 7 — NEW
DELETE /api/v1/reference/{typeCode}/{code}
@DeleteMapping("/{typeCode}/{code}")
ResponseEntity<Void> deactivate(
    @PathVariable String typeCode, @PathVariable String code)
→ 204 / 404
```

**Path conflict check:**

- `/types` (literal) → always resolved before `/{typeCode}` (variable) ✓
- `/ncpdp/{typeCode}` (2 segments) vs `/{typeCode}` (1 segment) → no conflict ✓
- `/{typeCode}/{code}` (2 segments) vs `/{typeCode}` (1 segment) → no conflict ✓

**Test before moving on — all 7 Postman/curl scenarios:**

```
# 1. List all types
GET /api/v1/reference/types
→ 200, array of types including COUNTRY, NCPDP_REJECT_CODE etc.

# 2. Get values for internal type
GET /api/v1/reference/COUNTRY
→ 200, 5 rows with description, tooltip, metadata (ISO codes)

# 3. Resolve a single NCPDP code
GET /api/v1/reference/NCPDP_REJECT_CODE/07
→ 200, single value: name="M/I BIN Number", category="Bank/BIN", metadata with ncpdpFieldId

# 4. NCPDP-scoped lookup
GET /api/v1/reference/ncpdp/NCPDP_REJECT_CODE
→ 200, 10 reject codes

# 5. Create a new value
POST /api/v1/reference
Body: { "typeCode":"STATUS", "code":"ARCHIVED", "name":"Archived",
        "description":"Record archived and no longer active" }
→ 201, new value with DB-generated id, Location header

# 6. Update a value
PUT /api/v1/reference/STATUS/ARCHIVED
Body: { "tooltip":"This record has been archived." }
→ 200, updated value

# 7. Soft-delete a value
DELETE /api/v1/reference/STATUS/ARCHIVED
→ 204

# Error cases
GET  /api/v1/reference/INVALID_TYPE         → 404 ApiError ERR_2001
GET  /api/v1/reference/COUNTRY/ZZZ          → 404 ApiError ERR_2001
POST /api/v1/reference (duplicate ARCHIVED) → 409 ApiError DUPLICATE_RESOURCE
DELETE /api/v1/reference/STATUS/ARCHIVED    → 404 (already deactivated)
```

---

## Step 7 — Validate caching

**Test (observe logs):**

```
# First call — cache miss (hits DB)
GET /api/v1/reference/COUNTRY
→ DEBUG log: "getByType called typeCode=COUNTRY" visible

# Second call — cache hit (no DB call)
GET /api/v1/reference/COUNTRY
→ No debug log from service (Spring intercepted before method entry)

# Create evicts cache
POST /api/v1/reference  { "typeCode":"COUNTRY", ... }
→ Third GET /api/v1/reference/COUNTRY hits DB again (cache evicted by @CacheEvict)
```

**Actuator cache stats** (optional):

```
GET /actuator/metrics/cache.gets?tag=name:referenceValues&tag=result:hit
GET /actuator/metrics/cache.gets?tag=name:referenceValues&tag=result:miss
```

---

## Step 8 — Run in Docker

**What changes — `docker-compose.yml`:** Uncomment the `SPRING_DATASOURCE_`* env vars in the `reference-service` block (they are already present but commented out).

**Test:**

- `docker compose build reference-service && docker compose up -d reference-service`
- `docker logs reference-service` → Flyway: `Successfully applied 3 migrations` (first run)
- Hit all 7 endpoints against `localhost:8080`
- Check Grafana: request traces in Tempo, logs in Loki with `correlationId` and `traceId`

---

## Step 9 — Commit

```
git add -A
git commit -m "feat(phase3): PostgreSQL + Flyway + Caffeine — 7-endpoint DB-backed reference API"
```

