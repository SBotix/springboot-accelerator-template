---
name: Reference DB Schema Upgrade
overview: Replace the placeholder V1/V2 migrations and add a new V3 migration that delivers a production-ready reference data schema supporting both internal dropdowns and NCPDP transmission code lookups — with descriptions, tooltips, external standard tracking, category grouping, JSONB metadata, date-window logic, audit columns, views, functions, indexes, and triggers.
todos:
  - id: rewrite-v1
    content: Rewrite V1__create_reference_tables.sql — add external_system, external_version, category, external_code, description, tooltip, metadata JSONB, effective_from/to, audit columns on both tables
    status: completed
  - id: rewrite-v2
    content: Rewrite V2__seed_reference_data.sql — seed COUNTRY/STATUS/GENDER (internal) and NCPDP_TRANSACTION_TYPE, NCPDP_REJECT_CODE, NCPDP_RESPONSE_STATUS (external) types with realistic NCPDP codes and metadata
    status: completed
  - id: create-v3
    content: Create V3__views_functions_indexes.sql — updated_at trigger, v_active_reference_values, v_reference_lookup, fn_get_active_values(type_code), fn_get_active_values_by_system(system, type_code), all indexes including GIN for JSONB and category index
    status: completed
isProject: false
---

# Reference DB Schema Upgrade

## Why we can safely rewrite V1 and V2

Phase 3 DB auto-configuration is still excluded in `application.yml`, so Flyway has never run. V1 and V2 only contain `TODO` stubs — no checksums are locked in any database.

## Migration files

Three files, clean separation of concerns:

- `V1__create_reference_tables.sql` — table DDL only
- `V2__seed_reference_data.sql` — seed data only
- `V3__views_functions_indexes.sql` — views, functions, indexes, triggers

---

## ERD — Physical Tables

```mermaid
erDiagram
    reference_type {
        bigserial id PK
        varchar code UK "UNIQUE NOT NULL - internal key eg NCPDP_REJECT_CODE"
        varchar name "NOT NULL - display name"
        text description "long description for admin view"
        text tooltip "short UI tooltip - admin-editable"
        varchar external_system "NCPDP or HL7 or ICD10 or NULL for internal"
        varchar external_version "D.0 or SCRIPT_2017 or NULL for internal"
        boolean active "DEFAULT true"
        int display_order "DEFAULT 0"
        timestamptz created_at
        varchar created_by
        timestamptz updated_at
        varchar updated_by
    }

    reference_value {
        bigserial id PK
        bigint type_id FK
        varchar code "NOT NULL - value backend sends eg 07 or B1"
        varchar name "NOT NULL - short dropdown label"
        text description "full description for Angular detail or hover"
        text tooltip "per-value tooltip - admin-editable"
        varchar category "grouping within type eg Bank/BIN or Claim or Drug"
        varchar external_code "official standard code if differs from internal code"
        jsonb metadata "flexible extras - ISO codes or NCPDP field refs"
        int display_order "DEFAULT 0"
        boolean active "DEFAULT true"
        date effective_from "NULL = always visible"
        date effective_to "NULL = no expiry - use for NCPDP deprecations"
        timestamptz created_at
        varchar created_by
        timestamptz updated_at
        varchar updated_by
    }

    reference_type ||--o{ reference_value : "contains"
```

---

## ERD — Database Objects (V3)

```mermaid
erDiagram
    reference_type ||--o{ reference_value : "contains"

    v_active_reference_values {
        varchar type_code "from reference_type.code"
        varchar type_name "from reference_type.name"
        varchar type_tooltip "from reference_type.tooltip"
        varchar external_system "from reference_type"
        varchar external_version "from reference_type"
        bigint value_id "from reference_value.id"
        varchar code "from reference_value.code"
        varchar name "from reference_value.name"
        text description "from reference_value"
        text tooltip "from reference_value"
        varchar category "from reference_value"
        varchar external_code "from reference_value"
        jsonb metadata "from reference_value"
        int display_order "from reference_value"
        date effective_from "from reference_value"
        date effective_to "from reference_value"
    }

    v_reference_lookup {
        varchar type_code
        varchar type_name
        varchar external_system
        varchar external_version
        bigint id
        varchar code
        varchar name
        text description
        text tooltip
        varchar category
        varchar external_code
        jsonb metadata
        int display_order
    }

    reference_type ||--o{ v_active_reference_values : "filtered by active + date window"
    reference_value ||--o{ v_active_reference_values : "filtered by active + date window"
    reference_type ||--o{ v_reference_lookup : "flattened for Angular bulk-init"
    reference_value ||--o{ v_reference_lookup : "flattened for Angular bulk-init"
```

