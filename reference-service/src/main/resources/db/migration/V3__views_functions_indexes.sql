-- =============================================================================
-- V3 — Views, Functions, Indexes, Triggers
-- =============================================================================
-- Execution order within this file:
--   1. Trigger function + triggers  (updated_at auto-maintenance)
--   2. Indexes                      (query performance)
--   3. Views                        (filtered projections for the API)
--   4. Functions                    (callable lookups for Spring Data native queries)
-- =============================================================================


-- =============================================================================
-- 1. TRIGGER — auto-maintain updated_at
-- =============================================================================
-- The Java service layer sets created_by / updated_by via audit context.
-- updated_at is maintained automatically so the service never needs to touch it.
-- =============================================================================

CREATE OR REPLACE FUNCTION fn_set_updated_at()
    RETURNS TRIGGER
    LANGUAGE plpgsql
AS
$$
BEGIN
    NEW.updated_at = now();
    RETURN NEW;
END;
$$;

COMMENT ON FUNCTION fn_set_updated_at() IS
    'Generic BEFORE UPDATE trigger function that stamps updated_at = now(). '
    'Applied to reference_type and reference_value so the Java layer never needs to set it manually.';

CREATE TRIGGER trg_reference_type_updated_at
    BEFORE UPDATE
    ON reference_type
    FOR EACH ROW
EXECUTE FUNCTION fn_set_updated_at();

CREATE TRIGGER trg_reference_value_updated_at
    BEFORE UPDATE
    ON reference_value
    FOR EACH ROW
EXECUTE FUNCTION fn_set_updated_at();


-- =============================================================================
-- 2. INDEXES
-- =============================================================================

-- ---------------------------------------------------------------------------
-- reference_type indexes
-- ---------------------------------------------------------------------------

-- Primary lookup: type by its internal code key (used on every API call)
CREATE INDEX idx_rt_code
    ON reference_type (code);

-- Filter active types ordered for the Angular type-selector dropdown
CREATE INDEX idx_rt_active_order
    ON reference_type (active, display_order);

-- Filter all types belonging to a given external standard and version
-- e.g. WHERE external_system = 'NCPDP' AND external_version = 'D.0'
CREATE INDEX idx_rt_external_system
    ON reference_type (external_system, external_version);


-- ---------------------------------------------------------------------------
-- reference_value indexes
-- ---------------------------------------------------------------------------

-- Primary filter: values for a type that are active
-- Used in almost every query; placed first for the query planner
CREATE INDEX idx_rv_type_active
    ON reference_value (type_id, active);

-- Direct code lookup: backend sends a raw code, we look it up by type + code
CREATE INDEX idx_rv_type_code
    ON reference_value (type_id, code);

-- Date-window filter: finds values visible on CURRENT_DATE
-- Partial index on non-NULL bounds keeps it small; NULLs (always-active) handled by IS NULL checks
CREATE INDEX idx_rv_effective_window
    ON reference_value (effective_from, effective_to)
    WHERE effective_from IS NOT NULL OR effective_to IS NOT NULL;

-- Category grouping: Angular needs grouped/sectioned dropdowns in one round-trip
CREATE INDEX idx_rv_category
    ON reference_value (type_id, category);

-- External code: lookup when the official standard code differs from our internal code
CREATE INDEX idx_rv_external_code
    ON reference_value (external_code)
    WHERE external_code IS NOT NULL;

-- GIN index on JSONB metadata: supports containment (@>) and key-exists (?) queries
-- e.g. WHERE metadata @> '{"ncpdpSegment":"Insurance"}'
CREATE INDEX idx_rv_metadata_gin
    ON reference_value USING GIN (metadata)
    WHERE metadata IS NOT NULL;


-- =============================================================================
-- 3. VIEWS
-- =============================================================================

-- ---------------------------------------------------------------------------
-- v_active_reference_values
-- ---------------------------------------------------------------------------
-- Returns all reference_value rows that are:
--   · active = true on both the value and its parent type
--   · within their effective date window (or have no window defined)
--
-- This is the primary view used by the Spring API for GET /reference/{typeCode}.
-- The API always reads through this view rather than querying the base tables
-- directly so that date-window and active-flag logic is centralised in one place.
-- ---------------------------------------------------------------------------
CREATE VIEW v_active_reference_values AS
SELECT
    -- Type fields
    rt.id               AS type_id,
    rt.code             AS type_code,
    rt.name             AS type_name,
    rt.description      AS type_description,
    rt.tooltip          AS type_tooltip,
    rt.external_system,
    rt.external_version,
    rt.display_order    AS type_display_order,

    -- Value fields
    rv.id,
    rv.code,
    rv.name,
    rv.description,
    rv.tooltip,
    rv.category,
    rv.external_code,
    rv.metadata,
    rv.display_order,
    rv.active,
    rv.effective_from,
    rv.effective_to,

    -- Audit
    rv.created_at,
    rv.created_by,
    rv.updated_at,
    rv.updated_by

FROM reference_value rv
         JOIN reference_type rt ON rt.id = rv.type_id
WHERE rv.active = true
  AND rt.active = true
  AND (rv.effective_from IS NULL OR rv.effective_from <= CURRENT_DATE)
  AND (rv.effective_to   IS NULL OR rv.effective_to   >= CURRENT_DATE)
ORDER BY rt.display_order, rt.code, rv.display_order, rv.code;

COMMENT ON VIEW v_active_reference_values IS
    'Active reference values within their effective date window. '
    'Centralises the active-flag and date-window logic; all API reads should use this view.';


