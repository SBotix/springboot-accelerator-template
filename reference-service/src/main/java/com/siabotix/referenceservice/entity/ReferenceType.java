package com.siabotix.referenceservice.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/**
 * JPA entity representing a category of reference values.
 *
 * <p>Examples: COUNTRY, STATUS, CURRENCY, NCPDP_TRANSACTION_TYPE.
 * Each type owns a collection of {@link ReferenceValue} entries.
 *
 * <p>Created by Flyway migration {@code V1__create_reference_tables.sql}.
 *
 * <p>Audit columns ({@code created_at}, {@code updated_at}) are managed by the database:
 * {@code created_at} uses {@code DEFAULT now()} and {@code updated_at} is maintained
 * by the {@code fn_set_updated_at} trigger defined in V3 migration.
 * Both are {@code insertable=false, updatable=false} — Hibernate never touches them.
 *
 * <p>{@code created_by} / {@code updated_by} are set by the service layer.
 * In Phase 3 these are always "system". Phase 4+ will inject the authenticated principal.
 */
@Entity
@Table(name = "reference_type")
@Getter
@Setter
public class ReferenceType {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 50)
    private String code;

    @Column(nullable = false, length = 255)
    private String name;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(columnDefinition = "TEXT")
    private String tooltip;

    /**
     * Business domain grouping (e.g. HEALTHCARE, GEOGRAPHY, PATIENT, NCPDP, FINANCE).
     * Used by the bulk /by-domains endpoint to load all types for a domain in one call.
     * Null for types not yet assigned a domain.
     */
    @Column(length = 100)
    private String domain;

    /** External standard identifier (e.g. "NCPDP"). Null for internal types. */
    @Column(name = "external_system", length = 50)
    private String externalSystem;

    /** Version of the external standard (e.g. "D.0"). Null for internal types. */
    @Column(name = "external_version", length = 20)
    private String externalVersion;

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "display_order", nullable = false)
    private int displayOrder = 0;

    /** Set by DB DEFAULT now() on INSERT. Hibernate never writes this column. */
    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private Instant createdAt;

    /** Set by service layer; immutable after creation (updatable = false). */
    @Column(name = "created_by", nullable = false, length = 100, updatable = false)
    private String createdBy = "system";

    /** Maintained by the fn_set_updated_at trigger. Hibernate never writes this column. */
    @Column(name = "updated_at", nullable = false, insertable = false, updatable = false)
    private Instant updatedAt;

    /** Set by service layer on every write. */
    @Column(name = "updated_by", nullable = false, length = 100)
    private String updatedBy = "system";
}
