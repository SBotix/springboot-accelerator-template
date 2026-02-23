package com.siabotix.referenceservice.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.Instant;

/**
 * Phase 3 — JPA entity representing a category of reference values.
 *
 * <p>Examples: COUNTRY, STATUS, CURRENCY.
 * Each type owns a collection of {@link ReferenceValue} entries.
 *
 * <p>Created by Flyway migration {@code V1__create_reference_tables.sql}.
 *
 * <p>Activation: remove {@code DataSourceAutoConfiguration}, {@code HibernateJpaAutoConfiguration},
 * and {@code FlywayAutoConfiguration} from {@code spring.autoconfigure.exclude} in
 * {@code application.yaml} and add datasource config.
 */
@Entity
@Table(name = "reference_type")
@Data
public class ReferenceType {

    // TODO (Phase 3): implement fields matching V1__create_reference_tables.sql
    // Likely schema:
    //   id         BIGSERIAL PRIMARY KEY
    //   code       VARCHAR(50) UNIQUE NOT NULL
    //   name       VARCHAR(255) NOT NULL
    //   created_at TIMESTAMPTZ NOT NULL DEFAULT now()

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 50)
    private String code;

    @Column(nullable = false)
    private String name;

    @Column(name = "created_at", updatable = false)
    private Instant createdAt;
}
