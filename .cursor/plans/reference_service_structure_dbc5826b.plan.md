---
name: Reference Service Structure
overview: Create the complete package structure for reference-service with stub files for every class across all phases — Phase 2 through 5 and future out-of-scope items — so the project layout is visible before any implementation begins.
todos:
  - id: create-exception-package
    content: "Create exception/ package: ErrorCode enum, BaseApplicationException, NotFoundException, BusinessException stubs"
    status: pending
  - id: create-filter-handler-model
    content: Create filter/CorrelationIdFilter, handler/GlobalExceptionHandler, model/ApiError stubs
    status: pending
  - id: create-controller-dto
    content: Create controller/ReferenceController, controller/AppErrorController, dto/CreateReferenceRequest, dto/ReferenceValueDto stubs
    status: pending
  - id: create-phase3-stubs
    content: Create entity/ReferenceType, entity/ReferenceValue, repository/*, service/ReferenceService stubs + db/migration SQL stubs
    status: pending
  - id: create-phase4-5-stubs
    content: Create config/AsyncConfig (Phase 4), metrics/ErrorMetricsHelper (Phase 5), application-prod.yaml, Dockerfile stubs
    status: pending
  - id: create-future-stubs
    content: Create security/AppAuthenticationEntryPoint, security/AppAccessDeniedHandler, client/CorrelationIdClientInterceptor future stubs
    status: pending
  - id: create-logback
    content: Create resources/logback-spring.xml with dev (console) and prod (JSON placeholder) Spring profiles
    status: pending
isProject: false
---

# Reference Service — Project Structure

## Full directory tree to create

```
reference-service/src/main/
├── java/com/siabotix/referenceservice/
│   │
│   ├── ReferenceServiceApplication.java         ← exists
│   │
│   ├── config/
│   │   └── AsyncConfig.java                     ← Phase 4 stub
│   │
│   ├── controller/
│   │   ├── ReferenceController.java             ← Phase 2 stub
│   │   └── AppErrorController.java              ← Phase 2 stub
│   │
│   ├── dto/
│   │   ├── CreateReferenceRequest.java          ← Phase 2/3 stub
│   │   └── ReferenceValueDto.java               ← Phase 2/3 stub
│   │
│   ├── entity/
│   │   ├── ReferenceType.java                   ← Phase 3 stub
│   │   └── ReferenceValue.java                  ← Phase 3 stub
│   │
│   ├── exception/
│   │   ├── ErrorCode.java                       ← Phase 2 stub
│   │   ├── BaseApplicationException.java        ← Phase 2 stub
│   │   ├── NotFoundException.java               ← Phase 2 stub
│   │   └── BusinessException.java               ← Phase 2 stub
│   │
│   ├── filter/
│   │   └── CorrelationIdFilter.java             ← Phase 2 stub
│   │
│   ├── handler/
│   │   └── GlobalExceptionHandler.java          ← Phase 2 stub
│   │
│   ├── metrics/
│   │   └── ErrorMetricsHelper.java              ← Phase 5 stub
│   │
│   ├── model/
│   │   └── ApiError.java                        ← Phase 2 stub
│   │
│   ├── repository/
│   │   ├── ReferenceTypeRepository.java         ← Phase 3 stub
│   │   └── ReferenceValueRepository.java        ← Phase 3 stub
│   │
│   ├── service/
│   │   └── ReferenceService.java                ← Phase 3 stub
│   │
│   ├── security/                                ← FUTURE (Spring Security)
│   │   ├── AppAuthenticationEntryPoint.java     ← future stub
│   │   └── AppAccessDeniedHandler.java          ← future stub
│   │
│   └── client/                                  ← FUTURE (Feign / RestClient)
│       └── CorrelationIdClientInterceptor.java  ← future stub
│
└── resources/
    ├── application.yaml                         ← exists
    ├── application-prod.yaml                    ← Phase 5 stub
    ├── logback-spring.xml                       ← Phase 2 stub
    └── db/migration/
        ├── V1__create_reference_tables.sql      ← Phase 3 stub
        └── V2__seed_reference_data.sql          ← Phase 3 stub
```

Also create at module root:

- `Dockerfile`  ← Phase 5 stub

---

## Stub file conventions

Every stub will have:

- Correct package declaration
- Class/interface/enum skeleton (no logic)
- Javadoc block with: **phase**, **purpose**, **key design rules**
- `// TODO (Phase X):` markers at method stubs
- Future stubs: `// FUTURE (Spring Security / Feign):` header comment with activation condition

---

## Phase tags per file

- **Phase 2** — `exception/`, `filter/`, `handler/`, `model/`, `controller/ReferenceController`, `controller/AppErrorController`, `dto/`, `logback-spring.xml`
- **Phase 3** — `entity/`, `repository/`, `service/`, `db/migration/`
- **Phase 4** — `config/AsyncConfig`
- **Phase 5** — `metrics/ErrorMetricsHelper`, `application-prod.yaml`, `Dockerfile`
- **Future** — `security/`, `client/`

