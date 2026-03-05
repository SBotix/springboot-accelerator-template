---
name: Spring Boot Accelerator Plan
overview: Build a production-mimicking Spring Boot microservice ecosystem with full observability, PostgreSQL + Caffeine caching, MongoDB audit, and a reusable AOP audit library — all wired together in a Docker Compose cluster.
todos:
  - id: phase1-docker
    content: "Phase 1: Create docker-compose.yml and all config files for Postgres, MongoDB, OTel Collector, Tempo, Loki, Prometheus, Grafana with provisioning"
    status: completed
  - id: phase2-service
    content: "Phase 2: Scaffold reference-service Spring Boot project with GET/POST endpoints and GlobalExceptionHandler ControllerAdvice"
    status: completed
  - id: phase5-otel
    content: "Phase 5: Add OTel Java agent to Dockerfile, configure env vars for Tempo/Loki/Prometheus, provision Grafana dashboards"
    status: completed
  - id: phase3-db
    content: "Phase 3: PostgreSQL + Flyway migrations (4 tables), 14-endpoint API, Caffeine caching, OWASP access logging"
    status: completed
  - id: phase6a-security
    content: "Phase 6a: JWT security foundation, IAM authorization filter with Feign client, FAIL_CLOSED, mock IAM, Postman collection"
    status: completed
  - id: phase4-audit-lib
    content: "Phase 4: Build audit-library Gradle module with @AuditCapture annotation, AuditAspect (AOP), AuditRecord MongoDB document, and Spring Boot auto-configuration"
    status: pending
  - id: phase6b-opa
    content: "Phase 6b: OPA + External Authorization Service + Redis authorization cache + Resilience4j circuit breaker"
    status: pending
isProject: false
---

# Spring Boot Microservice Accelerator — Implementation Plan

## Architecture Overview

```mermaid
flowchart TD
    client[HTTP Client]

    subgraph docker [Docker Compose Cluster]
        subgraph appLayer [Application Layer]
            refService["reference-service\n(Spring Boot)"]
            auditLib["audit-library\n(Gradle JAR)"]
        end

        subgraph dataLayer [Data Layer]
            postgres[(PostgreSQL\nFlyway)]
            mongo[(MongoDB\nAudit Records)]
            caffeine["Caffeine Cache\nin-process"]
        end

        subgraph obsLayer [Observability Stack]
            otelAgent["OTel Java Agent\nzero-code"]
            otelCollector["OTel Collector"]
            tempo[Tempo\nTraces]
            loki[Loki\nLogs]
            prometheus[Prometheus\nMetrics]
            grafana[Grafana\nDashboards]
        end
    end

    client -->|REST| refService
    refService --> auditLib
    auditLib -->|writes| mongo
    refService -->|reads| caffeine
    caffeine -->|miss| postgres
    refService --> otelAgent
    otelAgent -->|"OTLP traces+logs"| otelCollector
    otelCollector -->|traces| tempo
    otelCollector -->|logs| loki
    refService -->|"/actuator/prometheus scrape"| prometheus
    otelCollector -->|"collector-internal metrics"| prometheus
    tempo --> grafana
    loki --> grafana
    prometheus --> grafana
```



---

## Project Structure

```
accelerators/
├── settings.gradle.kts                     (multi-project root: includes audit-library, reference-service)
├── build.gradle.kts                        (root build conventions)
├── docker-config/
│   ├── docker-compose.yml
│   ├── otel-collector-config.yaml
│   ├── prometheus.yml
│   ├── tempo-config.yaml
│   ├── loki-config.yaml
│   └── grafana/
│       └── provisioning/
│           ├── datasources/                (auto-wired datasources)
│           └── dashboards/                 (pre-built JSON dashboards)
├── audit-library/                          (reusable Gradle JAR module)
│   └── build.gradle.kts
└── reference-service/                      (Spring Boot app)
    └── build.gradle.kts
```

---

## Phase 1 — Docker Compose Infrastructure

**Goal:** Spin up all backing services locally to mimic a real cluster.

**Services in `docker-config/docker-compose.yml`:**

- `postgres` — PostgreSQL 16, port 5432, volume-mounted data dir
- `mongodb` — MongoDB 7, port 27017, volume-mounted
- `redis` — Redis 7.2 (Alpine), port 6379, password-protected, volume-mounted; available for Caffeine → Redis swap in Phase 3
- `pgadmin` — pgAdmin 4, port 5050, browser-based PostgreSQL UI; auto-connects to `postgres` service
- `mongo-express` — port 8081, browser-based MongoDB UI; auto-connects to `mongodb` service
- `redisinsight` — Redis/RedisInsight 2.50, port 5540, browser-based Redis UI; auto-connects to `redis` service
- `otel-collector` — OpenTelemetry Collector (contrib image), receives OTLP gRPC/HTTP; fans out traces → Tempo, logs → Loki; also exposes its own internal metrics at `:8889` for Prometheus to scrape (app metrics do NOT flow through the collector)
- `tempo` — Grafana Tempo, port 3200 (HTTP) + 4317 (OTLP gRPC)
- `loki` — Grafana Loki, port 3100, receives log streams from OTel Collector
- `prometheus` — scrapes `/actuator/prometheus` from reference-service, port 9090
- `grafana` — port 3000, provisioned with all datasources and dashboards

**Key config files (all under `docker-config/`):**

