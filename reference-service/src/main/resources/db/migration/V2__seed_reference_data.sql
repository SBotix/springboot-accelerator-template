-- Phase 3 — Seed reference data
-- TODO (Phase 3): add seed rows for COUNTRY and STATUS reference types

INSERT INTO reference_type (code, name)
VALUES ('COUNTRY', 'Country'),
       ('STATUS', 'Status');

INSERT INTO reference_value (type_id, code, name, display_order)
SELECT rt.id, 'GB', 'United Kingdom', 1
FROM reference_type rt
WHERE rt.code = 'COUNTRY';

INSERT INTO reference_value (type_id, code, name, display_order)
SELECT rt.id, 'US', 'United States', 2
FROM reference_type rt
WHERE rt.code = 'COUNTRY';

INSERT INTO reference_value (type_id, code, name, display_order)
SELECT rt.id, 'ACTIVE', 'Active', 1
FROM reference_type rt
WHERE rt.code = 'STATUS';

INSERT INTO reference_value (type_id, code, name, display_order)
SELECT rt.id, 'INACTIVE', 'Inactive', 2
FROM reference_type rt
WHERE rt.code = 'STATUS';
