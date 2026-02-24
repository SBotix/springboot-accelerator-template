-- =============================================================================
-- V2 — Reference Seed Data
-- =============================================================================
-- Populates two groups of reference types:
--
--   INTERNAL (external_system IS NULL)
--     COUNTRY  — country dropdown with ISO metadata; one value has a date window
--     STATUS   — record status with colour/icon hints
--     GENDER   — gender dropdown with descriptions
--
--   NCPDP D.0 (external_system = 'NCPDP', external_version = 'D.0')
--     NCPDP_TRANSACTION_TYPE  — transaction codes sent in the Header segment
--     NCPDP_REJECT_CODE        — payer reject codes returned on a claim response
--     NCPDP_RESPONSE_STATUS    — top-level response status (A/P/R/D)
-- =============================================================================

-- ===========================================================================
-- INTERNAL TYPES
-- ===========================================================================

INSERT INTO reference_type (code, name, description, tooltip, display_order)
VALUES
    ('COUNTRY',
     'Country',
     'ISO 3166-1 country list used for address and residency fields.',
     'Select the country. Contact admin to request additions.',
     10),

    ('STATUS',
     'Record Status',
     'Standard active/inactive/pending lifecycle states used across entities.',
     'Current lifecycle state of the record.',
     20),

    ('GENDER',
     'Gender',
     'Gender options presented on profile and intake forms.',
     'Select the gender as supplied by the individual.',
     30);


-- ---------------------------------------------------------------------------
-- COUNTRY values
-- ---------------------------------------------------------------------------
-- Note: one value (AUS) has effective_from / effective_to to demonstrate
--       the date-window feature; all others have NULL (always visible).
-- ---------------------------------------------------------------------------
INSERT INTO reference_value
    (type_id, code, name, description, tooltip, category, metadata, display_order, effective_from, effective_to)
SELECT
    rt.id,
    v.code, v.name, v.description, v.tooltip, v.category,
    v.metadata::jsonb,
    v.display_order,
    v.effective_from::date,
    v.effective_to::date
FROM reference_type rt
CROSS JOIN (VALUES
    ('AUS',
     'Australia',
     'Australia — sovereign country in Oceania / Pacific region.',
     'Commonwealth of Australia; capital Canberra.',
     'Pacific',
     '{"isoAlpha2":"AU","isoAlpha3":"AUS","callingCode":"+61","currency":"AUD","region":"Oceania"}',
     10,
     NULL,
     NULL),

    ('NZL',
     'New Zealand',
     'New Zealand — island nation in the South Pacific Ocean.',
     'Capital Wellington; currency New Zealand Dollar.',
     'Pacific',
     '{"isoAlpha2":"NZ","isoAlpha3":"NZL","callingCode":"+64","currency":"NZD","region":"Oceania"}',
     20,
     NULL,
     NULL),

    ('GBR',
     'United Kingdom',
     'United Kingdom of Great Britain and Northern Ireland.',
     'Capital London; currency Pound Sterling.',
     'Europe',
     '{"isoAlpha2":"GB","isoAlpha3":"GBR","callingCode":"+44","currency":"GBP","region":"Europe"}',
     30,
     NULL,
     NULL),

    ('USA',
     'United States',
     'United States of America.',
     'Capital Washington D.C.; currency US Dollar.',
     'Americas',
     '{"isoAlpha2":"US","isoAlpha3":"USA","callingCode":"+1","currency":"USD","region":"Americas"}',
     40,
     NULL,
     NULL),

    ('CAN',
     'Canada',
     'Canada — second-largest country by total area, located in North America.',
     'Capital Ottawa; currencies Canadian Dollar.',
     'Americas',
     '{"isoAlpha2":"CA","isoAlpha3":"CAN","callingCode":"+1","currency":"CAD","region":"Americas"}',
     50,
     '2020-01-01',          -- effective_from: visible from 1 Jan 2020
     NULL)                  -- effective_to:   no expiry (demonstrating partial date window)
) AS v(code, name, description, tooltip, category, metadata, display_order, effective_from, effective_to)
WHERE rt.code = 'COUNTRY';


-- ---------------------------------------------------------------------------
-- STATUS values
-- ---------------------------------------------------------------------------
INSERT INTO reference_value
    (type_id, code, name, description, tooltip, metadata, display_order)
SELECT
    rt.id,
    v.code, v.name, v.description, v.tooltip, v.metadata::jsonb, v.display_order