- `otel-collector-config.yaml` — receivers: `otlp`, exporters: `otlp/tempo` (traces), `loki` (logs), `prometheus` (collector-internal metrics only at `:8889`)
- `tempo-config.yaml` — storage: local, trace retention 24h
- `loki-config.yaml` — filesystem storage, single-binary mode
- `prometheus.yml` — static scrape target `reference-service:8080`
- `grafana/provisioning/datasources/` — YAML files auto-registering Tempo, Loki, Prometheus

---

## Phase 2 — Spring Boot Service Foundation

**Goal:** Bare-bones service with endpoints and global error handling.

### Step 1 — Generate the project (choose one option)

Use the same configuration and dependency list regardless of which option you choose:


| Field       | Value                                 |
| ----------- | ------------------------------------- |
| Project     | Gradle - Kotlin                       |
| Language    | Java                                  |
| Spring Boot | 3.5.11 (latest stable as of Feb 2026) |
| Group       | `com.siabotix`                        |
| Artifact    | `reference-service`                   |
| Packaging   | Jar                                   |
| Java        | 21                                    |


**Dependencies to add:**

- `Spring Web` — REST API support
- `Spring Boot Actuator` — health, metrics, `/actuator/prometheus` endpoint
- `Micrometer Prometheus Registry` (`micrometer-registry-prometheus`, `runtimeOnly`) — registers the `/actuator/prometheus` scrape endpoint; not available on Initializr as a named dep, add manually to `build.gradle.kts`
- `Validation` — `@Valid`, `@NotBlank` etc. on request bodies
- `Lombok` — boilerplate reduction
- `Spring Data JPA` — ORM layer (added now, wired in Phase 3)
- `PostgreSQL Driver` — JDBC driver (added now, wired in Phase 3)
- `Flyway Migration` — DB versioning (added now, wired in Phase 3)
- `Spring cache abstraction` — `@Cacheable` support (added now, wired in Phase 3)
- `Spring Data Redis (Access+Driver)` — Redis client (added now, available for Caffeine → Redis swap in Phase 3)
- `Spring Data MongoDB` — MongoDB repository support (needed by audit library in Phase 4)

---

#### Option A — `start.spring.io` (web, any IDE)

1. Visit `https://start.spring.io`, fill in the fields above, add all dependencies, click **Generate**
2. Make sure **Gradle - Kotlin** is selected (not Gradle - Groovy) — Kotlin DSL is the default and is type-safe
3. Extract the downloaded zip into `accelerators/reference-service/`
4. Delete the nested `reference-service/settings.gradle.kts` that was generated — only the root one should exist in a multi-project build

#### Option B — IntelliJ IDEA Ultimate (recommended if already open in IntelliJ)

Faster — creates the module directly inside the existing workspace with no file moving:

1. Open the `accelerators/` workspace in IntelliJ Ultimate
2. **File → New → Module**
3. Select **Spring Initializr** from the left panel
4. Fill in the same fields from the table above; set **Module SDK** to Java 21; ensure **Gradle - Kotlin** is selected
5. Add all the same dependencies on the next screen
6. Set the module location to `accelerators/reference-service/` and click **Finish**
7. IntelliJ creates the module and runs Gradle sync automatically
8. If IntelliJ generated a `settings.gradle.kts` inside `reference-service/`, delete it — only the root one is needed
9. Verify the root `settings.gradle.kts` includes `reference-service` (IntelliJ usually adds it; add manually if not)

> **Note — if Initializr generated `build.gradle` (Groovy DSL) by mistake:** delete it and replace with `build.gradle.kts` using Kotlin DSL. The root `settings.gradle.kts` is already Kotlin; mixing DSLs within a project is inconsistent.

---

### Step 2 — Wire into multi-project root

Update the root `settings.gradle.kts` at `accelerators/` (skip if IntelliJ already added it):

```kotlin
rootProject.name = "accelerators"
include("reference-service", "audit-library")
```

### Step 3 — Add missing dependencies manually

Two dependencies are not available on Initializr; add them directly to `reference-service/build.gradle.kts`:

```kotlin
// Caffeine — in-process cache provider
implementation("com.github.ben-manes.caffeine:caffeine")
// Redis client — available now, used in Phase 3 if swapping from Caffeine
implementation("org.springframework.boot:spring-boot-starter-data-redis")
```

**Two REST endpoints:**


| Method | Path                       | Description                                                 |
| ------ | -------------------------- | ----------------------------------------------------------- |
| GET    | `/api/v1/reference/{type}` | Returns reference values by type (e.g. `COUNTRY`, `STATUS`) |
| POST   | `/api/v1/reference`        | Creates a new reference value                               |


**Error Handling Infrastructure (Phase 2 — full enterprise spec):**

Package layout under `com.siabotix.referenceservice`:

```
exception/   — ErrorCode, BaseApplicationException, NotFoundException, BusinessException, DownstreamException (stub)
model/       — ApiError (standard response shape)
filter/      — CorrelationIdFilter
handler/     — GlobalExceptionHandler
controller/  — AppErrorController (fallback)
config/      — AsyncConfig (Phase 4 stub), FeignConfig (FUTURE stub)
client/      — CorrelationIdFeignInterceptor, FeignErrorDecoder (FUTURE stubs)
security/    — AppAuthenticationEntryPoint, AppAccessDeniedHandler (FUTURE stubs)
```

`**ErrorCode` enum** — central registry with HTTP status + internal code per category:

