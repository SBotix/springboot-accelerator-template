package com.siabotix.referenceservice.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;

import java.time.LocalDate;
import java.util.Map;

/**
 * Response DTO for a single reference value.
 *
 * <p>Returned by:
 * <ul>
 *   <li>GET  /api/v1/reference/{type}                    — list of values for a type</li>
 *   <li>GET  /api/v1/reference/{type}/{code}             — single value lookup</li>
 *   <li>GET  /api/v1/reference/system/{system}/{type}    — NCPDP / external system lookup</li>
 *   <li>POST /api/v1/reference                           — newly created value</li>
 *   <li>PUT  /api/v1/reference/{type}/{code}             — updated value</li>
 * </ul>
 *
 * <p>Nullable fields are annotated {@link JsonInclude#NON_NULL} at the record level so that
 * optional NCPDP/metadata fields are omitted from the JSON response when not present.
 */
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ReferenceValueDto(
        Long id,
        String typeCode,
        String code,
        String name,
        String description,
        String tooltip,
        String category,
        String externalCode,
        Map<String, Object> metadata,
        Integer displayOrder,
        boolean active,
        LocalDate effectiveFrom,
        LocalDate effectiveTo
) {}
