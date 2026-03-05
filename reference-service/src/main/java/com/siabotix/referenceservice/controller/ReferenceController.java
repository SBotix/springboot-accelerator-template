package com.siabotix.referenceservice.controller;

import com.siabotix.referenceservice.dto.CreateReferenceRequest;
import com.siabotix.referenceservice.dto.CreateReferenceTypeRequest;
import com.siabotix.referenceservice.dto.ReferenceTypeDto;
import com.siabotix.referenceservice.dto.ReferenceValueDto;
import com.siabotix.referenceservice.dto.UpdateReferenceRequest;
import com.siabotix.referenceservice.dto.UpdateReferenceTypeRequest;
import com.siabotix.referenceservice.service.ReferenceService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * REST controller for reference data.
 *
 * <p>Endpoints (7 total):
 * <pre>
 *   GET    /api/v1/reference/types                      — list all active reference types
 *   GET    /api/v1/reference/system/{system}/{type}     — values by external system (e.g. NCPDP)
 *   GET    /api/v1/reference/{type}                     — list all active values for a type
 *   GET    /api/v1/reference/{type}/{code}              — single value lookup
 *   POST   /api/v1/reference                            — create a new reference value
 *   PUT    /api/v1/reference/{type}/{code}              — update an existing value
 *   DELETE /api/v1/reference/{type}/{code}              — soft-deactivate a value
 * </pre>
 *
 * <p>Path conflict note: {@code /types} is a fixed literal segment and is registered
 * before {@code /{type}} (Spring MVC prefers literal matches), so
 * {@code GET /api/v1/reference/types} never routes to {@code getByType("types")}.
 * Similarly, {@code /system} is a fixed segment, preventing collision with
 * {@code GET /api/v1/reference/system}.
 *
 * <p>{@code @Validated} at class level enables {@code @Constraint} on path variables and
 * query params, triggering {@code ConstraintViolationException → 400} via
 * {@code GlobalExceptionHandler.handleConstraintViolation}.
 *
 * <p>Phase 4 TODO: annotate write operations with
 * {@code @AuditCapture(operation = "...")} when the audit library is integrated.
 */
@RestController
@RequestMapping("/api/v1/reference")
@RequiredArgsConstructor
@Validated
public class ReferenceController {

    private final ReferenceService referenceService;

    // ── Read endpoints ────────────────────────────────────────────────────────

    /**
     * Lists all active reference types ordered by displayOrder, then code.
     *
     * @return list of active types; empty array if none exist
     */
    @GetMapping("/types")
    public ResponseEntity<List<ReferenceTypeDto>> listTypes() {
        return ResponseEntity.ok(
                referenceService.filterTypesByResource(referenceService.listTypes()));
    }