- `ERR_1xxx` — Business rule violations (422/409)
- `ERR_2xxx` — Not found (404)
- `ERR_3xxx` — Validation (400)
- `ERR_4xxx` — Auth / Authz (401/403) — slots reserved for future Spring Security
- `ERR_5xxx` — Infrastructure: DB, cache, downstream (500/502/503/504)

**Exception hierarchy:**

- `BaseApplicationException` (abstract) — carries `ErrorCode`, client-safe message, metadata map; fluent `.withMeta(key, value)` builder; metadata is logged but never sent to client
- `NotFoundException` — 404; factory methods `forEntity(name, id)` and `forField(name, field, value)`
- `BusinessException` — 422/409 for all domain rule violations
- `DownstreamException` — 502/503/504; stub only until Feign client is added

`**ApiError` model** — immutable record with 9 fields:

- Always present: `timestamp` (ISO-8601 UTC), `status`, `error`, `code` (e.g. `ERR_2001`), `message` (client-safe), `path`, `correlationId`
- Conditional: `clientRefId` (omitted entirely — not null — when `X-Client-Ref-ID` header absent), `fieldErrors` (omitted when not validation error), `retryable` (only for transient failures)

`**CorrelationIdFilter`** (`OncePerRequestFilter`):

- Resolve `X-Correlation-ID`: read from header → fallback to `X-Request-ID` → generate UUID v4
- Read `X-Client-Ref-ID` as-is (pass-through only, never generated server-side)
- Set both in `MDC` (`correlationId`, `clientRefId`) and as request attributes
- Echo `X-Correlation-ID` in the response header on every response (success and error)
- Clear both MDC values in `finally` block to prevent thread pool leakage

`**GlobalExceptionHandler`** — `@RestControllerAdvice(basePackages = "com.siabotix.referenceservice")`:

- Scoped to exclude Spring Actuator controllers — prevents intercepting `/actuator/prometheus`, `/actuator/health`
- Extends `ResponseEntityExceptionHandler`
- Explicit `@ExceptionHandler` for: `NotFoundException` (404), `BusinessException` (422/409), `ConstraintViolationException` (400 + `fieldErrors`), `MethodArgumentTypeMismatchException` (400 — **dangerous**: default Spring behaviour returns 500 for wrong path variable type**)
- Overrides: `handleMethodArgumentNotValid` (400 + `fieldErrors`), `handleHttpMessageNotReadable` (400), `handleMissingServletRequestParameter` (400), `handleHttpRequestMethodNotSupported` (405), `handleHttpMediaTypeNotSupported` (415)
- Catch-all `Exception` (500, full stack trace at ERROR level only)
- All handlers read `correlationId` and `clientRefId` from **request attributes** (not MDC) for reliability in edge cases

`**AppErrorController`** — implements Spring Boot's `ErrorController`:

- Final safety net for errors that bypass `@RestControllerAdvice` (e.g. no handler found, 404 from servlet container before dispatcher)
- Returns standard `ApiError` with 404 or 500

`**logback-spring.xml`**:

- `dev` Spring profile — human-readable console: `[timestamp] [correlationId] [clientRefId] LEVEL logger - message`
- `prod` Spring profile — Logstash JSON encoder (placeholder; activated in Phase 5 via `SPRING_PROFILES_ACTIVE=prod`)

`**application.yml` for Phase 2 (full content):**

```yaml
server:
  port: 8080

management:
  endpoints:
    web:
      exposure:
        include: health,info,prometheus,metrics
  prometheus:
    metrics:
      export:
        enabled: true   # Spring Boot 3.x property path (replaces 2.x management.metrics.export.prometheus)

spring:
  # Phase 2: DB and MongoDB deps are on the classpath but not yet configured.
  # Exclude their auto-configurations so the app starts cleanly.
  # Remove each exclusion in the phase where it is wired in.
  autoconfigure:
    exclude:
      - org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration
      - org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration
      - org.springframework.boot.autoconfigure.data.mongo.MongoDataAutoConfiguration
      - org.springframework.boot.autoconfigure.mongo.MongoAutoConfiguration
      - org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration
      - org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration
      - org.springframework.boot.autoconfigure.data.redis.RedisRepositoriesAutoConfiguration
```

**Removal schedule for autoconfigure exclusions:**

- Phase 3 — remove `DataSource`, `HibernateJpa`, and `Flyway` exclusions when DB config is added; remove `Redis` exclusions if switching from Caffeine to Redis in this phase
- Phase 4 — remove `Mongo` exclusions when MongoDB URI is added for audit library

---

## Phase 3 — PostgreSQL + Flyway + Caffeine Caching

**Goal:** Replace the Phase 2 in-memory stub with real DB-backed reads/writes and fast in-process Caffeine caching.

All dependencies for this phase (`spring-boot-starter-data-jpa`, `postgresql`, `flyway-core`, `spring-boot-starter-cache`, `com.github.ben-manes.caffeine:caffeine`) are already on the classpath from Phase 2. This phase is purely configuration and code.

Detailed step-by-step implementation is in the separate plan: `phase3_implementation_plan_<id>.plan.md`

---

### Config unlock — `application.yaml`

Remove three exclusions added in Phase 2:

```yaml
# Delete these from spring.autoconfigure.exclude:
- org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration
- org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration
- org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration
```

Add datasource + JPA + Flyway + cache config (use env-var fallback so Docker env vars override without a separate profile):

