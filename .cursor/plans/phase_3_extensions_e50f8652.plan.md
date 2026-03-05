---
name: Phase 3 Extensions
overview: "Extend Phase 3 with: a `domain` column on `reference_type`, full reference_type CRUD endpoints, 4 bulk-read endpoints (by codes / by domains, each with an active-only and date-range variant), and an explanation of why JPQL `@Query` is used instead of Spring Data derived methods."
todos:
  - id: stepA-v4-migration
    content: "Step A: Create V4__add_domain_to_reference_type.sql, rebuild Docker, verify domain column in pgAdmin"
    status: completed
  - id: stepB-entity-dto
    content: "Step B: Add domain field to ReferenceType entity + ReferenceTypeDto record"
    status: completed
  - id: stepC-new-dtos
    content: "Step C: Create CreateReferenceTypeRequest and UpdateReferenceTypeRequest with OWASP A03 validation"
    status: completed
  - id: stepD-repos
    content: "Step D: Add 6 bulk JPQL methods to ReferenceValueRepository (active/all by codes, active/all by domains, date-range by codes, date-range by domains)"
    status: completed
  - id: stepE-service
    content: "Step E: Add 7 new service methods (createType, updateType, deactivateType, getByCodes, getByDomains, getByCodesAndDateRange, getByDomainsAndDateRange)"
    status: completed
  - id: stepF-controller
    content: "Step F: Add 7 new controller endpoints (POST/PUT/DELETE /types + 4 bulk endpoints), test all 14 endpoints"
    status: completed
  - id: stepG-docker-commit
    content: "Step G: Rebuild Docker, run full 14-endpoint integration test, commit all changes"
    status: in_progress
isProject: false
---

# Phase 3 — Extension Plan (Requirements 1–8)

## 7. Why JPQL `@Query` instead of Spring Data derived methods

This is answered first because it applies to every new repository method below.

Spring Data derived query names work well for simple lookups, but fail for this schema for four compounding reasons:

- **Nullable OR conditions on date windows**: `(effectiveFrom IS NULL OR effectiveFrom <= CURRENT_DATE)` cannot be expressed as a derived method name. The closest approximation would require two separate calls merged in Java — inefficient and error-prone.
- `**JOIN FETCH` is not supported in derived queries**: Without `JOIN FETCH rv.type`, every call to `rv.getType().getCode()` inside the service fires a separate `SELECT` to the DB — the classic N+1 problem. For a list of 30 values, that is 31 queries instead of 1.
- `**CURRENT_DATE` as a DB-side expression**: Derived queries require a `LocalDate` parameter to be passed from Java. Using `CURRENT_DATE` directly in JPQL keeps the date comparison in the DB layer, avoids time-zone edge cases, and is one fewer parameter to thread through the call stack.
- **Readability at complexity scale**: A derived method combining `IN :typeCodes`, `active = true`, `type.active = true`, two nullable OR date conditions, and `ORDER BY type.displayOrder, displayOrder, code` would be a 140+ character method name that is impossible to review or maintain. An `@Query` with labelled `@Param` bindings is far safer.

**Bottom line**: use `@Query` JPQL for any query with joins, nullable OR filters, `IN` clauses, or `CURRENT_DATE`. Use derived methods only for simple single-field exact lookups (`findByCode`, `existsByCode`).

---

## Summary of All Changes

### 1 — V4 Flyway migration (`domain` column)

New file: `V4__add_domain_to_reference_type.sql`

```sql
ALTER TABLE reference_type
    ADD COLUMN domain VARCHAR(100);

COMMENT ON COLUMN reference_type.domain
    IS 'Business domain grouping (e.g. HEALTHCARE, GEOGRAPHY, PATIENT, NCPDP)';

CREATE INDEX idx_reference_type_domain
    ON reference_type(domain)
    WHERE domain IS NOT NULL;

-- Back-fill seed data
UPDATE reference_type SET domain = 'GEOGRAPHY'  WHERE code = 'COUNTRY';
UPDATE reference_type SET domain = 'GENERAL'    WHERE code IN ('STATUS','GENDER');
UPDATE reference_type SET domain = 'NCPDP'      WHERE external_system = 'NCPDP';
```

`ReferenceType` entity gains one new field: `@Column(length = 100) private String domain;`

---

### 2 — New request DTOs