-- ---------------------------------------------------------------------------
-- v_reference_lookup
-- ---------------------------------------------------------------------------
-- Flattened, minimal projection used by Angular bulk-init calls and admin screens.
-- Same filter as v_active_reference_values but selects only the columns needed
-- for dropdown rendering: type_code, code, name, description, tooltip, category,
-- external_system/version (so Angular can lock editing for NCPDP types), and metadata
-- (for colour/icon hints and NCPDP field references).
-- ---------------------------------------------------------------------------
CREATE VIEW v_reference_lookup AS
SELECT
    rt.code             AS type_code,
    rt.name             AS type_name,
    rt.tooltip          AS type_tooltip,
    rt.external_system,
    rt.external_version,

    rv.id,
    rv.code,
    rv.name,
    rv.description,
    rv.tooltip,
    rv.category,
    rv.external_code,
    rv.metadata,
    rv.display_order

FROM reference_value rv
         JOIN reference_type rt ON rt.id = rv.type_id
WHERE rv.active = true
  AND rt.active = true
  AND (rv.effective_from IS NULL OR rv.effective_from <= CURRENT_DATE)
  AND (rv.effective_to   IS NULL OR rv.effective_to   >= CURRENT_DATE)
ORDER BY rt.display_order, rt.code, rv.display_order, rv.code;

COMMENT ON VIEW v_reference_lookup IS
    'Flattened reference lookup for Angular bulk-init and admin screens. '
    'Includes external_system so the frontend can lock editing for NCPDP-mandated types.';


-- =============================================================================
-- 4. FUNCTIONS
-- =============================================================================

-- ---------------------------------------------------------------------------
-- fn_get_active_values(p_type_code)
-- ---------------------------------------------------------------------------
-- Returns active, in-window reference values for a given internal type code.
-- Used by the standard reference API: GET /reference/{typeCode}
--
-- Spring usage (native query):
--   @Query(value = "SELECT * FROM fn_get_active_values(:typeCode)", nativeQuery = true)
--   List<ReferenceValueProjection> findActiveByTypeCode(@Param("typeCode") String typeCode);
-- ---------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION fn_get_active_values(p_type_code VARCHAR)
    RETURNS TABLE
            (
                id            BIGINT,
                code          VARCHAR,
                name          VARCHAR,
                description   TEXT,
                tooltip       TEXT,
                category      VARCHAR,
                external_code VARCHAR,
                metadata      JSONB,
                display_order INT,
                effective_from DATE,
                effective_to   DATE
            )
    LANGUAGE sql
    STABLE
AS
$$
SELECT rv.id,
       rv.code,
       rv.name,
       rv.description,
       rv.tooltip,
       rv.category,
       rv.external_code,
       rv.metadata,
       rv.display_order,
       rv.effective_from,
       rv.effective_to
FROM reference_value rv
         JOIN reference_type rt ON rt.id = rv.type_id
WHERE rt.code    = p_type_code
  AND rv.active  = true
  AND rt.active  = true
  AND (rv.effective_from IS NULL OR rv.effective_from <= CURRENT_DATE)
  AND (rv.effective_to   IS NULL OR rv.effective_to   >= CURRENT_DATE)
ORDER BY rv.display_order, rv.code;
$$;

COMMENT ON FUNCTION fn_get_active_values(VARCHAR) IS
    'Returns active, in-window reference values for an internal type code. '
    'Example: SELECT * FROM fn_get_active_values(''COUNTRY'')';


-- ---------------------------------------------------------------------------
-- fn_get_active_values_by_system(p_external_system, p_type_code)
-- ---------------------------------------------------------------------------
-- Scoped lookup for external standards (NCPDP, HL7, ICD-10).
-- Requires the caller to supply both the external system AND the type code,
-- which prevents accidentally querying internal types in an NCPDP context.
--
-- Spring usage (native query):
--   @Query(value = "SELECT * FROM fn_get_active_values_by_system(:system, :typeCode)",
--          nativeQuery = true)
--   List<ReferenceValueProjection> findActiveBySystem(
--       @Param("system") String system,
--       @Param("typeCode") String typeCode);
-- ---------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION fn_get_active_values_by_system(p_external_system VARCHAR,
                                                           p_type_code       VARCHAR)
    RETURNS TABLE
            (
                id             BIGINT,
                code           VARCHAR,
                name           VARCHAR,
                description    TEXT,
                tooltip        TEXT,
                category       VARCHAR,
                external_code  VARCHAR,
                external_version VARCHAR,
                metadata       JSONB,
                display_order  INT,
                effective_from DATE,
                effective_to   DATE
            )
    LANGUAGE sql
    STABLE
AS
$$
SELECT rv.id,
       rv.code,
       rv.name,
       rv.description,
       rv.tooltip,
       rv.category,
       rv.external_code,
       rt.external_version,
       rv.metadata,
       rv.display_order,
       rv.effective_from,
       rv.effective_to
FROM reference_value rv
         JOIN reference_type rt ON rt.id = rv.type_id
WHERE rt.external_system = p_external_system
  AND rt.code            = p_type_code
  AND rv.active          = true
  AND rt.active          = true
  AND (rv.effective_from IS NULL OR rv.effective_from <= CURRENT_DATE)
  AND (rv.effective_to   IS NULL OR rv.effective_to   >= CURRENT_DATE)
ORDER BY rv.display_order, rv.code;
$$;

COMMENT ON FUNCTION fn_get_active_values_by_system(VARCHAR, VARCHAR) IS
    'Returns active, in-window values scoped to an external standard and type code. '
    'Prevents mixing internal and external type contexts. '
    'Example: SELECT * FROM fn_get_active_values_by_system(''NCPDP'', ''NCPDP_REJECT_CODE'')';
