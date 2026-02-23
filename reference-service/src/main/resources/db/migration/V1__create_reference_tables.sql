-- Phase 3 — Create reference data tables
-- TODO (Phase 3): implement DDL matching ReferenceType and ReferenceValue entities

CREATE TABLE reference_type
(
    id         BIGSERIAL PRIMARY KEY,
    code       VARCHAR(50)              NOT NULL UNIQUE,
    name       VARCHAR(255)             NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE reference_value
(
    id            BIGSERIAL PRIMARY KEY,
    type_id       BIGINT                   NOT NULL REFERENCES reference_type (id),
    code          VARCHAR(50)              NOT NULL,
    name          VARCHAR(255)             NOT NULL,
    display_order INT          NOT NULL DEFAULT 0,
    active        BOOLEAN      NOT NULL DEFAULT true,
    CONSTRAINT uq_reference_value_type_code UNIQUE (type_id, code)
);

CREATE INDEX idx_reference_value_type_active ON reference_value (type_id, active);
