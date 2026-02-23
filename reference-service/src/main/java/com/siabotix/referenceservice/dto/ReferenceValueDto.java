package com.siabotix.referenceservice.dto;

import lombok.Builder;

/**
 * Phase 2/3 — Response DTO for a single reference value.
 *
 * <p>Returned by GET /api/v1/reference/{type} (as a list) and POST /api/v1/reference.
 * Uses a record for immutability. The {@code @Builder} allows easy construction
 * from JPA entities in the service layer.
 *
 * <p>Fields are mapped from {@code ReferenceValue} entity in Phase 3.
 */
@Builder
public record ReferenceValueDto(
        Long id,
        String typeCode,
        String code,
        String name,
        Integer displayOrder,
        boolean active
) {}
