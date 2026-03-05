package com.siabotix.referenceservice.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * Request body for PUT /api/v1/reference/types/{code} — updates a reference type.
 *
 * <p>All fields are optional. Null means "keep the existing value" (partial update).
 * The service applies only non-null fields, preventing accidental overwrites.
 *
 * <p>OWASP A01 (Mass Assignment): immutable fields ({@code code}, {@code createdAt},
 * {@code createdBy}) are intentionally absent. The target type is resolved from the
 * path variable only — clients cannot reassign a type's code through this endpoint.
 *
 * <p>OWASP A03 (Input Validation): all mutable string fields are length-bounded with
 * {@code @Size} to prevent oversized payloads reaching the database layer.
 */
@Data
public class UpdateReferenceTypeRequest {

    @Size(max = 255, message = "name must not exceed 255 characters")
    private String name;

    @Size(max = 2000, message = "description must not exceed 2000 characters")
    private String description;

    @Size(max = 500, message = "tooltip must not exceed 500 characters")
    private String tooltip;

    @Size(max = 100, message = "domain must not exceed 100 characters")
    private String domain;

    @Size(max = 20, message = "externalVersion must not exceed 20 characters")
    private String externalVersion;

    private Integer displayOrder;

    /**
     * Set to {@code false} to soft-deactivate; {@code true} to reactivate.
     * Null means no change to active status.
     */
    private Boolean active;
}
