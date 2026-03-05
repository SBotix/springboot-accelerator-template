package com.siabotix.referenceservice.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * Request body for POST /api/v1/reference/types — creates a new reference type.
 *
 * <p>OWASP A01 (Mass Assignment): only the fields defined here are bound from the
 * request. Immutable/server-managed fields ({@code createdAt}, {@code createdBy},
 * {@code active}) are intentionally absent — the service sets them explicitly.
 *
 * <p>OWASP A03 (Injection / Input Validation):
 * <ul>
 *   <li>{@code code} is restricted to UPPER_SNAKE_CASE via {@code @Pattern} — prevents
 *       control characters, SQL metacharacters, and enforces a predictable key format
 *       that is safe to use in JPQL {@code IN} clause parameters.</li>
 *   <li>All string fields are length-bounded with {@code @Size} to prevent oversized
 *       payloads reaching the database layer.</li>
 * </ul>
 */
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