FROM reference_type rt
CROSS JOIN (VALUES
    ('ACTIVE',
     'Active',
     'Record is live and operational.',
     'This record is currently active.',
     '{"colorCode":"#28a745","icon":"check-circle","badgeClass":"badge-success"}',
     10),

    ('INACTIVE',
     'Inactive',
     'Record has been deactivated and is no longer in use.',
     'This record has been deactivated.',
     '{"colorCode":"#6c757d","icon":"slash-circle","badgeClass":"badge-secondary"}',
     20),

    ('PENDING',
     'Pending',
     'Record is awaiting approval or activation.',
     'Awaiting review or activation.',
     '{"colorCode":"#ffc107","icon":"clock","badgeClass":"badge-warning"}',
     30)
) AS v(code, name, description, tooltip, metadata, display_order)
WHERE rt.code = 'STATUS';


-- ---------------------------------------------------------------------------
-- GENDER values
-- ---------------------------------------------------------------------------
INSERT INTO reference_value
    (type_id, code, name, description, tooltip, display_order)
SELECT
    rt.id,
    v.code, v.name, v.description, v.tooltip, v.display_order
FROM reference_type rt
CROSS JOIN (VALUES
    ('MALE',              'Male',               'Identifies as male.',                            'Select Male.',                           10),
    ('FEMALE',            'Female',             'Identifies as female.',                          'Select Female.',                         20),
    ('NON_BINARY',        'Non-Binary',         'Identifies outside the male/female binary.',     'Select Non-Binary.',                     30),
    ('PREFER_NOT_TO_SAY', 'Prefer not to say',  'Individual has chosen not to disclose gender.',  'Individual prefers not to disclose.',    40)
) AS v(code, name, description, tooltip, display_order)
WHERE rt.code = 'GENDER';


-- ===========================================================================
-- NCPDP D.0 TYPES  (external_system = 'NCPDP', external_version = 'D.0')
-- ===========================================================================

INSERT INTO reference_type (code, name, description, tooltip, external_system, external_version, display_order)
VALUES
    ('NCPDP_TRANSACTION_TYPE',
     'NCPDP Transaction Type',
     'NCPDP D.0 transaction type codes transmitted in the Header segment (field 455-EM). '
     'These codes identify the purpose of each pharmacy claim transmission.',
     'NCPDP D.0 transaction type — standard-mandated, not editable.',
     'NCPDP', 'D.0', 100),

    ('NCPDP_REJECT_CODE',
     'NCPDP Reject Code',
     'NCPDP D.0 reject reason codes returned by the payer in the Response Status segment '
     'when a claim is fully or partially rejected. Each code maps to a specific data element error.',
     'NCPDP D.0 payer reject code — standard-mandated, not editable.',
     'NCPDP', 'D.0', 110),

    ('NCPDP_RESPONSE_STATUS',
     'NCPDP Response Status',
     'Top-level response status code returned by the payer in the Response Header segment (field 112-AN). '
     'Indicates overall claim outcome: Approved, Partial, Rejected, or Deferred.',
     'NCPDP D.0 response status — standard-mandated, not editable.',
     'NCPDP', 'D.0', 120);


-- ---------------------------------------------------------------------------
-- NCPDP_TRANSACTION_TYPE values
-- ---------------------------------------------------------------------------
INSERT INTO reference_value
    (type_id, code, name, description, tooltip, category, metadata, display_order)
SELECT
    rt.id,
    v.code, v.name, v.description, v.tooltip, v.category, v.metadata::jsonb, v.display_order