---

## Data Flow — Internal vs NCPDP use cases

```mermaid
flowchart TD
    subgraph angular [Angular Frontend]
        dropdown["Dropdown component\n(COUNTRY, GENDER, STATUS)"]
        rxField["Transmission field\n(Reject code, Response status)"]
        tooltip_ui["Tooltip overlay\n(admin-editable)"]
    end

    subgraph api [Spring Boot API]
        getByType["GET /reference/{typeCode}\nfn_get_active_values()"]
        getBySystem["GET /reference/ncpdp/{typeCode}\nfn_get_active_values_by_system()"]
    end

    subgraph db [PostgreSQL]
        rt["reference_type\nexternal_system = NULL\neg COUNTRY, STATUS, GENDER"]
        rt_ncpdp["reference_type\nexternal_system = NCPDP\neg NCPDP_REJECT_CODE"]
        rv_internal["reference_value\ncode + name + description\n+ metadata JSON"]
        rv_ncpdp["reference_value\ncode=07  name=M/I BIN Number\ncategory=Bank/BIN\nmetadata={ncpdpFieldId,segment}"]
        view_active["v_active_reference_values\nactive=true AND date window OK"]
    end

    dropdown -->|"typeCode=COUNTRY"| getByType
    rxField -->|"typeCode=NCPDP_REJECT_CODE"| getBySystem
    tooltip_ui -->|"reads tooltip column"| getByType

    getByType --> view_active
    getBySystem --> view_active
    view_active --> rt
    view_active --> rt_ncpdp
    rt --> rv_internal
    rt_ncpdp --> rv_ncpdp
```

---

## NCPDP context

NCPDP (National Council for Prescription Drug Programs) is the pharmacy transmission standard. A backend pharmacy engine sends a raw code (e.g. reject code `"07"`, transaction type `"B1"`) in its response. The Angular frontend needs to resolve that raw code to a human-readable label and description without hardcoding any NCPDP knowledge in the UI.

The reference tables serve as the universal code→description lookup for both internal dropdowns (COUNTRY, STATUS) and external standard codes (NCPDP, HL7, ICD-10). The schema must distinguish internal codes from externally-mandated ones so that:

- The Angular dropdown knows which codes come from NCPDP standard D.0 and should not be edited by the admin
- The API can filter by external system for transmission lookups
- Version-specific code sets can coexist (D.0 reject code 70 vs legacy 5.1 reject code equivalents)

---

## V1 — Table DDL

### `reference_type` — full column list

```
reference_type
├── id               BIGSERIAL PK
├── code             VARCHAR(50) UNIQUE NOT NULL     — internal key (e.g. NCPDP_REJECT_CODE)
├── name             VARCHAR(255) NOT NULL           — display name (e.g. "NCPDP Reject Code")
├── description      TEXT                            — admin/tooltip long description
├── tooltip          TEXT                            — short UI tooltip (admin-editable)
├── external_system  VARCHAR(50)                     — 'NCPDP' | 'HL7' | 'ICD10' | NULL=internal
├── external_version VARCHAR(20)                     — 'D.0' | 'SCRIPT_2017' | NULL=internal
├── active           BOOLEAN NOT NULL DEFAULT true
├── display_order    INT NOT NULL DEFAULT 0
├── created_at       TIMESTAMPTZ NOT NULL DEFAULT now()
├── created_by       VARCHAR(100) NOT NULL DEFAULT 'system'
├── updated_at       TIMESTAMPTZ NOT NULL DEFAULT now()
└── updated_by       VARCHAR(100) NOT NULL DEFAULT 'system'
```

`external_system` + `external_version` pair identifies which published standard owns the code values in this type. `NULL` = internally defined (COUNTRY, STATUS, GENDER). This also acts as a guard — the Angular admin UI can disable editing of values for types where `external_system IS NOT NULL`.

### `reference_value` — full column list