| File                              | Purpose                            |
| --------------------------------- | ---------------------------------- |
| `CreateReferenceTypeRequest.java` | POST /api/v1/reference/types       |
| `UpdateReferenceTypeRequest.java` | PUT /api/v1/reference/types/{code} |


`**CreateReferenceTypeRequest**` — required: `code`, `name`; optional: `description`, `tooltip`, `domain`, `externalSystem`, `externalVersion`, `displayOrder`

OWASP A03: `@Pattern(regexp = "[A-Z][A-Z0-9_]*")` on `code`, `@Size` on all strings.

`**UpdateReferenceTypeRequest**` — all fields optional (partial update), same size/pattern constraints. Immutable fields (`code`, `createdAt`, `createdBy`) are not in this class.

Bulk endpoints use `@RequestBody List<String>` directly — no wrapper class needed.

---

### 3 — Reference type CRUD endpoints (3 new)

```
POST   /api/v1/reference/types           → createType(CreateReferenceTypeRequest)
PUT    /api/v1/reference/types/{code}    → updateType(code, UpdateReferenceTypeRequest)
DELETE /api/v1/reference/types/{code}    → deactivateType(code)
```

These join the existing `GET /types` (no routing conflict — same path, different methods).

**Service methods added to `ReferenceService`:**

- `createType(request)`: check duplicate code, save, evict caches, return `ReferenceTypeDto`
- `updateType(code, request)`: find type, apply non-null fields, save, evict caches, return `ReferenceTypeDto`
- `deactivateType(code)`: find type, set `active=false`, save — idempotent

**Cache eviction**: all three methods evict `referenceTypes` (full list) and `referenceValues` (values are filtered by `rt.active = true`).

---

### 4 & 5 — Bulk read endpoints (by codes / by domains)

```
POST /api/v1/reference/bulk/codes    ?activeOnly=true   body: ["COUNTRY","STATUS"]
POST /api/v1/reference/bulk/domains  ?activeOnly=true   body: ["HEALTHCARE","NCPDP"]
```

**Response**: `Map<String, List<ReferenceValueDto>>` keyed by `typeCode` — easy for Angular to use as a direct lookup map.

`activeOnly=true` (default): applies `active=true` + current date-window filter.
`activeOnly=false`: returns all values (including inactive and out-of-window) for admin use.

**New repository methods (JPQL, with `JOIN FETCH`):**

```java
// active only, by codes
List<ReferenceValue> findActiveByTypeCodeIn(@Param("typeCodes") List<String> typeCodes);

// all (no active filter), by codes
List<ReferenceValue> findAllByTypeCodeIn(@Param("typeCodes") List<String> typeCodes);

// active only, by domain
List<ReferenceValue> findActiveByDomainIn(@Param("domains") List<String> domains);

// all (no active filter), by domain
List<ReferenceValue> findAllByDomainIn(@Param("domains") List<String> domains);
```

Service groups the flat list with `Collectors.groupingBy(rv -> rv.getType().getCode())`.

---

### 6 — Date-range bulk endpoints (2 new)

```
POST /api/v1/reference/bulk/codes/date-range
     ?from=2025-01-01&thru=2025-12-31&activeOnly=true
     body: ["COUNTRY","STATUS"]

POST /api/v1/reference/bulk/domains/date-range
     ?from=2025-01-01&thru=2025-12-31&activeOnly=true
     body: ["HEALTHCARE"]
```

Date-range filter meaning: returns values where their effective window **overlaps** the requested range:
`(effectiveFrom IS NULL OR effectiveFrom <= :thru) AND (effectiveTo IS NULL OR effectiveTo >= :from)`

This lets the caller ask "which values were/will be valid during Q1 2025?" rather than just "what is valid today?".

**Validation in service**: `from` must be ≤ `thru`; missing either param → 400.

**New repository methods:**

```java
List<ReferenceValue> findByTypeCodeInAndDateRange(
    @Param("typeCodes") List<String> typeCodes,
    @Param("from") LocalDate from,
    @Param("thru") LocalDate thru,
    @Param("active") boolean activeOnly);   // true = active only, false = all

List<ReferenceValue> findByDomainInAndDateRange(
    @Param("domains") List<String> domains,
    @Param("from") LocalDate from,
    @Param("thru") LocalDate thru,
    @Param("active") boolean activeOnly);
```