FROM reference_type rt
CROSS JOIN (VALUES
    ('B1',
     'Billing / Claim',
     'Standard pharmacy billing claim submission to the payer.',
     'NCPDP D.0 — Transaction Type B1: Billing claim.',
     'Header',
     '{"ncpdpFieldId":"455-EM","ncpdpSegment":"Header","fieldFormat":"AN","fieldLength":2,"mandatory":true,"applicableTransactions":["B1"]}',
     10),

    ('B2',
     'Reversal',
     'Reversal of a previously adjudicated claim. Sent to undo a B1 billing transaction.',
     'NCPDP D.0 — Transaction Type B2: Reversal.',
     'Header',
     '{"ncpdpFieldId":"455-EM","ncpdpSegment":"Header","fieldFormat":"AN","fieldLength":2,"mandatory":true,"applicableTransactions":["B2"]}',
     20),

    ('B3',
     'Rebill',
     'Re-submission of a previously reversed or rejected claim with corrections.',
     'NCPDP D.0 — Transaction Type B3: Rebill.',
     'Header',
     '{"ncpdpFieldId":"455-EM","ncpdpSegment":"Header","fieldFormat":"AN","fieldLength":2,"mandatory":true,"applicableTransactions":["B3"]}',
     30),

    ('E1',
     'Eligibility Verification',
     'Real-time eligibility inquiry sent to the payer to confirm patient coverage before dispensing.',
     'NCPDP D.0 — Transaction Type E1: Eligibility Verification.',
     'Header',
     '{"ncpdpFieldId":"455-EM","ncpdpSegment":"Header","fieldFormat":"AN","fieldLength":2,"mandatory":true,"applicableTransactions":["E1"]}',
     40),

    ('P1',
     'Prior Authorization Request and Billing',
     'Combined prior authorisation request and billing submission.',
     'NCPDP D.0 — Transaction Type P1: Prior Auth + Billing.',
     'Header',
     '{"ncpdpFieldId":"455-EM","ncpdpSegment":"Header","fieldFormat":"AN","fieldLength":2,"mandatory":true,"applicableTransactions":["P1"]}',
     50),

    ('P4',
     'Prior Authorization Inquiry',
     'Inquiry to the payer to retrieve the status of a prior authorisation request.',
     'NCPDP D.0 — Transaction Type P4: Prior Auth Inquiry.',
     'Header',
     '{"ncpdpFieldId":"455-EM","ncpdpSegment":"Header","fieldFormat":"AN","fieldLength":2,"mandatory":true,"applicableTransactions":["P4"]}',
     60)
) AS v(code, name, description, tooltip, category, metadata, display_order)
WHERE rt.code = 'NCPDP_TRANSACTION_TYPE';


-- ---------------------------------------------------------------------------
-- NCPDP_REJECT_CODE values
-- ---------------------------------------------------------------------------
INSERT INTO reference_value
    (type_id, code, name, description, tooltip, category, metadata, display_order)
SELECT
    rt.id,
    v.code, v.name, v.description, v.tooltip, v.category, v.metadata::jsonb, v.display_order
FROM reference_type rt
CROSS JOIN (VALUES
    -- Bank / BIN
    ('07',
     'M/I BIN Number',
     'Missing or invalid BIN (Bank Identification Number) in the Insurance segment. '
     'Verify BIN on the patient insurance card.',
     'Reject 07: Check BIN number on insurance card.',
     'Bank/BIN',
     '{"ncpdpFieldId":"101-A1","ncpdpSegment":"Insurance","fieldFormat":"N","fieldLength":6,"mandatory":true,"applicableTransactions":["B1","B2","B3"]}',
     10),

    -- Header
    ('08',
     'M/I Version/Release Number',
     'Missing or invalid Version/Release Number in the Header segment. '
     'Ensure the transmission conforms to NCPDP D.0.',
     'Reject 08: Verify NCPDP version/release in header.',
     'Header',
     '{"ncpdpFieldId":"102-A2","ncpdpSegment":"Header","fieldFormat":"N","fieldLength":2,"mandatory":true,"applicableTransactions":["B1","B2","B3","E1"]}',
     20),

    ('09',
     'M/I Transaction Code',
     'Missing or invalid Transaction Code in the Header segment.',
     'Reject 09: Check transaction code in header.',
     'Header',
     '{"ncpdpFieldId":"103-A3","ncpdpSegment":"Header","fieldFormat":"AN","fieldLength":2,"mandatory":true,"applicableTransactions":["B1","B2","B3","E1"]}',
     30),

    -- Patient
    ('04',
     'M/I Processor Control Number',
     'Missing or invalid Processor Control Number provided by the payer/processor.',
     'Reject 04: Verify processor control number.',
     'Processor',
     '{"ncpdpFieldId":"104-A4","ncpdpSegment":"Insurance","fieldFormat":"AN","fieldLength":10,"mandatory":true,"applicableTransactions":["B1","B2"]}',
     40),

    -- Prescriber
    ('25',
     'M/I Prescriber ID',
     'Missing or invalid Prescriber ID (NPI or DEA) in the Prescriber segment.',
     'Reject 25: Verify prescriber NPI or DEA number.',
     'Prescriber',
     '{"ncpdpFieldId":"411-DB","ncpdpSegment":"Prescriber","fieldFormat":"AN","fieldLength":15,"mandatory":true,"applicableTransactions":["B1","B3"]}',
     50),

    -- Drug / Claim
    ('70',
     'Product/Service Not Covered',
     'The dispensed drug or service is not covered under the patient plan for the submitted date of service.',
     'Reject 70: Drug not covered — check formulary.',
     'Drug',
     '{"ncpdpFieldId":"407-D7","ncpdpSegment":"Claim","fieldFormat":"AN","fieldLength":19,"mandatory":false,"applicableTransactions":["B1","B3"]}',
     60),

    ('75',
     'Prior Authorization Required',
     'The drug requires prior authorisation from the payer before it can be dispensed.',
     'Reject 75: Prior auth required — submit a PA request.',
     'Authorization',
     '{"ncpdpFieldId":"461-EU","ncpdpSegment":"Claim","fieldFormat":"AN","fieldLength":11,"mandatory":false,"applicableTransactions":["B1","B3"]}',
     70),

    ('76',
     'Plan Limitations Exceeded',
     'Quantity or day supply exceeds plan limitations for the benefit period.',
     'Reject 76: Plan limits exceeded for this period.',
     'Claim',
     '{"ncpdpFieldId":"462-EV","ncpdpSegment":"Claim","fieldFormat":"AN","fieldLength":3,"mandatory":false,"applicableTransactions":["B1","B3"]}',
     80),

    -- Eligibility
    ('41',
     'Submit Bill to Other Processor or Primary Payer',
     'The patient has other insurance that must be billed first (coordination of benefits).',
     'Reject 41: Bill primary payer first.',
     'Eligibility',
     '{"ncpdpFieldId":"510-FA","ncpdpSegment":"Response","fieldFormat":"AN","fieldLength":2,"mandatory":false,"applicableTransactions":["B1"]}',
     90),

    ('60',
     'Refill Too Soon',
     'The prescription was submitted for refill too early; minimum days supply has not elapsed.',
     'Reject 60: Refill too soon — check days supply.',
     'Claim',
     '{"ncpdpFieldId":"510-FA","ncpdpSegment":"Response","fieldFormat":"AN","fieldLength":2,"mandatory":false,"applicableTransactions":["B1"]}',
     100)
) AS v(code, name, description, tooltip, category, metadata, display_order)
WHERE rt.code = 'NCPDP_REJECT_CODE';


