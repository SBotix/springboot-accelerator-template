-- Phase 3 Extension: Add domain column to reference_type
-- Used by the bulk /by-domains endpoint to load all types belonging to a
-- business domain in a single call (e.g. load every NCPDP type at once).

ALTER TABLE reference_type
    ADD COLUMN domain VARCHAR(100);

COMMENT ON COLUMN reference_type.domain
    IS 'Business domain grouping (e.g. HEALTHCARE, GEOGRAPHY, PATIENT, NCPDP, FINANCE, GENERAL). '
       'Null for types that have not yet been assigned a domain. '
       'Used by POST /api/v1/reference/bulk/domains to batch-load all types in a domain.';

-- Partial index — only indexes rows where domain is set (sparse, low overhead)
CREATE INDEX idx_reference_type_domain
    ON reference_type(domain)
    WHERE domain IS NOT NULL;

-- Back-fill seed data domains
UPDATE reference_type SET domain = 'GEOGRAPHY' WHERE code = 'COUNTRY';
UPDATE reference_type SET domain = 'GENERAL'   WHERE code IN ('STATUS', 'GENDER');
UPDATE reference_type SET domain = 'NCPDP'     WHERE external_system = 'NCPDP';