Note: `active = :active` in JPQL when `activeOnly=false` returns only inactive rows — so the query uses `AND (:active = false OR rv.active = true)` to behave as "if activeOnly then filter, else skip filter".

---

## Complete Endpoint Table (after extensions)


| #   | Method | Path                                        | Purpose                              |
| --- | ------ | ------------------------------------------- | ------------------------------------ |
| 1   | GET    | `/api/v1/reference/types`                   | List all active types                |
| 2   | POST   | `/api/v1/reference/types`                   | **NEW** Create a reference type      |
| 3   | PUT    | `/api/v1/reference/types/{code}`            | **NEW** Update a reference type      |
| 4   | DELETE | `/api/v1/reference/types/{code}`            | **NEW** Deactivate a reference type  |
| 5   | GET    | `/api/v1/reference/system/{system}/{type}`  | NCPDP / external system lookup       |
| 6   | GET    | `/api/v1/reference/{type}`                  | Active values for a type             |
| 7   | GET    | `/api/v1/reference/{type}/{code}`           | Single value lookup                  |
| 8   | POST   | `/api/v1/reference`                         | Create a reference value             |
| 9   | PUT    | `/api/v1/reference/{type}/{code}`           | Update a reference value             |
| 10  | DELETE | `/api/v1/reference/{type}/{code}`           | Deactivate a reference value         |
| 11  | POST   | `/api/v1/reference/bulk/codes`              | **NEW** Bulk by type codes           |
| 12  | POST   | `/api/v1/reference/bulk/domains`            | **NEW** Bulk by domains              |
| 13  | POST   | `/api/v1/reference/bulk/codes/date-range`   | **NEW** Bulk by codes + date range   |
| 14  | POST   | `/api/v1/reference/bulk/domains/date-range` | **NEW** Bulk by domains + date range |


---

## Files to Create / Modify

**New Flyway migration:**

- `V4__add_domain_to_reference_type.sql`

**Entity (modify):**

- `ReferenceType.java` — add `domain` field

**DTOs — new files:**

- `CreateReferenceTypeRequest.java`
- `UpdateReferenceTypeRequest.java`

**DTOs — modify:**

- `ReferenceTypeDto.java` — add `domain` field

**Repositories (modify):**

- `ReferenceValueRepository.java` — add 6 new bulk JPQL methods
- `ReferenceTypeRepository.java` — add `findByDomain`, `existsByDomain` if needed

**Service (modify):**

- `ReferenceService.java` — add `createType`, `updateType`, `deactivateType`, `getByCodes`, `getByDomains`, `getByCodesAndDateRange`, `getByDomainsAndDateRange`

**Controller (modify):**

- `ReferenceController.java` — add 7 new endpoint methods (3 type CRUD + 4 bulk)

---

## Why `activeOnly` and date params are query parameters, not request body fields

Four OWASP-grounded reasons justify this design:

**OWASP A01 — Broken Access Control (Secure Default)**
`@RequestParam(defaultValue = "true")` enforces the safe default at the HTTP binding layer. If this were a JSON body field `boolean activeOnly`, Java's zero-value for `boolean` is `false` — any caller who omits the field silently receives all data including inactive/expired records. The query param approach makes the secure default impossible to accidentally bypass.

**OWASP A03 — Injection / Input Validation (Type Conversion as a Gate)**
Query params bound with `@RequestParam LocalDate from` + `@DateTimeFormat(iso = ISO.DATE)` are type-converted by Spring's `ConversionService` before the method body runs. Malformed input (e.g. `from=2025-13-99` or `from=;DROP TABLE`) is rejected as `MethodArgumentTypeMismatchException → 400` before Jackson or any service code sees it. Body fields parsed by Jackson are more lenient and produce different exception types that may leak internal detail.

**OWASP A09 — Security Logging and Monitoring Failures (Audit Visibility)**
Query parameters are captured automatically in OTel HTTP span attributes, Grafana traces, and access logs without extra config. `POST /bulk/codes?activeOnly=false` is immediately visible in Loki as a privileged read (requesting inactive data). Body contents are NOT in standard access logs — capturing them requires explicit body-logging middleware, which then risks logging sensitive payloads.

**Separation of Concerns (API Design Principle)**
The request body is the "resource selector" — a potentially large list of strings (the *what*). Query parameters are "filter modifiers" — small scalar values describing *how* to return the resource. This separation allows the same `List<String>` body to be reused across `/bulk/codes` and `/bulk/codes/date-range` with different filter params, without coupling the list structure to the filter model.

