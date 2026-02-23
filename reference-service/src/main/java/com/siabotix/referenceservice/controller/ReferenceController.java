package com.siabotix.referenceservice.controller;

import com.siabotix.referenceservice.dto.CreateReferenceRequest;
import com.siabotix.referenceservice.dto.ReferenceValueDto;
import com.siabotix.referenceservice.service.ReferenceService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

/**
 * Phase 2 — REST controller for reference data.
 *
 * <p>Two endpoints:
 * <ul>
 *   <li>GET  /api/v1/reference/{type} — returns all active values for a reference type</li>
 *   <li>POST /api/v1/reference        — creates a new reference value (HTTP 201 + Location header)</li>
 * </ul>
 *
 * <p>Phase 2: delegates to {@link ReferenceService} which returns hardcoded seed data (no DB).
 * The stub service throws {@code NotFoundException} for unknown type codes, so error handling
 * is fully exercisable before Phase 3 wires the DB.
 *
 * <p>{@code @Validated} at class level enables {@code @Constraint} on path variables and
 * query params, triggering {@code ConstraintViolationException} → 400 via
 * {@code GlobalExceptionHandler.handleConstraintViolation}.
 *
 * <p>Phase 4 TODO: annotate {@code create} with {@code @AuditCapture(operation = "CREATE_REFERENCE")}
 * when the audit-library is integrated.
 */
@RestController
@RequestMapping("/api/v1/reference")
@RequiredArgsConstructor
@Validated
public class ReferenceController {

    private final ReferenceService referenceService;

    /**
     * Returns all active reference values for the given type code.
     *
     * @param type reference type code (e.g. COUNTRY, STATUS) — case-insensitive
     * @return list of matching reference values; 404 if type does not exist
     */
    @GetMapping("/{type}")
    public ResponseEntity<List<ReferenceValueDto>> getByType(@PathVariable String type) {
        List<ReferenceValueDto> values = referenceService.getByType(type);
        return ResponseEntity.ok(values);
    }

    /**
     * Creates a new reference value.
     *
     * @param request validated request body
     * @return created reference value with HTTP 201 and Location header
     */
    @PostMapping
    public ResponseEntity<ReferenceValueDto> create(@RequestBody @Valid CreateReferenceRequest request) {
        // TODO (Phase 4): annotate with @AuditCapture(operation = "CREATE_REFERENCE") when audit-library is added
        ReferenceValueDto created = referenceService.create(request);

        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{type}")
                .buildAndExpand(created.typeCode())
                .toUri();

        return ResponseEntity.created(location).body(created);
    }
}