```
reference_value
├── id             BIGSERIAL PK
├── type_id        BIGINT FK → reference_type(id)
├── code           VARCHAR(50) NOT NULL             — the value backend sends (e.g. "07", "B1")
├── name           VARCHAR(255) NOT NULL            — short dropdown label (e.g. "M/I BIN Number")
├── description    TEXT                             — full description shown in Angular detail/hover
├── tooltip        TEXT                             — per-value tooltip (admin-editable)
├── category       VARCHAR(100)                     — grouping within a type
│                                                     NCPDP reject: "Bank/BIN" | "Claim" | "Drug"
│                                                     COUNTRY: "Pacific" | "Europe" | "Americas"
├── external_code  VARCHAR(100)                     — official code from the standard if it differs
│                                                     from internal `code` (nullable, usually same)
├── metadata       JSONB                            — type-specific extras (see NCPDP example below)
├── display_order  INT NOT NULL DEFAULT 0
├── active         BOOLEAN NOT NULL DEFAULT true
├── effective_from DATE                             — NULL = always visible
├── effective_to   DATE                             — NULL = no expiry; use for NCPDP code deprecations
├── created_at     TIMESTAMPTZ NOT NULL DEFAULT now()
├── created_by     VARCHAR(100) NOT NULL DEFAULT 'system'
├── updated_at     TIMESTAMPTZ NOT NULL DEFAULT now()
└── updated_by     VARCHAR(100) NOT NULL DEFAULT 'system'
CONSTRAINT uq_reference_value_type_code UNIQUE (type_id, code)
```

`**category**` — queryable column (not just JSON key) because Angular will want to render reject codes grouped by segment (e.g. "Claim Errors", "Drug Errors") using a single DB round-trip.

`**external_code**` — rare, but needed when the NCPDP official code is `"07"` and our internal normalised key is `"REJECT_BIN"`. Usually they are the same; the column stays `NULL` when identical.

`**metadata` JSONB — NCPDP example:**

```json
{
  "ncpdpFieldId":  "101-A1",
  "ncpdpSegment":  "Insurance",
  "fieldFormat":   "N",
  "fieldLength":   6,
  "mandatory":     true,
  "applicableTransactions": ["B1", "B2", "B3"]
}
```

`**metadata` JSONB — internal COUNTRY example:**

```json
{
  "isoAlpha2":   "AU",
  "isoAlpha3":   "AUS",
  "callingCode": "+61",
  "currency":    "AUD"
}
```

---

## V2 — Seed Data

### Internal types


| Type code | Values                                 | metadata highlight                |
| --------- | -------------------------------------- | --------------------------------- |
| `COUNTRY` | AUS, NZL, GBR, USA                     | ISO codes, calling code, currency |
| `STATUS`  | ACTIVE, INACTIVE, PENDING              | `colorCode`, `icon`               |
| `GENDER`  | MALE, FEMALE, OTHER, PREFER_NOT_TO_SAY | simple labels                     |


One `COUNTRY` value will have `effective_from`/`effective_to` set to demonstrate date-window logic.

### NCPDP types (`external_system='NCPDP'`, `external_version='D.0'`)

`**NCPDP_TRANSACTION_TYPE**` — transaction codes sent in the Header segment


| code | name                     | category | metadata                                                                               |
| ---- | ------------------------ | -------- | -------------------------------------------------------------------------------------- |
| `B1` | Billing / Claim          | Header   | `{"ncpdpFieldId":"455-EM","ncpdpSegment":"Header","fieldFormat":"AN","fieldLength":2}` |
| `B2` | Reversal                 | Header   | same field ref                                                                         |
| `B3` | Rebill                   | Header   | same field ref                                                                         |
| `E1` | Eligibility Verification | Header   | same field ref                                                                         |


`**NCPDP_REJECT_CODE**` — codes returned by the payer when a claim is rejected