---

## Step-by-Step Implementation

---

### Step A — V4 Flyway migration (`domain` column)

**File to create:** `reference-service/src/main/resources/db/migration/V4__add_domain_to_reference_type.sql`

```sql
-- Add domain column for grouping reference types by business area
ALTER TABLE reference_type
    ADD COLUMN domain VARCHAR(100);

COMMENT ON COLUMN reference_type.domain
    IS 'Business domain grouping (e.g. HEALTHCARE, GEOGRAPHY, PATIENT, NCPDP). '
       'Used by the bulk /by-domains endpoint to load all types for a domain in one call.';

-- Partial index — only indexes rows where domain is set (sparse, low overhead)
CREATE INDEX idx_reference_type_domain
    ON reference_type(domain)
    WHERE domain IS NOT NULL;

-- Back-fill existing seed data
UPDATE reference_type SET domain = 'GEOGRAPHY' WHERE code = 'COUNTRY';
UPDATE reference_type SET domain = 'GENERAL'   WHERE code IN ('STATUS', 'GENDER');
UPDATE reference_type SET domain = 'NCPDP'     WHERE external_system = 'NCPDP';
```

**Test before moving on:**

- Rebuild Docker: `docker compose build reference-service && docker compose up -d reference-service`
- Check logs: `docker logs reference-service 2>&1 | grep -i flyway` → `Successfully applied 4 migrations`
- pgAdmin: `SELECT code, domain FROM reference_type ORDER BY code;` — all 6 rows have a domain value

---

### Step B — Entity + DTO update

`**ReferenceType.java`** — add one field after `externalVersion`:

```java
/** Business domain grouping (e.g. HEALTHCARE, GEOGRAPHY, NCPDP). Null until set. */
@Column(length = 100)
private String domain;
```

`**ReferenceTypeDto.java**` — add `domain` to the record:

```java
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ReferenceTypeDto(
        Long id,
        String code,
        String name,
        String description,
        String tooltip,
        String domain,           // ← add this
        String externalSystem,
        String externalVersion,
        int displayOrder,
        boolean active
) {}
```

Also update `ReferenceService.toTypeDto()` to include `.domain(rt.getDomain())`.

**Test before moving on:**

- Restart app (`bootRun` or `docker compose up -d reference-service`)
- `GET /api/v1/reference/types` → each type now includes `"domain":"GEOGRAPHY"` etc.
- No Hibernate validation errors in startup log

---

### Step C — New request DTOs

**File to create:** `CreateReferenceTypeRequest.java`

```java
@Data
public class CreateReferenceTypeRequest {

    @NotBlank(message = "code is required")
    @Size(max = 50, message = "code must not exceed 50 characters")
    @Pattern(regexp = "[A-Z][A-Z0-9_]*", message = "code must be UPPER_SNAKE_CASE (e.g. COUNTRY)")
    private String code;

    @NotBlank(message = "name is required")
    @Size(max = 255, message = "name must not exceed 255 characters")
    private String name;

    @Size(max = 2000, message = "description must not exceed 2000 characters")
    private String description;

    @Size(max = 500, message = "tooltip must not exceed 500 characters")
    private String tooltip;

    @Size(max = 100, message = "domain must not exceed 100 characters")
    private String domain;

    @Size(max = 50, message = "externalSystem must not exceed 50 characters")
    private String externalSystem;

    @Size(max = 20, message = "externalVersion must not exceed 20 characters")
    private String externalVersion;

    private Integer displayOrder;
}
```

**File to create:** `UpdateReferenceTypeRequest.java`

```java
@Data
public class UpdateReferenceTypeRequest {
    // All fields optional — null means "keep existing value" (partial update)
    // Immutable fields (code, createdAt, createdBy) are intentionally absent — OWASP A01

    @Size(max = 255) private String name;
    @Size(max = 2000) private String description;
    @Size(max = 500)  private String tooltip;
    @Size(max = 100)  private String domain;
    @Size(max = 20)   private String externalVersion;
    private Integer   displayOrder;
    private Boolean   active;
}
```

**Test before moving on:** `./gradlew compileJava` passes cleanly.

---

### Step D — Repository bulk JPQL methods

