package com.siabotix.referenceservice.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * Phase 2/3 — Request body for POST /api/v1/reference.
 *
 * <p>Bean Validation annotations are declared here. The controller applies {@code @Valid}
 * to trigger validation before the method body runs. Failures produce a 400 with
 * {@code fieldErrors} via {@code GlobalExceptionHandler.handleMethodArgumentNotValid}.
 */
@Data
public class CreateReferenceRequest {

    // TODO (Phase 2): add fields aligned to ReferenceType / ReferenceValue entities
    // Likely fields:
    //   @NotBlank String typeCode     — the reference type (e.g. "COUNTRY")
    //   @NotBlank @Size(max=50) String code    — unique code within type
    //   @NotBlank String name         — display name
    //   Integer displayOrder          — sort order (optional)

    @NotBlank(message = "typeCode is required")
    @Size(max = 50)
    private String typeCode;

    @NotBlank(message = "code is required")
    @Size(max = 50)
    private String code;

    @NotBlank(message = "name is required")
    @Size(max = 255)
    private String name;

    private Integer displayOrder;
}