```yaml
spring:
  datasource:
    url: ${SPRING_DATASOURCE_URL:jdbc:postgresql://localhost:5432/referencedb}
    username: ${SPRING_DATASOURCE_USERNAME:postgres}
    password: ${SPRING_DATASOURCE_PASSWORD:${POSTGRES_PASSWORD}}
  jpa:
    hibernate:
      ddl-auto: validate        # Flyway owns the schema; JPA only validates
    show-sql: false
    open-in-view: false         # prevent lazy-load anti-pattern
  flyway:
    enabled: true
    locations: classpath:db/migration
  cache:
    type: caffeine
    caffeine:
      spec: maximumSize=500,expireAfterWrite=10m
```

---

### Flyway Migrations

Three migrations run in order on startup:


| File                              | Purpose                                                             |
| --------------------------------- | ------------------------------------------------------------------- |
| `V1__create_reference_tables.sql` | Creates `reference_type` and `reference_value` with full column set |
| `V2__seed_reference_data.sql`     | Seeds internal types (COUNTRY, STATUS, GENDER) and NCPDP D.0 types  |
| `V3__views_functions_indexes.sql` | Creates views, lookup functions, indexes, and `updated_at` trigger  |


`**reference_type` columns:** `id`, `code` (UNIQUE), `name`, `description`, `tooltip`, `external_system`, `external_version`, `active`, `display_order`, audit (`created_at/by`, `updated_at/by`)

`**reference_value` columns:** `id`, `type_id` (FK), `code`, `name`, `description`, `tooltip`, `category`, `external_code`, `metadata` (JSONB), `display_order`, `active`, `effective_from` (DATE), `effective_to` (DATE), audit columns

The `updated_at` column is maintained automatically by a DB trigger (`fn_set_updated_at`) — the Java layer never sets it.

---

### JPA Entities

Both entities updated to mirror every V1 column:

`**ReferenceType`** — maps `reference_type` (all 14 columns). `updatedAt` is `insertable=false, updatable=false` because the DB trigger owns it.

`**ReferenceValue`** — maps `reference_value` (all 17 columns). `metadata` mapped as `Map<String, Object>` using Hibernate 6 native JSON support:

```java
@JdbcTypeCode(SqlTypes.JSON)
@Column(columnDefinition = "jsonb")
private Map<String, Object> metadata;
```

`effectiveFrom` / `effectiveTo` mapped as `LocalDate`.

---

### Repositories

`**ReferenceValueRepository**` — replaces the derived query with a JPQL `@Query` to include date-window filtering (derived queries cannot express `IS NULL OR field <= CURRENT_DATE`):

```java
@Query("""
    SELECT rv FROM ReferenceValue rv JOIN rv.type rt
    WHERE rt.code = :typeCode
      AND rv.active = true AND rt.active = true
      AND (rv.effectiveFrom IS NULL OR rv.effectiveFrom <= CURRENT_DATE)
      AND (rv.effectiveTo   IS NULL OR rv.effectiveTo   >= CURRENT_DATE)
    ORDER BY rv.displayOrder, rv.code
""")
List<ReferenceValue> findActiveByTypeCode(@Param("typeCode") String typeCode);
```

`**ReferenceTypeRepository**` — `findByCode(String code)` and `existsByCode(String code)` (unchanged interface, stub removed).

---

### DTOs

`**ReferenceValueDto**` — extended record to expose new fields for Angular:
`id`, `typeCode`, `code`, `name`, `description`, `tooltip`, `category`, `externalCode`, `metadata`, `displayOrder`, `active`

`**CreateReferenceRequest**` — extended with optional new fields:
`description`, `tooltip`, `category`, `metadata` (as `Map<String, Object>`)

---

### Service — Replace Stub

`ReferenceService` stub replaced with real DB calls:

- `getByType(typeCode)` → `referenceValueRepository.findActiveByTypeCode(typeCode)` → map to DTO list. Throws `NotFoundException` if the type doesn't exist.
- `create(request)` → validate type exists → check duplicate with `existsByType_CodeAndCode` → save `ReferenceValue` → evict cache → return DTO.

`@Cacheable("referenceValues")` and `@CacheEvict` annotations remain unchanged.

---

### Caching — Caffeine

No `CacheManager` bean needed. Spring Boot auto-configures Caffeine from `spring.cache.caffeine.spec`.

**Redis migration path** (zero Java code changes):

1. Remove Redis exclusions from `spring.autoconfigure.exclude`
2. Swap cache block:

```yaml
spring:
  cache:
    type: redis
  data:
    redis:
      host: ${SPRING_DATA_REDIS_HOST:localhost}
      port: 6379
      password: ${REDIS_PASSWORD}
```

> Redis is already running in Docker at `localhost:6379`. Use RedisInsight at `http://localhost:5540` to inspect cached keys.

---

### Error Handling additions for Phase 3

DB layer — wrap at the service boundary:

- `DataIntegrityViolationException` → `BusinessException(ErrorCode.DUPLICATE_RESOURCE)` → 409
- `OptimisticLockingFailureException` → `BusinessException` with `retryable: true`
- `TransactionSystemException` → 500, log at ERROR with full stack trace
- Always `findById()` + explicit `Optional` → `NotFoundException`; never `getById()`

Cache layer — treat as optimisation, never source of truth:

- Cache miss: not an error; fetch from DB, repopulate, log at DEBUG
- Cache failure: catch `RuntimeException`, log at WARN, degrade gracefully to DB; never propagate to client

