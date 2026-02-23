package com.siabotix.referenceservice.controller;

import com.siabotix.referenceservice.dto.CreateReferenceRequest;
import com.siabotix.referenceservice.dto.ReferenceValueDto;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Phase 2 — REST controller for reference data.
 *
 * <p>Two endpoints:
 * <ul>
 *   <li>GET  /api/v1/reference/{type} — returns all active values for a reference type</li>
 *   <li>POST /api/v1/reference        — creates a new reference value</li>
 * </ul>
 *
 * <p>Phase 2: returns hardcoded stub data (no DB). {@code ReferenceService} is injected
 * but will be a stub until Phase 3 wires the DB.
 *
 * <p>{@code @Validated} at class level enables {@code @ConstraintViolation} on path
 * variables and query params (triggers {@code ConstraintViolationException} → 400).
 */
@RestController
@RequestMapping("/api/v1/reference")
@RequiredArgsConstructor
@Validated
public class ReferenceController {

    // TODO (Phase 3): inject ReferenceService
    // private final ReferenceService referenceService;

    /**
     * Returns all active reference values for the given type code.
     *
     * @param type reference type code (e.g. COUNTRY, STATUS)
     * @return list of matching reference values; 404 if type does not exist
     */
    @GetMapping("/{type}")
    public ResponseEntity<List<ReferenceValueDto>> getByType(@PathVariable String type) {
        // TODO (Phase 2): delegate to ReferenceService.getByType(type)
        // TODO (Phase 3): ReferenceService queries DB via ReferenceValueRepository with @Cacheable
        return ResponseEntity.ok(List.of());
    }

    /**
     * Creates a new reference value.
     *
     * @param request validated request body
     * @return created reference value with HTTP 201
     */
    @PostMapping
    public ResponseEntity<ReferenceValueDto> create(@RequestBody @Valid CreateReferenceRequest request) {
        // TODO (Phase 2): delegate to ReferenceService.create(request)
        // TODO (Phase 4): annotate with @AuditCapture(operation = "CREATE_REFERENCE") when audit-library is added
        return ResponseEntity.status(201).build();
    }
}