`**ReferenceValueRepository.java`** — add 6 new methods. All use `JOIN FETCH rv.type` to prevent N+1 queries. See the JPQL section at the top of this plan for why derived methods cannot be used here.

```java
// ── Bulk by type codes ────────────────────────────────────────────────────────

@Query("""
    SELECT rv FROM ReferenceValue rv JOIN FETCH rv.type rt
    WHERE rt.code IN :typeCodes
      AND rv.active = true AND rt.active = true
      AND (rv.effectiveFrom IS NULL OR rv.effectiveFrom <= CURRENT_DATE)
      AND (rv.effectiveTo   IS NULL OR rv.effectiveTo   >= CURRENT_DATE)
    ORDER BY rt.displayOrder ASC, rv.displayOrder ASC, rv.code ASC
    """)
List<ReferenceValue> findActiveByTypeCodeIn(@Param("typeCodes") List<String> typeCodes);

@Query("""
    SELECT rv FROM ReferenceValue rv JOIN FETCH rv.type rt
    WHERE rt.code IN :typeCodes AND rt.active = true
    ORDER BY rt.displayOrder ASC, rv.displayOrder ASC, rv.code ASC
    """)
List<ReferenceValue> findAllByTypeCodeIn(@Param("typeCodes") List<String> typeCodes);

// ── Bulk by domain ────────────────────────────────────────────────────────────

@Query("""
    SELECT rv FROM ReferenceValue rv JOIN FETCH rv.type rt
    WHERE rt.domain IN :domains
      AND rv.active = true AND rt.active = true
      AND (rv.effectiveFrom IS NULL OR rv.effectiveFrom <= CURRENT_DATE)
      AND (rv.effectiveTo   IS NULL OR rv.effectiveTo   >= CURRENT_DATE)
    ORDER BY rt.displayOrder ASC, rv.displayOrder ASC, rv.code ASC
    """)
List<ReferenceValue> findActiveByDomainIn(@Param("domains") List<String> domains);

@Query("""
    SELECT rv FROM ReferenceValue rv JOIN FETCH rv.type rt
    WHERE rt.domain IN :domains AND rt.active = true
    ORDER BY rt.displayOrder ASC, rv.displayOrder ASC, rv.code ASC
    """)
List<ReferenceValue> findAllByDomainIn(@Param("domains") List<String> domains);

// ── Bulk by type codes + date range ──────────────────────────────────────────

/**
 * Returns values whose effective window overlaps [:from, :thru].
 * Overlap condition: effectiveFrom <= thru AND effectiveTo >= from (nulls treated as open-ended).
 * The (:activeOnly = false OR rv.active = true) trick implements an optional active filter
 * in a single JPQL query — avoids duplicating the query for each activeOnly variant.
 */
@Query("""
    SELECT rv FROM ReferenceValue rv JOIN FETCH rv.type rt
    WHERE rt.code IN :typeCodes AND rt.active = true
      AND (rv.effectiveFrom IS NULL OR rv.effectiveFrom <= :thru)
      AND (rv.effectiveTo   IS NULL OR rv.effectiveTo   >= :from)
      AND (:activeOnly = false OR rv.active = true)
    ORDER BY rt.displayOrder ASC, rv.displayOrder ASC, rv.code ASC
    """)
List<ReferenceValue> findByTypeCodeInAndDateRange(
        @Param("typeCodes")   List<String> typeCodes,
        @Param("from")        LocalDate    from,
        @Param("thru")        LocalDate    thru,
        @Param("activeOnly")  boolean      activeOnly);

// ── Bulk by domain + date range ───────────────────────────────────────────────

@Query("""
    SELECT rv FROM ReferenceValue rv JOIN FETCH rv.type rt
    WHERE rt.domain IN :domains AND rt.active = true
      AND (rv.effectiveFrom IS NULL OR rv.effectiveFrom <= :thru)
      AND (rv.effectiveTo   IS NULL OR rv.effectiveTo   >= :from)
      AND (:activeOnly = false OR rv.active = true)
    ORDER BY rt.displayOrder ASC, rv.displayOrder ASC, rv.code ASC
    """)
List<ReferenceValue> findByDomainInAndDateRange(
        @Param("domains")    List<String> domains,
        @Param("from")       LocalDate    from,
        @Param("thru")       LocalDate    thru,
        @Param("activeOnly") boolean      activeOnly);
```