---

## Phase 4 — Reusable Audit Library (AOP + MongoDB)

**Goal:** Self-contained Gradle JAR that any microservice can import to get automatic API audit capture.

**First step — remove the MongoDB autoconfigure exclusions from `reference-service/application.yml`** added in Phase 2, and add the actual MongoDB URI:

```yaml
# Remove these two lines from spring.autoconfigure.exclude (or remove the exclude block entirely if empty):
- org.springframework.boot.autoconfigure.data.mongo.MongoDataAutoConfiguration
- org.springframework.boot.autoconfigure.mongo.MongoAutoConfiguration

# Add MongoDB connection:
spring:
  data:
    mongodb:
      uri: mongodb://root:${MONGO_ROOT_PASSWORD}@localhost:27017/auditdb?authSource=admin
```

**Library module: `audit-library`** — created from scratch by the agent (not via `start.spring.io`, which only supports Boot apps, not plain library modules).

`**audit-library/build.gradle.kts` key dependencies:** `spring-boot-starter-aop` (includes spring-aop + AopAutoConfiguration), `spring-boot-starter-data-mongodb`, `spring-boot-starter-web` (compileOnly — provides `jakarta.servlet-api` needed by `HttpServletRequest` in AuditAspect)

### `audit-library/build.gradle.kts` structure

```kotlin
plugins {
    `java-library`                              // produces a JAR, not a runnable Boot app
    `maven-publish`                             // allows local publish for consumption
    id("io.spring.dependency-management") version "..."
}

dependencyManagement {
    imports { mavenBom("org.springframework.boot:spring-boot-dependencies:3.5.11") }
}

dependencies {
    // Brings in spring-aop + aspectjweaver + AopAutoConfiguration — ensures @Aspect is proxied correctly
    implementation("org.springframework.boot:spring-boot-starter-aop")
    implementation("org.springframework.boot:spring-boot-starter-data-mongodb")
    // starter-web transitively includes jakarta.servlet-api needed by HttpServletRequest in AuditAspect
    compileOnly("org.springframework.boot:spring-boot-starter-web")
    compileOnly("org.projectlombok:lombok")
    annotationProcessor("org.projectlombok:lombok")
}
```

**Key components:**

1. `**@AuditCapture` annotation** — placed on any controller method

```java
   @Target(ElementType.METHOD)
   @Retention(RetentionPolicy.RUNTIME)
   public @interface AuditCapture {
       String operation() default "";
   }
  

```

1. `**AuditRecord` MongoDB document**
  - Fields: `id`, `operation`, `serviceName`, `httpMethod`, `requestUri`, `requestHeaders`, `requestBody` (JSON string), `principalName`, `responseStatus`, `durationMs`, `timestamp`
2. `**AuditAspect` (`@Around` advice)**
  - Intercepts all `@AuditCapture`-annotated methods
  - **On the HTTP thread (synchronously):** reads `HttpServletRequest` via `RequestContextHolder`, reflects on `@RequestBody` parameter to serialize the request payload, records start time — all before calling `joinPoint.proceed()`
  - Constructs a fully populated `AuditRecord` POJO after `proceed()` returns (captures response status and duration)
  - Passes the complete `AuditRecord` to `AuditService.saveAsync(record)` — an `@Async` method — for non-blocking MongoDB write
  - **Never** access `RequestContextHolder` or `HttpServletRequest` inside any `@Async` method — these are thread-local and will be null on a background thread
3. `**AuditService`** — thin service with a single `@Async` method that calls `AuditRepository.save(record)`; separating async from the aspect keeps the threading boundary explicit
  - **Spring Boot 3.5 note:** The auto-configured executor bean is now named `applicationTaskExecutor` only (`taskExecutor` alias was removed). Use plain `@Async` without a qualifier — Spring resolves `applicationTaskExecutor` automatically
4. `**AuditAutoConfiguration`** — annotated with `@EnableAsync`; registered in `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` so importing the JAR activates both auditing and async support without any host app changes

**MDC propagation for `@Async` — `AsyncConfig` (Phase 4):**

`AuditService.saveAsync()` runs on a background thread. Without explicit MDC copying, `correlationId` and `clientRefId` will be blank in all audit log lines.

Implement `AsyncConfig` in `reference-service/config/`:

- Extends `AsyncConfigurerSupport`, annotated with `@Configuration` and `@EnableAsync`
- Overrides `getAsyncExecutor()` to return a `ThreadPoolTaskExecutor` wrapped with a `TaskDecorator`
- `TaskDecorator` copies the full MDC snapshot from the calling thread to the child thread before execution, then restores and clears it in a `finally` block

**Usage in `reference-service`:**

```java
@AuditCapture(operation = "CREATE_REFERENCE")
@PostMapping("/api/v1/reference")
public ResponseEntity<ReferenceValueDto> create(@RequestBody @Valid CreateReferenceRequest req) { ... }
```

### Future: Publish audit-library to GitHub Packages (separate repo path)

When `audit-library` is stable and needs to be shared across multiple microservice repos, extract it to its own repository and publish as a versioned artifact:

**1. Add `maven-publish` config to `audit-library/build.gradle.kts`:**