-- ---------------------------------------------------------------------------
-- NCPDP_RESPONSE_STATUS values
-- ---------------------------------------------------------------------------
INSERT INTO reference_value
    (type_id, code, name, description, tooltip, category, metadata, display_order)
SELECT
    rt.id,
    v.code, v.name, v.description, v.tooltip, v.category, v.metadata::jsonb, v.display_order
FROM reference_type rt
CROSS JOIN (VALUES
    ('A',
     'Approved or Captured',
     'The claim was approved and adjudicated by the payer. Dispense the medication.',
     'Claim approved — safe to dispense.',
     'Approval',
     '{"colorCode":"#28a745","icon":"check-circle","badgeClass":"badge-success","ncpdpFieldId":"112-AN","ncpdpSegment":"Response Header"}',
     10),

    ('P',
     'Partial Approved',
     'The claim was partially approved. Payer approved a different quantity or days supply '
     'than submitted. Review the approved amounts before dispensing.',
     'Partial approval — review approved quantity.',
     'Approval',
     '{"colorCode":"#ffc107","icon":"check-circle-half","badgeClass":"badge-warning","ncpdpFieldId":"112-AN","ncpdpSegment":"Response Header"}',
     20),

    ('R',
     'Rejected',
     'The claim was rejected by the payer. Review the reject codes in the response '
     'and correct the submission before resubmitting.',
     'Claim rejected — check reject codes.',
     'Rejection',
     '{"colorCode":"#dc3545","icon":"x-circle","badgeClass":"badge-danger","ncpdpFieldId":"112-AN","ncpdpSegment":"Response Header"}',
     30),

    ('D',
     'Deferred',
     'The payer has deferred adjudication. This is typically used for real-time eligibility '
     'responses where a determination cannot be made immediately.',
     'Adjudication deferred — follow up with payer.',
     'Deferred',
     '{"colorCode":"#6c757d","icon":"clock","badgeClass":"badge-secondary","ncpdpFieldId":"112-AN","ncpdpSegment":"Response Header"}',
     40)
) AS v(code, name, description, tooltip, category, metadata, display_order)
WHERE rt.code = 'NCPDP_RESPONSE_STATUS';
