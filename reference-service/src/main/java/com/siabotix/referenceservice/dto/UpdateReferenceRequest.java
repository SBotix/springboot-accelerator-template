package com.siabotix.referenceservice.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDate;
import java.util.Map;

/**
 * Request body for PUT /api/v1/reference/{type}/{code} — updates an existing reference value.
 *
 * <p>All fields are optional (null = keep existing value). The service applies
 * only the non-null fields, preventing accidental overwrites.
 *
 * <p>OWASP A01 (Mass Assignment) — immutable fields ({@code typeCode}, {@code code},
 * {@code createdAt}, {@code createdBy}) are intentionally absent; the service
 * resolves the target from the path variables only.
 *
 * <p>OWASP A03 — {@code @Size} constraints bound all string inputs to prevent
 * oversized payloads reaching the database layer.
 */
@Data
public class UpdateReferenceRequest {

    @Size(max = 255, message = "name must not exceed 255 characters")
    private String name;

    @Size(max = 2000, message = "description must not exceed 2000 characters")
    private String description;

    @Size(max = 500, message = "tooltip must not exceed 500 characters")
    private String tooltip;

    @Size(max = 100, message = "category must not exceed 100 characters")
    private String category;

    private Integer displayOrder;

    /**
     * Set to {@code false} to soft-deactivate; {@code true} to reactivate.
     * Null means no change to active status.
     */
    private Boolean active;

    /**
     * Optional JSON metadata. Key count validated in service layer (max 50 top-level keys).
     * Setting to an empty map ({@code {}}) will clear existing metadata.
     * Null means no change to existing metadata.
     */
    private Map<String, Object> metadata;

    private LocalDate effectiveFrom;

    private LocalDate effectiveTo;
}