`**ReferenceTypeRepository.java**` — no new methods needed. Bulk domain queries go via `ReferenceValueRepository` which already joins to the type.

**Test before moving on:**

- Restart app — Spring Data validates all JPQL at startup
- No `QueryException` or `HibernateException` in logs

---

### Step E — Service methods (7 new)

Add to `ReferenceService.java`. All 3 type-write methods evict `referenceTypes` AND `referenceValues` (values are filtered by `rt.active = true` so deactivating a type must bust the value cache).

```java
// ── Reference Type CRUD ───────────────────────────────────────────────────────

@Transactional
@Caching(evict = {
    @CacheEvict(value = "referenceTypes",  allEntries = true),
    @CacheEvict(value = "referenceValues", allEntries = true)
})
public ReferenceTypeDto createType(CreateReferenceTypeRequest request) {
    if (referenceTypeRepository.existsByCode(request.getCode())) {
        throw new BusinessException(ErrorCode.DUPLICATE_RESOURCE,
                "Reference type '" + request.getCode() + "' already exists");
    }
    ReferenceType entity = new ReferenceType();
    entity.setCode(request.getCode());
    entity.setName(request.getName());
    entity.setDescription(request.getDescription());
    entity.setTooltip(request.getTooltip());
    entity.setDomain(request.getDomain());
    entity.setExternalSystem(request.getExternalSystem());
    entity.setExternalVersion(request.getExternalVersion());
    entity.setDisplayOrder(request.getDisplayOrder() != null ? request.getDisplayOrder() : 0);
    entity.setCreatedBy("system");
    ReferenceType saved = referenceTypeRepository.save(entity);
    log.info("CREATE reference type code={}", request.getCode());
    return toTypeDto(saved);
}

@Transactional
@Caching(evict = {
    @CacheEvict(value = "referenceTypes",  allEntries = true),
    @CacheEvict(value = "referenceValues", allEntries = true)
})
public ReferenceTypeDto updateType(String code, UpdateReferenceTypeRequest request) {
    ReferenceType entity = referenceTypeRepository.findByCode(code)
            .orElseThrow(() -> NotFoundException.forEntity("ReferenceType", code));
    if (request.getName()           != null) entity.setName(request.getName());
    if (request.getDescription()    != null) entity.setDescription(request.getDescription());
    if (request.getTooltip()        != null) entity.setTooltip(request.getTooltip());
    if (request.getDomain()         != null) entity.setDomain(request.getDomain());
    if (request.getExternalVersion()!= null) entity.setExternalVersion(request.getExternalVersion());
    if (request.getDisplayOrder()   != null) entity.setDisplayOrder(request.getDisplayOrder());
    if (request.getActive()         != null) entity.setActive(request.getActive());
    entity.setUpdatedBy("system");
    ReferenceType saved = referenceTypeRepository.save(entity);
    log.info("UPDATE reference type code={}", code);
    return toTypeDto(saved);
}

@Transactional
@Caching(evict = {
    @CacheEvict(value = "referenceTypes",  allEntries = true),
    @CacheEvict(value = "referenceValues", allEntries = true),
    @CacheEvict(value = "referenceValue",  allEntries = true)
})
public void deactivateType(String code) {
    ReferenceType entity = referenceTypeRepository.findByCode(code)
            .orElseThrow(() -> NotFoundException.forEntity("ReferenceType", code));
    entity.setActive(false);
    entity.setUpdatedBy("system");
    referenceTypeRepository.save(entity);
    log.info("DEACTIVATE reference type code={}", code);
}

// ── Bulk read methods ─────────────────────────────────────────────────────────

@Cacheable(value = "bulkByCodes", key = "#typeCodes.toString() + ':' + #activeOnly")
public Map<String, List<ReferenceValueDto>> getByCodes(List<String> typeCodes, boolean activeOnly) {
    validateBulkInput(typeCodes, "typeCodes");
    List<ReferenceValue> rows = activeOnly
            ? referenceValueRepository.findActiveByTypeCodeIn(typeCodes)
            : referenceValueRepository.findAllByTypeCodeIn(typeCodes);
    return groupByTypeCode(rows);
}

@Cacheable(value = "bulkByDomains", key = "#domains.toString() + ':' + #activeOnly")
public Map<String, List<ReferenceValueDto>> getByDomains(List<String> domains, boolean activeOnly) {
    validateBulkInput(domains, "domains");
    List<ReferenceValue> rows = activeOnly
            ? referenceValueRepository.findActiveByDomainIn(domains)
            : referenceValueRepository.findAllByDomainIn(domains);
    return groupByTypeCode(rows);
}

public Map<String, List<ReferenceValueDto>> getByCodesAndDateRange(
        List<String> typeCodes, LocalDate from, LocalDate thru, boolean activeOnly) {
    validateBulkInput(typeCodes, "typeCodes");
    validateDateRange(from, thru);
    return groupByTypeCode(
            referenceValueRepository.findByTypeCodeInAndDateRange(typeCodes, from, thru, activeOnly));
}

public Map<String, List<ReferenceValueDto>> getByDomainsAndDateRange(
        List<String> domains, LocalDate from, LocalDate thru, boolean activeOnly) {
    validateBulkInput(domains, "domains");
    validateDateRange(from, thru);
    return groupByTypeCode(
            referenceValueRepository.findByDomainInAndDateRange(domains, from, thru, activeOnly));
}

// ── Private helpers ───────────────────────────────────────────────────────────

private Map<String, List<ReferenceValueDto>> groupByTypeCode(List<ReferenceValue> rows) {
    return rows.stream()
            .collect(Collectors.groupingBy(
                    rv -> rv.getType().getCode(),
                    LinkedHashMap::new,           // preserve insertion order
                    Collectors.mapping(this::toDto, Collectors.toList())));
}

private void validateBulkInput(List<String> items, String fieldName) {
    if (items == null || items.isEmpty()) {
        throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                fieldName + " must contain at least one value");
    }
    if (items.size() > 50) {  // OWASP A03: prevent unbounded IN-clause that could stress the DB
        throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                fieldName + " must not contain more than 50 items per request");
    }
}

private void validateDateRange(LocalDate from, LocalDate thru) {
    if (from == null || thru == null) {
        throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                "Both 'from' and 'thru' date parameters are required for date-range endpoints");
    }
    if (from.isAfter(thru)) {
        throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                "'from' date must not be after 'thru' date");
    }
}
```