```kotlin
plugins {
    `java-library`
    `maven-publish`
}

publishing {
    publications {
        create<MavenPublication>("mavenJava") {
            from(components["java"])
            groupId = "com.siabotix"
            artifactId = "audit-library"
            version = "1.0.0"
        }
    }
    repositories {
        maven {
            name = "GitHubPackages"
            url = uri("https://maven.pkg.github.com/YOUR_ORG/audit-library")
            credentials {
                username = System.getenv("GITHUB_ACTOR")
                password = System.getenv("GITHUB_TOKEN")
            }
        }
    }
}
```

**2. Publish:** `./gradlew :audit-library:publish`

**3. Any microservice consumes it as a versioned dependency** (no monorepo needed):

```kotlin
// replace: implementation(project(":audit-library"))
implementation("com.siabotix:audit-library:1.0.0")
```

**4. Add GitHub Packages as a repository** in the consuming service's `build.gradle.kts`:

```kotlin
repositories {
    mavenCentral()
    maven {
        url = uri("https://maven.pkg.github.com/YOUR_ORG/audit-library")
        credentials {
            username = System.getenv("GITHUB_ACTOR")
            password = System.getenv("GITHUB_TOKEN")
        }
    }
}
```

---

## Phase 5 — OpenTelemetry Zero-Code Observability

**Goal:** Full traces, logs, and metrics with no instrumentation code in the app.

**Approach:** Mount `opentelemetry-javaagent.jar` into the service container and configure via environment variables — zero changes to application code.

**Step 0 — Uncomment `reference-service` in `docker-config/docker-compose.yml`**

The service block was pre-written in Phase 1 but commented out. Uncomment it in Phase 5 so the app joins the `accelerators-net` bridge network and can resolve hostnames like `postgres`, `mongodb`, and `otel-collector`. Running the app outside Docker Compose (e.g. with bare `docker run`) will cause DNS resolution failures for all those hostnames.

**Dockerfile for `reference-service`:**

```dockerfile
COPY opentelemetry-javaagent.jar /agents/otel-agent.jar
ENV JAVA_TOOL_OPTIONS="-javaagent:/agents/otel-agent.jar"
ENV OTEL_SERVICE_NAME="reference-service"        # Spring Boot 3.5 reads this natively via spring.application.name fallback
ENV OTEL_EXPORTER_OTLP_ENDPOINT="http://otel-collector:4317"
ENV OTEL_LOGS_EXPORTER="otlp"
ENV OTEL_METRICS_EXPORTER="none"                 # app metrics stay in Micrometer; Prometheus scrapes /actuator/prometheus directly
```

**Traces → Tempo:** OTel agent auto-instruments Spring MVC, JDBC, MongoDB drivers. Spans exported via OTLP to collector → Tempo.

**Logs → Loki:** OTel agent captures SLF4J logs as OTLP log records → collector → Loki. Trace IDs are automatically injected into log records (correlation).

**Metrics → Prometheus (two independent scrape targets):**

- `reference-service:8080/actuator/prometheus` — Micrometer exposes JVM, HTTP request, cache, and DB connection pool metrics. `OTEL_METRICS_EXPORTER=none` ensures the OTel agent does NOT duplicate these through the collector.
- `otel-collector:8889/metrics` — the collector exposes only its own internal pipeline metrics (receiver/exporter throughput). These are separate from app metrics.

**Error Metrics — `ErrorMetricsHelper` (Phase 5):**

- `@Component` using injected `MeterRegistry`
- Increments `app.errors.total` counter tagged by `errorCode`, `httpStatus`, `requestPath` after each exception is handled in `GlobalExceptionHandler`
- Powers the "API error rate" panel in the pre-provisioned Grafana dashboard
- Activate `logback-spring.xml` prod JSON profile: set `SPRING_PROFILES_ACTIVE=prod` in the Docker Compose `reference-service` environment block — enables Logstash structured JSON logs ingested by Loki

**Grafana Dashboards (provisioned):**

- JVM & Spring Boot dashboard (community ID 12900)
- Loki log explorer
- Tempo trace search + service map
- Custom dashboard: cache hit rate, API error rate, DB query latency

---

## Phase 6a — JWT Security Foundation ✅ COMPLETED

**Goal:** Secure all API endpoints with JWT authentication and IAM-based authorization with data-level filtering.

Detailed plans: `security_foundation_plan_ac631cdd.plan.md` and `iam_authorization_filter_plan_8fec0d17.plan.md`

### What Was Implemented

**JWT Authentication:**
- `SecurityConfig` — stateless filter chain, JWT resource server, public endpoint whitelist
- `SecurityProperties` — externalized config for JWT (issuer, JWK, audience, local HMAC secret), CORS, IAM base URL
- `AppAuthenticationEntryPoint` (401) and `AppAccessDeniedHandler` (403) — consistent `ApiError` JSON with correlation IDs
- `application-local.yaml` — HMAC-SHA256 symmetric key for local/dev JWT validation
- `generate-local-jwt.sh` — script to generate test tokens for Postman

**IAM Authorization:**
- `IamAuthorizationFilter` — Spring Security filter that calls IAM API per request, enforces endpoint permissions (editAccess/viewOnlyAccess) based on HTTP method, FAIL_CLOSED for null/empty/malformed responses
- `IamFeignClient` — Feign client for IAM API with `CorrelationIdFeignInterceptor` (forwards tracing + auth headers) and `FeignErrorDecoder`
- `IamAuthorizationResponse` — response model with resource inclusion/exclusion filtering and `isResourceFilterValid()` validation
- `MockIamController` — local mock IAM endpoint loading user data from `config/mock/iam-users.json`, active on `local`/`dev` profiles
- `ReferenceService` data filtering — `filterValuesByResource()`, `filterTypesByResource()`, `filterGroupedByResource()`, `checkTypeAllowed()`
- `SecurityContextHolder` wired to `createdBy`/`updatedBy` audit fields