| code | name                        | category      | metadata                                                                                    |
| ---- | --------------------------- | ------------- | ------------------------------------------------------------------------------------------- |
| `07` | M/I BIN Number              | Bank/BIN      | `{"ncpdpFieldId":"101-A1","ncpdpSegment":"Insurance","fieldFormat":"N","fieldLength":6}`    |
| `08` | M/I Version/Release Number  | Header        | `{"ncpdpFieldId":"102-A2","ncpdpSegment":"Header","fieldFormat":"N","fieldLength":2}`       |
| `25` | M/I Prescriber ID           | Prescriber    | `{"ncpdpFieldId":"411-DB","ncpdpSegment":"Prescriber","fieldFormat":"AN","fieldLength":15}` |
| `70` | Product/Service Not Covered | Drug          | `{"ncpdpFieldId":"407-D7","ncpdpSegment":"Claim","fieldFormat":"AN","fieldLength":19}`      |
| `75` | Prior Auth Required         | Authorization | `{"ncpdpFieldId":"461-EU","ncpdpSegment":"Claim","fieldFormat":"AN","fieldLength":11}`      |


`**NCPDP_RESPONSE_STATUS**` — top-level response status from payer


| code | name                 | category  | metadata                                                |
| ---- | -------------------- | --------- | ------------------------------------------------------- |
| `A`  | Approved or Captured | Approval  | `{"colorCode":"#28a745","icon":"check-circle"}`         |
| `P`  | Partial Approved     | Approval  | `{"colorCode":"#ffc107","icon":"check-circle-partial"}` |
| `R`  | Rejected             | Rejection | `{"colorCode":"#dc3545","icon":"x-circle"}`             |
| `D`  | Deferred             | Deferred  | `{"colorCode":"#6c757d","icon":"clock"}`                |


---

## V3 — Views, Functions, Indexes, Triggers

### Trigger

```sql
fn_set_updated_at()  — BEFORE UPDATE on both tables
-- Prevents Java layer from needing to manage updated_at manually
```

### Views

`**v_active_reference_values**` — filtered to active + in date window, used by the standard API

```sql
WHERE rv.active = true
  AND rt.active = true
  AND (rv.effective_from IS NULL OR rv.effective_from <= CURRENT_DATE)
  AND (rv.effective_to   IS NULL OR rv.effective_to   >= CURRENT_DATE)
```

`**v_reference_lookup**` — same filter but flattened for the Angular bulk-init endpoint; includes all new columns (`external_system`, `external_version`, `category`, `external_code`, `metadata`) ordered by `display_order`

### Functions

```sql
fn_get_active_values(p_type_code VARCHAR)
-- Lookup by internal type code — used for standard reference API calls
-- e.g. GET /reference/COUNTRY

fn_get_active_values_by_system(p_external_system VARCHAR, p_type_code VARCHAR)
-- Lookup scoped to an external standard — used for NCPDP transmission lookups
-- e.g. fn_get_active_values_by_system('NCPDP', 'NCPDP_REJECT_CODE')
-- Guards against accidentally querying internal types with an external-system context
```

### Indexes


| Index                     | Column(s)                             | Purpose                                             |
| ------------------------- | ------------------------------------- | --------------------------------------------------- |
| `idx_rv_type_active`      | `(type_id, active)`                   | existing — primary filter                           |
| `idx_rv_effective_window` | `(effective_from, effective_to)`      | date window range scans; NCPDP version deprecations |
| `idx_rv_code`             | `(code)`                              | single-code lookups from transmission engine        |
| `idx_rv_category`         | `(type_id, category)`                 | Angular grouped-dropdown queries                    |
| `idx_rv_external_code`    | `(external_code)`                     | lookup when external code differs from internal     |
| `idx_rv_metadata_gin`     | `metadata` GIN                        | JSONB containment queries (`@>`)                    |
| `idx_rt_code`             | `(code)`                              | type lookup by code                                 |
| `idx_rt_external_system`  | `(external_system, external_version)` | filter all types belonging to NCPDP D.0             |
| `idx_rt_active_order`     | `(active, display_order)`             | active types ordered for UI selector                |


---

## Files changed

- `[reference-service/src/main/resources/db/migration/V1__create_reference_tables.sql](reference-service/src/main/resources/db/migration/V1__create_reference_tables.sql)` — full rewrite
- `[reference-service/src/main/resources/db/migration/V2__seed_reference_data.sql](reference-service/src/main/resources/db/migration/V2__seed_reference_data.sql)` — full rewrite
- `[reference-service/src/main/resources/db/migration/V3__views_functions_indexes.sql](reference-service/src/main/resources/db/migration/V3__views_functions_indexes.sql)` — new file

