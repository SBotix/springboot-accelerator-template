package com.siabotix.referenceservice.entity;

import jakarta.persistence.*;
import lombok.Data;

/**
 * Phase 3 — JPA entity representing a single value within a reference type.
 *
 * <p>Examples: COUNTRY/GB, COUNTRY/US, STATUS/ACTIVE, STATUS/INACTIVE.
 *
 * <p>Created by Flyway migration {@code V1__create_reference_tables.sql}.
 * Seed data inserted by {@code V2__seed_reference_data.sql}.
 *
 * <p>Activation: same as {@link ReferenceType} — remove DB autoconfigure exclusions.
 */
@Entity
@Table(name = "reference_value")
@Data
public class ReferenceValue {

    // TODO (Phase 3): implement fields matching V1__create_reference_tables.sql
    // Likely schema:
    //   id             BIGSERIAL PRIMARY KEY
    //   type_id        BIGINT NOT NULL REFERENCES reference_type(id)
    //   code           VARCHAR(50) NOT NULL
    //   name           VARCHAR(255) NOT NULL
    //   display_order  INT NOT NULL DEFAULT 0
    //   active         BOOLEAN NOT NULL DEFAULT true

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "type_id", nullable = false)
    private ReferenceType type;

    @Column(nullable = false, length = 50)
    private String code;

    @Column(nullable = false)
    private String name;

    @Column(name = "display_order")
    private Integer displayOrder;

    @Column(nullable = false)
    private boolean active = true;
}