**Tooling:**
- Postman collection (38 requests) in `reference-service/postman/` covering security, error handling, CRUD, and bulk endpoints
- 11 pre-generated JWT tokens (30-day expiry) for admin, editor, viewer, default user, and 4 FAIL_CLOSED scenarios

### Dependencies Added
- `spring-boot-starter-security`
- `spring-boot-starter-oauth2-resource-server`
- `spring-cloud-starter-openfeign` (with Spring Cloud BOM 2025.0.1)

---

## Phase 6b — OPA + External Authorization (FUTURE)

**Goal:** Replace the simple IAM filter with OPA policy evaluation, external authorization service, Redis auth cache, and Resilience4j circuit breaker.

**Scope (not yet implemented):**
- OPA container in Docker Compose for policy evaluation
- External Authorization Service mock
- Redis authorization cache (TTL-based)
- OPA evaluation client with Resilience4j circuit breaker
- `AuthorizationResolutionFilter` replacing `IamAuthorizationFilter`
- Authorization observability metrics

Detailed plan: `phase_6_security_implementation_plan.md` (sections on OPA, Redis, Resilience4j)

---

## Dependency Decision Summary


| Concern     | Choice                  | Reason                                                                                |
| ----------- | ----------------------- | ------------------------------------------------------------------------------------- |
| Caching     | Caffeine                | TTL, size eviction, statistics; zero-code swap to Redis via `spring.cache.type=redis` |
| Migrations  | Flyway                  | Version-controlled, repeatable, integrates with Spring Boot auto-run on startup       |
| Tracing     | Tempo + OTel agent      | Zero-code, OTLP standard, Grafana-native                                              |
| Logging     | Loki + OTel agent       | Trace-correlated logs, no separate Logback appender needed                            |
| Metrics     | Prometheus + Micrometer | Actuator integration, rich JVM + HTTP metrics                                         |
| Audit store | MongoDB                 | Schema-free for variable request body shapes, append-only pattern                     |


---

## Implementation Order

1. ~~Phase 1 — `docker-config/` folder: Docker Compose + all service config files (infra works independently)~~ **DONE**
2. ~~Phase 2 — Service skeleton: Gradle multi-project root + `reference-service` with endpoints + error handler~~ **DONE**
3. ~~Phase 5 — OTel agent + Grafana dashboards (prioritised early for end-to-end observability validation)~~ **DONE**
4. ~~Phase 3 — PostgreSQL + Flyway + Caching + 14-endpoint API + OWASP access logging~~ **DONE**
5. ~~Phase 6a — JWT Security Foundation + IAM Authorization Filter + Feign Client + Postman collection~~ **DONE**
6. **Phase 4 — `audit-library` Gradle module (AOP + MongoDB)** ← NEXT
7. Phase 6b — OPA + External Authorization Service + Redis Auth Cache + Resilience4j

---

## Appendix — Viewing Databases Running in Docker

Both PostgreSQL and MongoDB expose their standard ports to the host (`5432` and `27017` respectively), so any local tool can connect directly. There are three broad approaches.

### Approach 1 — CLI via `docker exec` (no extra setup)

Connect directly inside the running container using the bundled CLI client. Useful for quick queries or scripting.

**PostgreSQL:**

```bash
# open an interactive psql shell inside the container
docker exec -it postgres psql -U postgres -d referencedb

# run a one-liner query
docker exec -it postgres psql -U postgres -d referencedb -c "SELECT * FROM reference_type;"
```

**MongoDB:**

```bash
# open mongosh inside the container
docker exec -it mongodb mongosh --username root --password secret --authenticationDatabase admin

# switch to audit DB and query
use auditdb
db.audit_records.find().pretty()
```

---

### Approach 2 — Desktop GUI clients (connect via exposed port)

These connect to `localhost:5432` / `localhost:27017` since the ports are already published in `docker-compose.yml`.

**For PostgreSQL:**


| Tool                         | Type               | Notes                                                                                 |
| ---------------------------- | ------------------ | ------------------------------------------------------------------------------------- |
| **DBeaver** (recommended)    | Desktop — free     | Universal; supports PostgreSQL, MongoDB, and most other DBs in one tool               |
| **TablePlus**                | Desktop — freemium | Fast, native macOS/Windows UI; clean query editor                                     |
| **DataGrip**                 | Desktop — paid     | JetBrains IDE-grade tool; best for heavy SQL work                                     |
| **IntelliJ IDEA / Ultimate** | Desktop — bundled  | Built-in Database panel; no extra install if already using IntelliJ                   |
| **pgAdmin 4**                | Web UI             | Official PostgreSQL admin tool; can run standalone or as a Docker service (see below) |


**For MongoDB:**


| Tool                              | Type               | Notes                                                                    |
| --------------------------------- | ------------------ | ------------------------------------------------------------------------ |
| **MongoDB Compass** (recommended) | Desktop — free     | Official GUI by MongoDB; schema view, aggregation builder, explain plans |
| **DBeaver**                       | Desktop — free     | Same tool as above; supports MongoDB via JDBC driver                     |
| **Studio 3T**                     | Desktop — freemium | Feature-rich; best IntelliJ-style SQL-to-Mongo query translation         |
| **mongosh** (CLI)                 | Terminal           | Included in the MongoDB Docker image; fastest for scripting              |


