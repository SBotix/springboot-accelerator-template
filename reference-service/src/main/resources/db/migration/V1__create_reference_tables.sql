-- =============================================================================
-- V1 — Reference Data Tables
-- =============================================================================
-- Two-table design:
--   reference_type  — defines a named category of codes (e.g. COUNTRY, NCPDP_REJECT_CODE)
--   reference_value — holds each code + description belonging to a type
--
-- Supports:
--   · Internal dropdown fields    (external_system IS NULL)
--   · NCPDP / HL7 / ICD-10 codes  (external_system = 'NCPDP' / 'HL7' / 'ICD10')
--   · Date-window visibility       (effective_from / effective_to)
--   · Admin-editable tooltips      (tooltip column on both tables)
--   · Flexible extra attributes    (metadata JSONB on reference_value)
--   · Full audit trail             (created_at/by, updated_at/by on both tables)
-- =============================================================================

-- ---------------------------------------------------------------------------
-- reference_type
-- ---------------------------------------------------------------------------
CREATE TABLE reference_type
(
    id               BIGSERIAL    PRIMARY KEY,

    -- Identity
    code             VARCHAR(50)  NOT NULL UNIQUE,   -- internal key  e.g. NCPDP_REJECT_CODE
    name             VARCHAR(255) NOT NULL,           -- display label e.g. "NCPDP Reject Code"
    description      TEXT,                            -- long description for admin view
    tooltip          TEXT,                            -- short tooltip shown on Angular type-selector

    -- External standard tracking
    -- NULL = internally defined type (COUNTRY, STATUS, GENDER …)
    -- Non-NULL = values are mandated by an external authority and should not be
    --            freely edited by the admin UI
    external_system  VARCHAR(50),                     -- 'NCPDP' | 'HL7' | 'ICD10' | NULL
    external_version VARCHAR(20),                     -- 'D.0'   | 'SCRIPT_2017'    | NULL

    -- Lifecycle
    active           BOOLEAN      NOT NULL DEFAULT true,
    display_order    INT          NOT NULL DEFAULT 0,

    -- Audit
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    created_by       VARCHAR(100) NOT NULL DEFAULT 'system',
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_by       VARCHAR(100) NOT NULL DEFAULT 'system'
);

COMMENT ON TABLE  reference_type                  IS 'Named categories of reference codes — both internal dropdowns and external standards (NCPDP, HL7, ICD-10).';
COMMENT ON COLUMN reference_type.code             IS 'Unique internal key used by the API and application code.';
COMMENT ON COLUMN reference_type.external_system  IS 'Identifies the authoritative external standard. NULL means internally managed.';
COMMENT ON COLUMN reference_type.external_version IS 'Version of the external standard, e.g. D.0 for NCPDP.';
COMMENT ON COLUMN reference_type.tooltip          IS 'Short tooltip shown in the Angular type-selector; editable by admin users.';

-- ---------------------------------------------------------------------------
-- reference_value
-- ---------------------------------------------------------------------------
CREATE TABLE reference_value
(
    id             BIGSERIAL    PRIMARY KEY,

    -- Ownership
    type_id        BIGINT       NOT NULL REFERENCES reference_type (id),

    -- Identity
    code           VARCHAR(50)  NOT NULL,             -- value backend sends e.g. "07" or "B1"
    name           VARCHAR(255) NOT NULL,             -- short dropdown label shown in Angular
    description    TEXT,                              -- full description shown on hover / detail panel
    tooltip        TEXT,                              -- per-value tooltip; editable by admin

    -- Grouping (queryable — Angular needs grouped dropdowns in a single round-trip)
    -- e.g. NCPDP reject codes: 'Bank/BIN' | 'Claim' | 'Drug' | 'Prescriber'
    -- e.g. COUNTRY:             'Pacific'  | 'Europe' | 'Americas'
    category       VARCHAR(100),

    -- External standard linkage
    -- NULL when internal code and external code are identical (the common case).
    -- Set when the NCPDP official code (e.g. "07") differs from our normalised key.
    external_code  VARCHAR(100),

    -- Flexible extra attributes — schema varies by type:
    --   COUNTRY:          { "isoAlpha2":"AU", "isoAlpha3":"AUS", "callingCode":"+61", "currency":"AUD" }
    --   NCPDP reject:     { "ncpdpFieldId":"101-A1", "ncpdpSegment":"Insurance",
    --                       "fieldFormat":"N", "fieldLength":6, "mandatory":true,
    --                       "applicableTransactions":["B1","B2","B3"] }
    --   STATUS / GENDER:  { "colorCode":"#28a745", "icon":"check-circle" }
    metadata       JSONB,

    -- Ordering & activation
    display_order  INT          NOT NULL DEFAULT 0,
    active         BOOLEAN      NOT NULL DEFAULT true,

    -- Date-window visibility
    -- NULL effective_from = visible from all time
    -- NULL effective_to   = no expiry
    -- Use for NCPDP code deprecations: set effective_to when a code is retired in a new version
    effective_from DATE,
    effective_to   DATE,

    -- Audit
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    created_by     VARCHAR(100) NOT NULL DEFAULT 'system',
    updated_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_by     VARCHAR(100) NOT NULL DEFAULT 'system',

    CONSTRAINT uq_reference_value_type_code UNIQUE (type_id, code)
);

COMMENT ON TABLE  reference_value                  IS 'Individual code-description pairs belonging to a reference_type.';
COMMENT ON COLUMN reference_value.code             IS 'The raw code the backend / transmission engine sends; used as the lookup key.';
COMMENT ON COLUMN reference_value.name             IS 'Short label rendered in Angular dropdowns.';
COMMENT ON COLUMN reference_value.description      IS 'Full human-readable description shown on hover or in a detail panel.';
COMMENT ON COLUMN reference_value.tooltip          IS 'Per-value tooltip; editable by admin users from the Angular admin UI.';
COMMENT ON COLUMN reference_value.category         IS 'Grouping key within a type; allows Angular to render grouped/sectioned dropdowns.';
COMMENT ON COLUMN reference_value.external_code    IS 'Official code from the external standard when it differs from the internal code column.';
COMMENT ON COLUMN reference_value.metadata         IS 'JSONB bag for type-specific extras: ISO codes for countries, NCPDP field refs for pharmacy codes, colour/icon hints for status values.';
COMMENT ON COLUMN reference_value.effective_from   IS 'Date from which this value is visible. NULL = always active from the beginning of time.';
COMMENT ON COLUMN reference_value.effective_to     IS 'Date after which this value is hidden. NULL = no expiry. Set when deprecating an NCPDP code in a new standard version.';
