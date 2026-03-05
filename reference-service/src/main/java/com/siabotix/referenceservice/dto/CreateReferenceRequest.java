package com.siabotix.referenceservice.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.Map;

/**
 * Request body for POST /api/v1/reference — creates a new reference value.
 *
 * <p>Bean Validation annotations enforce OWASP A03 (Injection / Input Validation):
 * <ul>
 *   <li>{@code typeCode} and {@code code} must be UPPER_SNAKE_CASE, max 50 chars — prevents
 *       SQL injection via derived query parameters and enforces a predictable key format.</li>
 *   <li>{@code name} is length-bounded to prevent oversized payloads.</li>
 *   <li>{@code metadata} key count is validated in the service layer (max 50 keys,
 *       OWASP A03 depth/size control).</li>
 * </ul>
 *
 * <p>OWASP A01 (Mass Assignment) — only the explicitly declared fields below are bound.
 * Audit fields ({@code createdAt}, {@code createdBy}, {@code active}) are never accepted
 * from the client; the service sets them explicitly.
 */
@Data
public class CreateReferenceRequest {

    @NotBlank(message = "typeCode is required")
    @Size(max = 50, message = "typeCode must not exceed 50 characters")
    @Pattern(regexp = "[A-Z][A-Z0-9_]*", message = "typeCode must be UPPER_SNAKE_CASE (e.g. COUNTRY)")
    private String typeCode;

    @NotBlank(message = "code is required")
    @Size(max = 50, message = "code must not exceed 50 characters")
    @Pattern(regexp = "[A-Z][A-Z0-9_]*", message = "code must be UPPER_SNAKE_CASE (e.g. AUS)")
    private String code;

    @NotBlank(message = "name is required")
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
     * Optional JSON metadata — key count and depth validated by the service layer.
     * Do NOT accept untrusted structures with unbounded nesting; the service enforces
     * a max of 50 top-level keys (OWASP A03).
     */
    private Map<String, Object> metadata;
}