Also add `"bulkByCodes"` and `"bulkByDomains"` to the Caffeine cache spec (same TTL). Date-range methods are not cached — the date params make cache keys unbounded.

**Test before moving on:** `./gradlew compileJava` passes. App starts, no wiring errors.

---

### Step F — Controller endpoints (7 new)

Add to `ReferenceController.java`. Existing path `GET /types` is unchanged. New methods:

```java
// ── Reference Type CRUD ───────────────────────────────────────────────────────

@PostMapping("/types")
public ResponseEntity<ReferenceTypeDto> createType(
        @RequestBody @Valid CreateReferenceTypeRequest request) {
    ReferenceTypeDto created = referenceService.createType(request);
    URI location = ServletUriComponentsBuilder.fromCurrentRequest()
            .path("/{code}").buildAndExpand(created.code()).toUri();
    return ResponseEntity.created(location).body(created);
}

@PutMapping("/types/{code}")
public ResponseEntity<ReferenceTypeDto> updateType(
        @PathVariable String code,
        @RequestBody @Valid UpdateReferenceTypeRequest request) {
    return ResponseEntity.ok(referenceService.updateType(code, request));
}

@DeleteMapping("/types/{code}")
public ResponseEntity<Void> deactivateType(@PathVariable String code) {
    referenceService.deactivateType(code);
    return ResponseEntity.noContent().build();
}

// ── Bulk read endpoints ───────────────────────────────────────────────────────
//
// activeOnly and date params are query params (not body) for three OWASP reasons:
// 1. @RequestParam(defaultValue="true") enforces safe default — body boolean defaults to false (OWASP A01)
// 2. Type conversion rejects bad dates before Jackson/service runs (OWASP A03)
// 3. Filter params appear in OTel traces/access logs automatically (OWASP A09)

@PostMapping("/bulk/codes")
public ResponseEntity<Map<String, List<ReferenceValueDto>>> getByCodes(
        @RequestBody List<String> typeCodes,
        @RequestParam(defaultValue = "true") boolean activeOnly) {
    return ResponseEntity.ok(referenceService.getByCodes(typeCodes, activeOnly));
}

@PostMapping("/bulk/domains")
public ResponseEntity<Map<String, List<ReferenceValueDto>>> getByDomains(
        @RequestBody List<String> domains,
        @RequestParam(defaultValue = "true") boolean activeOnly) {
    return ResponseEntity.ok(referenceService.getByDomains(domains, activeOnly));
}

@PostMapping("/bulk/codes/date-range")
public ResponseEntity<Map<String, List<ReferenceValueDto>>> getByCodesAndDateRange(
        @RequestBody List<String> typeCodes,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate thru,
        @RequestParam(defaultValue = "true") boolean activeOnly) {
    return ResponseEntity.ok(referenceService.getByCodesAndDateRange(typeCodes, from, thru, activeOnly));
}

@PostMapping("/bulk/domains/date-range")
public ResponseEntity<Map<String, List<ReferenceValueDto>>> getByDomainsAndDateRange(
        @RequestBody List<String> domains,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate thru,
        @RequestParam(defaultValue = "true") boolean activeOnly) {
    return ResponseEntity.ok(referenceService.getByDomainsAndDateRange(domains, from, thru, activeOnly));
}
```