**Connection strings:**

```
# PostgreSQL
Host: localhost   Port: 5432   DB: referencedb   User: postgres   Password: secret

# MongoDB
URI: mongodb://root:secret@localhost:27017/auditdb?authSource=admin
```

---

### Approach 3 — Web UI containers in Docker Compose (included in Phase 1)

`pgAdmin 4` and `mongo-express` are included directly in `docker-config/docker-compose.yml` — no local installs needed, browser-based, and available to the whole team immediately after `docker compose up`.

**pgAdmin 4** (PostgreSQL):

```yaml
pgadmin:
  image: dpage/pgadmin4:latest
  ports:
    - "5050:80"
  environment:
    PGADMIN_DEFAULT_EMAIL: admin@local.dev
    PGADMIN_DEFAULT_PASSWORD: admin
  depends_on:
    - postgres
```

Access at `http://localhost:5050` — add server: host `postgres`, port `5432`.

**mongo-express** (MongoDB):

```yaml
mongo-express:
  image: mongo-express:latest
  ports:
    - "8081:8081"
  environment:
    ME_CONFIG_MONGODB_ADMINUSERNAME: root
    ME_CONFIG_MONGODB_ADMINPASSWORD: secret
    ME_CONFIG_MONGODB_URL: mongodb://root:secret@mongodb:27017/
  depends_on:
    - mongodb
```

Access at `http://localhost:8081` — full collection browser, document editor, index viewer.

---

### Quick Reference — Ports & URLs


| Service       | Port    | Access                                |
| ------------- | ------- | ------------------------------------- |
| PostgreSQL    | `5432`  | Any SQL client at `localhost:5432`    |
| MongoDB       | `27017` | Any Mongo client at `localhost:27017` |
| Redis         | `6379`  | Any Redis client at `localhost:6379`  |
| pgAdmin 4     | `5050`  | `http://localhost:5050`               |
| mongo-express | `8081`  | `http://localhost:8081`               |
| RedisInsight  | `5540`  | `http://localhost:5540`               |
| Grafana       | `3000`  | `http://localhost:3000`               |
| Prometheus    | `9090`  | `http://localhost:9090`               |


---

## Appendix — Git Setup & Repository Strategy

### Git Setup (before Phase 2)

Initialise the repository at the `accelerators/` workspace root before any application code is written:

```bash
cd accelerators/
git init
git add .
git commit -m "chore: Phase 1 complete — docker infra, Gradle root, Cursor rules and plan"
```

`**.gitignore` (create at workspace root):**

```gitignore
# Gradle
.gradle/
build/
*.jar

# IntelliJ IDEA
.idea/
*.iml
*.iws
out/

# OS
.DS_Store
Thumbs.db

# Secrets — never commit; use .env instead
.env

# Cursor machine-specific files
.cursor/projects/
```

**Note:** `.cursor/rules/` and `.cursor/plans/` **should** be committed — they are project conventions and documentation that benefit every developer and every future AI session.

---

### Secrets in docker-compose.yml

Before committing, extract hardcoded passwords from `docker-config/docker-compose.yml` into a `docker-config/.env` file:

`**docker-config/.env` (gitignored):**

```env
POSTGRES_PASSWORD=secret
MONGO_ROOT_PASSWORD=secret
PGADMIN_PASSWORD=admin
```

**Reference them in `docker-compose.yml`:**

```yaml
environment:
  POSTGRES_PASSWORD: ${POSTGRES_PASSWORD}
  MONGO_INITDB_ROOT_PASSWORD: ${MONGO_ROOT_PASSWORD}
  PGADMIN_DEFAULT_PASSWORD: ${PGADMIN_PASSWORD}
```

Add `docker-config/.env` to `.gitignore`. Provide a `docker-config/.env.example` with placeholder values — this IS committed and serves as documentation:

```env
POSTGRES_PASSWORD=change-me
MONGO_ROOT_PASSWORD=change-me
PGADMIN_PASSWORD=change-me
```

---

### Repository Strategy Decision


| Strategy                                                                                                               | When to use                                                     | Current choice                                   |
| ---------------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------- | ------------------------------------------------ |
| **Monorepo** — single `.git` at root, both modules as subdirectories                                                   | One team, tightly coupled changes, learning/accelerator project | **Yes — start here**                             |
| **Separate repos + GitHub Packages** — `audit-library` published as versioned artifact, consumed via Maven coordinates | Library is stable, shared across multiple teams/services        | Migrate when `audit-library` is production-ready |
| **Git Submodules**                                                                                                     | Rarely — painful to maintain, avoid                             | No                                               |


**Current setup:** monorepo — the Gradle multi-project structure (`settings.gradle.kts` with `include(...)`) requires all modules to be co-located. This is the right choice for active development.

**Migration trigger:** when a second microservice in a different repo needs to use `audit-library`, follow the GitHub Packages publish steps documented in Phase 4. At that point:

- `audit-library` moves to its own repo
- The `include("audit-library")` in `settings.gradle.kts` is removed
- `reference-service` replaces `project(":audit-library")` with `"com.siabotix:audit-library:x.y.z"`
- The monorepo root becomes an infrastructure-only repo (`docker-config/` + Gradle conventions)