    /**
     * Creates a new reference type.
     *
     * @param request validated request body — {@code code} must be UPPER_SNAKE_CASE
     * @return created type with HTTP 201 and Location header pointing to GET /types
     */
    @PostMapping("/types")
    public ResponseEntity<ReferenceTypeDto> createType(
            @RequestBody @Valid CreateReferenceTypeRequest request) {
        // TODO (Phase 4): @AuditCapture(operation = "CREATE_REFERENCE_TYPE")
        ReferenceTypeDto created = referenceService.createType(request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .build().toUri();
        return ResponseEntity.created(location).body(created);
    }

    /**
     * Updates mutable fields of an existing reference type (partial update — null fields are ignored).
     *
     * @param code    the type code to update
     * @param request fields to update; only non-null values are applied
     * @return updated type; 404 if not found
     */
    @PutMapping("/types/{code}")
    public ResponseEntity<ReferenceTypeDto> updateType(
            @PathVariable String code,
            @RequestBody @Valid UpdateReferenceTypeRequest request) {
        // TODO (Phase 4): @AuditCapture(operation = "UPDATE_REFERENCE_TYPE")
        return ResponseEntity.ok(referenceService.updateType(code, request));
    }

    /**
     * Soft-deactivates a reference type (sets {@code active = false}).
     * Also invalidates all cached values for types in this type's domain since
     * {@code getByType} filters by {@code rt.active = true}.
     *
     * @param code the type code to deactivate; 404 if not found
     * @return HTTP 204 No Content
     */
    @DeleteMapping("/types/{code}")
    public ResponseEntity<Void> deactivateType(@PathVariable String code) {
        // TODO (Phase 4): @AuditCapture(operation = "DEACTIVATE_REFERENCE_TYPE")
        referenceService.deactivateType(code);
        return ResponseEntity.noContent().build();
    }

    // ── Bulk read endpoints ───────────────────────────────────────────────────
    //
    // activeOnly and date params are query params (not body) for three OWASP reasons:
    //   A01: @RequestParam(defaultValue="true") enforces safe default — body boolean defaults to false
    //   A03: Type conversion rejects bad dates/booleans before service runs
    //   A09: Filter params appear in OTel traces and access logs automatically

    /**
     * Returns a map of typeCode → values for an array of type codes.
     * Useful for Angular initialisation: send all required dropdown keys in one call.
     *
     * @param typeCodes  1–50 type codes in the request body (e.g. ["COUNTRY","STATUS"])
     * @param activeOnly true (default) = active + date-window; false = all (admin)
     * @return map keyed by typeCode; codes with no results appear with an empty list
     */
    @PostMapping("/bulk/codes")
    public ResponseEntity<Map<String, List<ReferenceValueDto>>> getByCodes(
            @RequestBody List<String> typeCodes,
            @RequestParam(defaultValue = "true") boolean activeOnly) {
        return ResponseEntity.ok(
                referenceService.filterGroupedByResource(
                        referenceService.getByCodes(typeCodes, activeOnly)));
    }

    /**
     * Returns a map of typeCode → values for all types belonging to the given domains.
     *
     * @param domains    1–50 domain values in the request body (e.g. ["NCPDP","GEOGRAPHY"])
     * @param activeOnly true (default) = active + date-window; false = all (admin)
     * @return map keyed by typeCode covering every type in the requested domains
     */
    @PostMapping("/bulk/domains")
    public ResponseEntity<Map<String, List<ReferenceValueDto>>> getByDomains(
            @RequestBody List<String> domains,
            @RequestParam(defaultValue = "true") boolean activeOnly) {
        return ResponseEntity.ok(
                referenceService.filterGroupedByResource(
                        referenceService.getByDomains(domains, activeOnly)));
    }

    /**
     * Returns a map of typeCode → values for type codes, filtered to values whose
     * effective window overlaps the given date range [from, thru].
     *
     * <p>Use case: "which values were valid during Q1 2025?" — different from today's active values.
     *
     * @param typeCodes  1–50 type codes in the request body
     * @param from       inclusive range start (ISO-8601, e.g. 2025-01-01) — OWASP A03: type-checked by Spring
     * @param thru       inclusive range end (ISO-8601, e.g. 2025-12-31)
     * @param activeOnly true (default) = active values only; false = all statuses
     */
    @PostMapping("/bulk/codes/date-range")
    public ResponseEntity<Map<String, List<ReferenceValueDto>>> getByCodesAndDateRange(
            @RequestBody List<String> typeCodes,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate thru,
            @RequestParam(defaultValue = "true") boolean activeOnly) {
        return ResponseEntity.ok(
                referenceService.filterGroupedByResource(
                        referenceService.getByCodesAndDateRange(typeCodes, from, thru, activeOnly)));
    }

    /**
     * Returns a map of typeCode → values for domains, filtered to values whose
     * effective window overlaps the given date range [from, thru].
     *
     * @param domains    1–50 domain values in the request body
     * @param from       inclusive range start (ISO-8601)
     * @param thru       inclusive range end (ISO-8601)
     * @param activeOnly true (default) = active values only; false = all statuses
     */
    @PostMapping("/bulk/domains/date-range")
    public ResponseEntity<Map<String, List<ReferenceValueDto>>> getByDomainsAndDateRange(
            @RequestBody List<String> domains,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate thru,
            @RequestParam(defaultValue = "true") boolean activeOnly) {
        return ResponseEntity.ok(
                referenceService.filterGroupedByResource(
                        referenceService.getByDomainsAndDateRange(domains, from, thru, activeOnly)));
    }

    /**
     * Returns all active, in-window values for a type within a specific external system.
     * Used primarily for NCPDP lookups (e.g. system = NCPDP, type = NCPDP_TRANSACTION_TYPE).
     *
     * @param system the external system identifier (e.g. NCPDP)
     * @param type   the type code within that system
     * @return list of matching values; 404 if the system/type combination does not exist
     */
    @GetMapping("/system/{system}/{type}")
    public ResponseEntity<List<ReferenceValueDto>> getBySystem(
            @PathVariable String system,
            @PathVariable String type) {
        referenceService.checkTypeAllowed(type);
        return ResponseEntity.ok(
                referenceService.filterValuesByResource(
                        referenceService.getBySystem(system, type)));
    }

    /**
     * Returns all active, in-window values for a reference type.
     *
     * @param type the reference type code (e.g. COUNTRY, STATUS) — case-insensitive
     * @return list of active values; 404 if the type does not exist
     */
    @GetMapping("/{type}")
    public ResponseEntity<List<ReferenceValueDto>> getByType(@PathVariable String type) {
        referenceService.checkTypeAllowed(type);
        return ResponseEntity.ok(
                referenceService.filterValuesByResource(
                        referenceService.getByType(type)));
    }

    /**
     * Returns a single active, in-window reference value by type and code.
     *
     * @param type the reference type code
     * @param code the value code within that type
     * @return the matching reference value; 404 if not found or outside date window
     */
    @GetMapping("/{type}/{code}")
    public ResponseEntity<ReferenceValueDto> getByTypeAndCode(
            @PathVariable String type,
            @PathVariable String code) {
        referenceService.checkTypeAllowed(type);
        return ResponseEntity.ok(referenceService.getByTypeAndCode(type, code));
    }

    // ── Write endpoints ───────────────────────────────────────────────────────

    /**
     * Creates a new reference value.
     *
     * @param request validated request body
     * @return created value with HTTP 201 and Location header pointing to the value
     */
    @PostMapping
    public ResponseEntity<ReferenceValueDto> create(@RequestBody @Valid CreateReferenceRequest request) {
        // TODO (Phase 4): @AuditCapture(operation = "CREATE_REFERENCE")
        ReferenceValueDto created = referenceService.create(request);

        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{type}/{code}")
                .buildAndExpand(created.typeCode(), created.code())
                .toUri();

        return ResponseEntity.created(location).body(created);
    }

    /**
     * Updates mutable fields of an existing reference value (partial update — null fields are ignored).
     *
     * @param type    the reference type code
     * @param code    the value code within that type
     * @param request fields to update; only non-null values are applied
     * @return updated value with HTTP 200; 404 if the value does not exist
     */
    @PutMapping("/{type}/{code}")
    public ResponseEntity<ReferenceValueDto> update(
            @PathVariable String type,
            @PathVariable String code,
            @RequestBody @Valid UpdateReferenceRequest request) {
        // TODO (Phase 4): @AuditCapture(operation = "UPDATE_REFERENCE")
        return ResponseEntity.ok(referenceService.update(type, code, request));
    }

    /**
     * Soft-deactivates a reference value (sets {@code active = false}).
     * Idempotent — calling on an already-inactive value returns 204 without error.
     *
     * @param type the reference type code
     * @param code the value code within that type
     * @return HTTP 204 No Content on success; 404 if the value does not exist
     */
    @DeleteMapping("/{type}/{code}")
    public ResponseEntity<Void> deactivate(
            @PathVariable String type,
            @PathVariable String code) {
        // TODO (Phase 4): @AuditCapture(operation = "DEACTIVATE_REFERENCE")
        referenceService.deactivate(type, code);
        return ResponseEntity.noContent().build();
    }
}