Add required imports: `Map`, `LinkedHashMap`, `Collectors`, `LocalDate`, `DateTimeFormat`.

**Test before moving on (all 14 endpoints):**

```bash
# Type CRUD
curl -s -X POST http://localhost:8080/api/v1/reference/types \
  -H "Content-Type: application/json" \
  -d '{"code":"PAYMENT_METHOD","name":"Payment Method","domain":"FINANCE"}'
# → 201 with Location header

curl -s -X PUT http://localhost:8080/api/v1/reference/types/PAYMENT_METHOD \
  -H "Content-Type: application/json" \
  -d '{"tooltip":"Select the payment method for this transaction."}'
# → 200 with updated tooltip

curl -s -X DELETE http://localhost:8080/api/v1/reference/types/PAYMENT_METHOD
# → 204

# Bulk by codes
curl -s -X POST "http://localhost:8080/api/v1/reference/bulk/codes?activeOnly=true" \
  -H "Content-Type: application/json" \
  -d '["COUNTRY","STATUS"]'
# → 200 map with COUNTRY and STATUS keys

# Bulk by domains
curl -s -X POST "http://localhost:8080/api/v1/reference/bulk/domains?activeOnly=true" \
  -H "Content-Type: application/json" \
  -d '["NCPDP"]'
# → 200 map with NCPDP_TRANSACTION_TYPE, NCPDP_REJECT_CODE, NCPDP_RESPONSE_STATUS keys

# Bulk by codes + date range
curl -s -X POST "http://localhost:8080/api/v1/reference/bulk/codes/date-range?from=2024-01-01&thru=2099-12-31&activeOnly=true" \
  -H "Content-Type: application/json" \
  -d '["COUNTRY","GENDER"]'
# → 200 map

# Bad input — activeOnly defaults to true, > 50 items → 400
curl -s -X POST "http://localhost:8080/api/v1/reference/bulk/codes" \
  -H "Content-Type: application/json" \
  -d '[]'
# → 400 ERR_3001

# Date range validation — from > thru → 400
curl -s -X POST "http://localhost:8080/api/v1/reference/bulk/codes/date-range?from=2025-12-01&thru=2025-01-01" \
  -H "Content-Type: application/json" \
  -d '["COUNTRY"]'
# → 400 ERR_3001
```

---

### Step G — Rebuild Docker + commit

```bash
./gradlew :reference-service:bootJar
cd docker-config
docker compose build reference-service
docker compose up -d reference-service
docker logs reference-service 2>&1 | grep -i flyway
# → "Successfully applied 4 migrations"

# Full smoke test — hit all 14 endpoints, check Grafana for traces
```

Then commit:

```bash
git add -A
git commit -m "feat(phase-3-ext): domain column, type CRUD endpoints, bulk read API

- V4 migration: domain column + index on reference_type; seed data back-filled
- ReferenceType entity + dto: domain field
- New DTOs: CreateReferenceTypeRequest, UpdateReferenceTypeRequest
- 3 new type CRUD endpoints: POST/PUT/DELETE /api/v1/reference/types/{code}
- 4 new bulk endpoints: by-codes, by-domains (active/date-range variants)
- OWASP controls: activeOnly safe default via @RequestParam, date validation guard, IN-clause size cap (50)"
```

