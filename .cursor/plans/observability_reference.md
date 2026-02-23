# OpenTelemetry Observability — Implementation Reference

## Purpose

Reusable blueprint for wiring a zero-code OpenTelemetry observability stack into any Spring Boot 3.x microservice running in Docker. Covers traces (Tempo), logs (Loki), and metrics (Prometheus / Grafana).

---

## Architecture Overview

```
Spring Boot App
    │
    │  OTel Java Agent (zero-code instrumentation)
    │  - auto-instruments HTTP, JDBC, Feign, async
    │  - reads OTEL_* env vars for configuration
    │
    ├──▶ OTLP gRPC :4317 ──▶ OTel Collector
    │                              │
    │                    ┌─────────┼──────────┐
    │                    ▼         ▼          ▼
    │                 Tempo      Loki    Prometheus
    │                (traces)   (logs)   (metrics scrape)
    │                    │         │          │
    └──▶ /actuator/      └────▶ Grafana ◀────┘
         prometheus           (dashboards,
         (Micrometer)          data sources
                               provisioned)
```

**Key principle**: The OTel Java agent instruments the app at JVM level with zero code changes. All configuration is through environment variables. The Collector decouples the app from each backend.

---

## Docker Compose Services

All infrastructure lives in `docker-config/docker-compose.yml`. The app references them by container name (Docker's internal DNS).

| Container | Image | Port | Role |
|---|---|---|---|
| `otel-collector` | `otel/opentelemetry-collector-contrib:0.99.0` | 4317 (gRPC), 4318 (HTTP), 8889 (Prometheus scrape) | Receives OTLP signals; routes to backends |
| `tempo` | `grafana/tempo:2.4.1` | 3200 | Distributed trace storage |
| `loki` | `grafana/loki:3.0.0` | 3100 | Log aggregation and storage |
| `prometheus` | `prom/prometheus:v2.51.2` | 9090 | Metrics scraping and storage |
| `grafana` | `grafana/grafana:10.4.2` | 3000 | Dashboards, data source provisioning |

---

## Config Files (`docker-config/`)

### `otel-collector-config.yaml`

Routes each OTLP signal type to its backend:

```yaml
receivers:
  otlp:
    protocols:
      grpc:
        endpoint: 0.0.0.0:4317    # app sends here
      http:
        endpoint: 0.0.0.0:4318

processors:
  batch:
    timeout: 5s
    send_batch_size: 1024

exporters:
  otlp/tempo:                       # traces → Tempo
    endpoint: tempo:4317
    tls:
      insecure: true

  loki:                             # logs → Loki
    endpoint: http://loki:3100/loki/api/v1/push
    default_labels_enabled:
      exporter: false
      job: true                     # groups logs by service name in Loki
      instance: false
      level: true                   # INFO/WARN/ERROR as Loki stream label

  prometheus:                       # metrics → scraped by Prometheus at :8889
    endpoint: "0.0.0.0:8889"
    namespace: otelcol

service:
  pipelines:
    traces:
      receivers: [otlp]
      processors: [batch]
      exporters: [otlp/tempo]
    logs:
      receivers: [otlp]
      processors: [batch]
      exporters: [loki]
    metrics:
      receivers: [otlp]
      processors: [batch]
      exporters: [prometheus]
```

### `loki-config.yaml`

Key settings for Loki 3.0:

```yaml
limits_config:
  allow_structured_metadata: true   # REQUIRED for OTLP log record attributes (correlationId etc.)
  reject_old_samples: true
  reject_old_samples_max_age: 168h

schema_config:
  configs:
    - from: 2020-10-24
      store: tsdb
      object_store: filesystem
      schema: v13                   # current recommended schema
```

Without `allow_structured_metadata: true`, Loki 3.0 rejects the OTLP attributes sent by the collector.

### `tempo-config.yaml`

Standard single-instance config. Key sections: `server`, `ingester`, `storage`, `compactor`. Accepts OTLP gRPC on port 4317.

### `prometheus.yml`

Scrape targets:

```yaml
scrape_configs:
  - job_name: reference-service
    static_configs:
      - targets:
          - host.docker.internal:8080   # hybrid mode: app local, infra Docker
          # - reference-service:8080   # full Docker mode: switch to this

  - job_name: otel-collector
    static_configs:
      - targets: [otel-collector:8889]  # collector's own metrics
```

**Important**: Use `host.docker.internal:8080` when running the app locally with `./run-local-otel.sh` and infra in Docker. Switch to `reference-service:8080` when running the full stack in Docker.

### Grafana provisioning (`grafana/provisioning/`)

```
grafana/provisioning/
├── datasources/
│   └── datasources.yaml    ← auto-provisions Prometheus, Tempo, Loki datasources on startup
└── dashboards/
    ├── dashboard-provider.yaml        ← tells Grafana where to find dashboard JSON files
    └── accelerators-overview.json     ← pre-built dashboard (HTTP requests, JVM, error rates)
```

Grafana reads these on startup — no manual datasource configuration needed after `docker compose up`.

---

## Application Configuration

### `Dockerfile`

```dockerfile
FROM eclipse-temurin:21-jre-alpine

ARG OTEL_AGENT_VERSION=2.10.0

# Download OTel Java agent during build (layer-cached after first build)
RUN apk add --no-cache wget && \
    mkdir -p /agents && \
    wget -q -O /agents/otel-agent.jar \
      "https://github.com/open-telemetry/opentelemetry-java-instrumentation/releases/download/v${OTEL_AGENT_VERSION}/opentelemetry-javaagent.jar" && \
    apk del wget

WORKDIR /app
COPY build/libs/reference-service-0.0.1-SNAPSHOT.jar app.jar

# Attach agent at JVM startup; OTEL_* vars supplied at runtime via docker-compose.yml
ENV JAVA_TOOL_OPTIONS="-javaagent:/agents/otel-agent.jar"

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
```

**Why `wget` in Dockerfile (not Gradle dependency)?**
- Agent JAR is downloaded once and layer-cached; rebuilt only when `OTEL_AGENT_VERSION` changes
- No Gradle configuration pollution
- Works offline after first build

### `docker-compose.yml` — App Environment Variables

```yaml
environment:
  SPRING_PROFILES_ACTIVE: prod

  # OTel agent
  OTEL_SERVICE_NAME: reference-service
  OTEL_EXPORTER_OTLP_ENDPOINT: http://otel-collector:4317
  OTEL_EXPORTER_OTLP_PROTOCOL: grpc      # REQUIRED — agent defaults to http/protobuf (port 4318)
  OTEL_LOGS_EXPORTER: otlp               # ship logs via OTLP to Loki
  OTEL_METRICS_EXPORTER: none            # app metrics stay in Micrometer → /actuator/prometheus
  OTEL_INSTRUMENTATION_LOGBACK_APPENDER_EXPERIMENTAL_CAPTURE_MDC_ATTRIBUTES: "*"
  # ↑ REQUIRED to capture MDC fields (correlationId, clientRefId) as OTLP log attributes
```

### `run-local-otel.sh` — Local Development with OTel Agent

```bash
#!/usr/bin/env bash
# Runs the app locally with the OTel agent pointing at the Docker Compose infra stack.
# Prerequisites: docker compose up (infra only, without reference-service)

AGENT_VERSION="2.10.0"
AGENT_DIR=".agents"
AGENT_JAR="${AGENT_DIR}/otel-agent.jar"

# Download agent locally if not cached
if [ ! -f "${AGENT_JAR}" ]; then
    mkdir -p "${AGENT_DIR}"
    wget -q -O "${AGENT_JAR}" \
      "https://github.com/open-telemetry/opentelemetry-java-instrumentation/releases/download/v${AGENT_VERSION}/opentelemetry-javaagent.jar"
fi

export JAVA_TOOL_OPTIONS="-javaagent:${AGENT_JAR}"
export OTEL_SERVICE_NAME="reference-service"
export OTEL_EXPORTER_OTLP_ENDPOINT="http://localhost:4317"
export OTEL_EXPORTER_OTLP_PROTOCOL="grpc"
export OTEL_LOGS_EXPORTER="otlp"
export OTEL_METRICS_EXPORTER="none"
export OTEL_INSTRUMENTATION_LOGBACK_APPENDER_EXPERIMENTAL_CAPTURE_MDC_ATTRIBUTES="*"
export SPRING_PROFILES_ACTIVE="local"    # human-readable console logs (not JSON)

./gradlew :reference-service:bootRun
```

Add `.agents/` to `.gitignore` — the JAR should not be committed.

---

## Application Code Changes

### `build.gradle.kts` — Observability Dependencies

```kotlin
// Micrometer — exposes /actuator/prometheus endpoint
runtimeOnly("io.micrometer:micrometer-registry-prometheus")

// Structured JSON logging for prod profile → Loki ingestion
runtimeOnly("net.logstash.logback:logstash-logback-encoder:8.0")
```

No OTel SDK dependency is needed — the zero-code Java agent handles all instrumentation.

### `application.yaml` — Actuator Endpoints

```yaml
management:
  endpoints:
    web:
      exposure:
        include: health,info,prometheus,metrics
  prometheus:
    metrics:
      export:
        enabled: true
```

### `logback-spring.xml` — Logging Profiles

Three profiles cover all environments:

```
Profile         SPRING_PROFILES_ACTIVE    Format
─────────────────────────────────────────────────────────
default/dev     (none set)                Human-readable console: timestamp + MDC + message
local           local                     Same as dev; used with run-local-otel.sh + OTel agent
prod            prod                      JSON via LogstashEncoder; used in Docker
```

**Dev/local pattern** — shows MDC values inline:
```xml
<pattern>%d{HH:mm:ss.SSS} [%thread] [%X{correlationId}] [%X{clientRefId}] %-5level %logger{36} - %msg%n</pattern>
```

**Prod encoder** — structured JSON for Loki parsing:
```xml
<encoder class="net.logstash.logback.encoder.LogstashEncoder">
    <includeMdcKeyName>correlationId</includeMdcKeyName>
    <includeMdcKeyName>clientRefId</includeMdcKeyName>
    <throwableConverter class="net.logstash.logback.stacktrace.ShortenedThrowableConverter">
        <rootCauseFirst>true</rootCauseFirst>
        <!-- Note: maxDepthPerCause is NOT supported in logstash-logback-encoder 8.0 — omit it -->
    </throwableConverter>
</encoder>
```

---

## How the Two Log Pipelines Work

When the OTel agent is attached with `OTEL_LOGS_EXPORTER=otlp`, **two completely parallel pipelines run simultaneously** from the same Logback log event. They are independent — one does not feed the other.

### Why Two Pipelines Exist

- **Console pipeline** (LogstashEncoder → stdout): exists so developers can read logs with `docker logs` or `kubectl logs`. The format is controlled by `logback-spring.xml`. This is also the emergency fallback if the OTLP pipeline breaks.
- **OTLP pipeline** (OTel Agent → Collector → Loki): exists for persistent, searchable, correlated log storage in production. Trace context is attached at the OTLP protocol level.

---

### Parallel Pipeline Flow

```
Simple:
App logs a WARN message
        |
        ├── LogstashEncoder (console/stdout) ──────────▶ docker logs / kubectl logs
        │   Reads: MDC (correlationId, clientRefId)
        │   Does NOT get: traceId, spanId (agent bypasses MDC for trace context)
        │   Output: full JSON with correlationId ✓, traceId ✗
        |
        └── OTel Logback bridge (OTLP) ───────────────▶ Collector ──▶ Loki
            Reads: message text (body)
            Sets: traceId, spanId as first-class OTLP fields (always)
            Sets: MDC as OTLP attributes (only with CAPTURE_MDC_ATTRIBUTES=*)
            Output in Loki: body + traceid ✓ + spanid ✓ + attributes.correlationId ✓

Detail:
Logback ILoggingEvent fires
log.warn("Resource not found...")
MDC: { correlationId: "abc-123", clientRefId: "sess-xyz" }
Active OTel span: traceId="51875f83...", spanId="70ab3cf4..."
        │
        │
        ├─────────── PIPELINE 1: Console ────────────────────────────────────────▶
        │
        │  LogstashEncoder reads ILoggingEvent
        │  ┌──────────────────────────────────────────────────────────────────┐
        │  │  Captures from event:                                            │
        │  │    message, level, logger_name, thread_name, @timestamp          │
        │  │  Captures from MDC map:                                          │
        │  │    correlationId ✓   clientRefId ✓                              │
        │  │  Does NOT capture:                                               │
        │  │    traceId ✗  spanId ✗                                          │
        │  │    (OTel agent never writes these into MDC when in OTLP mode;   │
        │  │     it attaches them directly to the OTLP LogRecord instead)     │
        │  └──────────────────────────────────────────────────────────────────┘
        │  Writes JSON to stdout → captured by Docker as container log
        │
        │
        └─────────── PIPELINE 2: OTLP ───────────────────────────────────────────▶

           OTel Logback Bridge reads ILoggingEvent (at JVM agent level)
           ┌──────────────────────────────────────────────────────────────────┐
           │  From ILoggingEvent:                                             │
           │    message → OTLP LogRecord body                                │
           │    level   → OTLP LogRecord severity                            │
           │  From active OTel span context (NOT from MDC):                  │
           │    traceId → OTLP LogRecord traceId field ✓  (always)          │
           │    spanId  → OTLP LogRecord spanId field  ✓  (always)          │
           │  From MDC map (OPT-IN required):                                │
           │    correlationId → OTLP LogRecord attributes ✓  (only if       │
           │    clientRefId   → OTLP LogRecord attributes ✓   env var set)  │
           │                                                                  │
           │  Requires: CAPTURE_MDC_ATTRIBUTES=* env var                     │
           │  Without it: OTLP attributes map is empty                       │
           └──────────────────────────────────────────────────────────────────┘
           │
           Sends OTLP LogRecord via gRPC to OTel Collector :4317
           │
           OTel Collector — logs pipeline
           │  Receiver: otlp (gRPC :4317)
           │  Processor: batch (5s timeout, 1024 batch)
           │  Exporter: loki
           │
           Loki exporter formats LogRecord as JSON body
           │  Puts into Loki push request
           │
           Loki stores the log entry permanently
```

---

### JSON Output Comparison

Both pipelines produce different JSON structures for the same log event:

**Pipeline 1 — Console (`docker logs reference-service`)**

```json
{
  "@timestamp": "2026-02-23T10:30:00.123Z",
  "@version": "1",
  "message": "Resource not found [ERR_2001] path=/api/v1/reference/INVALID meta={}",
  "logger_name": "com.siabotix.referenceservice.handler.GlobalExceptionHandler",
  "thread_name": "http-nio-8080-exec-3",
  "level": "WARN",
  "level_value": 30000,
  "correlationId": "abc-123-456-def",
  "clientRefId": "sess-xyz-789"
}
```

Fields present: `correlationId` ✓, `clientRefId` ✓, `traceId` ✗, `spanId` ✗

---

**Pipeline 2 — Loki (queried via Grafana Explore)**

```json
{
  "body": "Resource not found [ERR_2001] path=/api/v1/reference/INVALID meta={}",
  "traceid": "51875f833649a2c40e1078961b956db3",
  "spanid": "70ab3cf48f11d462",
  "severity": "WARN",
  "flags": 1,
  "attributes": {
    "correlationId": "abc-123-456-def",
    "clientRefId": "sess-xyz-789"
  },
  "resources": {
    "service.name": "reference-service",
    "service.version": "0.0.1-SNAPSHOT",
    "telemetry.sdk.name": "opentelemetry",
    "process.pid": 1,
    "host.name": "af8594400559"
  },
  "instrumentation_scope": {
    "name": "com.siabotix.referenceservice.handler.GlobalExceptionHandler"
  }
}
```

Fields present: `traceId` ✓, `spanId` ✓, `correlationId` ✓ (in `attributes`), `clientRefId` ✓ (in `attributes`)

---
**The `OTEL_INSTRUMENTATION_LOGBACK_APPENDER_EXPERIMENTAL_CAPTURE_MDC_ATTRIBUTES=*` variable is mandatory** to get 
`correlationId` and `clientRefId` into Loki. Without it, the OTLP log record attributes map is empty.

### Field Presence Explained

| Field | Mechanism | Console | Loki |
|---|---|---|---|
| `message` / `body` | Read from ILoggingEvent by both pipelines | ✓ as `message` | ✓ as `body` |
| `level` / `severity` | Read from ILoggingEvent by both pipelines | ✓ as `level` | ✓ as `severity` |
| `correlationId` | Set in MDC by `CorrelationIdFilter` | ✓ LogstashEncoder reads MDC | ✓ with `CAPTURE_MDC_ATTRIBUTES=*` |
| `clientRefId` | Set in MDC by `CorrelationIdFilter` if header sent | ✓ same as above | ✓ same as above |
| `traceId` | OTel agent sets on OTLP LogRecord trace context directly — never written to MDC | ✗ | ✓ always |
| `spanId` | Same mechanism as traceId | ✗ | ✓ always |
| `resources` | OTel resource attributes (service name, host, process) | ✗ | ✓ always |

**Key insight — why traceId is missing from console**: When `OTEL_LOGS_EXPORTER=otlp` is set, the OTel agent is in "bridge mode". It reads the Logback event and creates an OTLP LogRecord. It attaches `traceId`/`spanId` to the OTLP record's trace context fields (a protobuf-level concept), NOT to MDC. So when LogstashEncoder runs and reads MDC, `traceId` is simply not there.

**Key insight — why correlationId is missing from Loki by default**: The OTel Logback bridge CAN read MDC, but this is an opt-in behaviour requiring `OTEL_INSTRUMENTATION_LOGBACK_APPENDER_EXPERIMENTAL_CAPTURE_MDC_ATTRIBUTES=*`. Without this flag, the OTLP log record's `attributes` map is empty and correlationId is silently lost.

---

### Environment Summary

| Scenario | SPRING_PROFILES_ACTIVE | OTel Agent | Console has correlationId | Console has traceId | Loki has correlationId | Loki has traceId |
|---|---|---|---|---|---|---|
| Local dev (`./gradlew bootRun`) | `dev` | Not attached | ✓ | ✗ | — (no Loki) | — |
| Local + OTel (`run-local-otel.sh`) | `local` | Attached | ✓ | ✗ | ✓ | ✓ |
| Docker Compose | `prod` | Attached | ✓ | ✗ | ✓ | ✓ |

The console always lacks traceId in OTel-attached mode. This is expected and acceptable — Loki is the source of truth in production. Use `docker logs` only as a fallback when Loki is unreachable.

---

## Known Pitfalls and Fixes

### 1. OTLP protocol mismatch — "Connection reset"
**Symptom**: `Failed to export logs/spans. Connection reset` in app logs at startup.  
**Cause**: OTel agent defaults to `http/protobuf` (port 4318) but endpoint is `4317` (gRPC).  
**Fix**: `OTEL_EXPORTER_OTLP_PROTOCOL=grpc`

### 2. Loki rejects OTLP attributes
**Symptom**: `correlationId` missing in Loki even after setting `CAPTURE_MDC_ATTRIBUTES`.  
**Cause**: `allow_structured_metadata: false` (Loki default).  
**Fix**: Add `allow_structured_metadata: true` to `loki-config.yaml` under `limits_config`.

### 3. Logback unknown property warning on startup
**Symptom**: `Ignoring unknown property [maxDepthPerCause]` in startup logs.  
**Cause**: `maxDepthPerCause` is not a valid property in `logstash-logback-encoder` 8.0.  
**Fix**: Remove `<maxDepthPerCause>` from `ShortenedThrowableConverter` in `logback-spring.xml`.

### 4. `correlationId` in console but not in Loki
**Symptom**: `docker logs` shows `correlationId` in JSON; Loki `attributes` map is empty.  
**Cause**: OTel agent Logback bridge does not capture MDC by default (opt-in required).  
**Fix**: `OTEL_INSTRUMENTATION_LOGBACK_APPENDER_EXPERIMENTAL_CAPTURE_MDC_ATTRIBUTES=*`

### 5. Prometheus shows no app metrics
**Symptom**: Prometheus target `reference-service` is UP but metric names do not appear.  
**Cause**: Querying `localhost:9090/metrics` shows Prometheus's own metrics, not the app's.  
**Fix**: Use the **Graph tab** in Prometheus UI and run a query, e.g. `http_server_requests_seconds_count`.

---

## Grafana Navigation Guide

| Goal | Path |
|---|---|
| See logs with correlationId filter | Explore → Loki → `{job="reference-service"} \| json attributes \| attributes_correlationId = "xxx"` |
| Find a trace from a Loki log | Copy `traceid` from log entry → Explore → Tempo → paste trace ID |
| See HTTP request rates | Explore → Prometheus → `http_server_requests_seconds_count` |
| See JVM memory | Explore → Prometheus → `jvm_memory_used_bytes` |
| View dashboard | Dashboards → Accelerators Overview |

---

## Checklist for a New Service

- [ ] Copy `docker-config/` folder (all config files and Grafana provisioning)
- [ ] Update `prometheus.yml` job target to the new service name and port
- [ ] Create `Dockerfile` with `wget` OTel agent download (update `ARG OTEL_AGENT_VERSION` if needed)
- [ ] Add `OTEL_*` env vars to `docker-compose.yml` for the new service
- [ ] Add `OTEL_INSTRUMENTATION_LOGBACK_APPENDER_EXPERIMENTAL_CAPTURE_MDC_ATTRIBUTES: "*"`
- [ ] Add `micrometer-registry-prometheus` and `logstash-logback-encoder:8.0` to `build.gradle.kts`
- [ ] Configure `logback-spring.xml` with `dev`/`local`/`prod` profiles
- [ ] Expose Actuator endpoints in `application.yaml` (`health,info,prometheus,metrics`)
- [ ] Set `SPRING_PROFILES_ACTIVE=prod` in Docker Compose for JSON logging
- [ ] Create `run-local-otel.sh` and add `.agents/` to `.gitignore`
- [ ] Verify after startup: Prometheus targets UP, Loki has streams, Tempo has traces
