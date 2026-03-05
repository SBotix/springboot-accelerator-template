package com.siabotix.referenceservice.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;

/**
 * Response DTO for a reference type.
 *
 * <p>Returned by GET /api/v1/reference/types — lists all active reference types.
 * Used by front-end applications to populate type selectors and understand
 * whether a type belongs to an external standard (e.g. NCPDP).
 *
 * <p>Nullable fields ({@code externalSystem}, {@code externalVersion}) are
 * omitted from JSON when null via {@link JsonInclude#NON_NULL}.
 */
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ReferenceTypeDto(
        Long id,
        String code,
        String name,
        String description,
        String tooltip,
        String domain,
        String externalSystem,
        String externalVersion,
        int displayOrder,
        boolean active
) {}
