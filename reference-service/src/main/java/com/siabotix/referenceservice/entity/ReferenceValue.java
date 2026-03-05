package com.siabotix.referenceservice.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import lombok.ToString;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;

/**
 * JPA entity representing a single value within a reference type.
 *
 * <p>Examples: COUNTRY/AUS, STATUS/ACTIVE, NCPDP_TRANSACTION_TYPE/B1.
 *
 * <p>Created by Flyway migration {@code V1__create_reference_tables.sql}.
 * Seed data inserted by {@code V2__seed_reference_data.sql}.
 *
 * <p>The {@code type} relationship uses {@code FetchType.LAZY} to avoid loading the
 * parent type on every value query. All JPQL queries in the repository use
 * {@code JOIN FETCH rv.type} to load it eagerly in a single query where needed.
 *
 * <p>{@code @ToString(exclude = "type")} prevents Lombok's generated toString from
 * triggering lazy-load proxy initialisation when the entity is logged.
 *
 * <p>Audit columns ({@code created_at}, {@code updated_at}) are DB-managed.
 * See {@link ReferenceType} Javadoc for the audit strategy.
 */
@Entity
@Table(name = "reference_value",
        uniqueConstraints = @UniqueConstraint(columnNames = {"type_id", "code"}))
@Getter
@Setter
@ToString(exclude = "type")
public class ReferenceValue {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "type_id", nullable = false)
    private ReferenceType type;

    @Column(nullable = false, length = 50)
    private String code;

    @Column(nullable = false, length = 255)
    private String name;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(columnDefinition = "TEXT")
    private String tooltip;

    /** Grouping within a type (e.g. "PHARMACY" vs "NON_PHARMACY" within NCPDP types). */
    @Column(length = 100)
    private String category;

    /** Code used by the external standard (e.g. NCPDP transaction code "B1"). */
    @Column(name = "external_code", length = 100)
    private String externalCode;

    /**
     * Arbitrary JSON for tooltips, UI hints, NCPDP field specs, etc.
     * Read/written as a {@code Map<String, Object>} via Hibernate 6's JSON JDBC type mapping.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private Map<String, Object> metadata;

    @Column(name = "display_order", nullable = false)
    private int displayOrder = 0;

    @Column(nullable = false)
    private boolean active = true;

    /** Inclusive start date for date-windowed values. Null means always valid from the past. */
    @Column(name = "effective_from")
    private LocalDate effectiveFrom;

    /** Inclusive end date for date-windowed values. Null means no expiry. */
    @Column(name = "effective_to")
    private LocalDate effectiveTo;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "created_by", nullable = false, length = 100, updatable = false)
    private String createdBy = "system";

    @Column(name = "updated_at", nullable = false, insertable = false, updatable = false)
    private Instant updatedAt;

    @Column(name = "updated_by", nullable = false, length = 100)
    private String updatedBy = "system";
}
