---
name: OWASP Access Logging
overview: Add OWASP-compliant structured access logging to CorrelationIdFilter so every HTTP request generates a Loki-searchable log record with httpStatus, httpMethod, and duration — with log injection sanitisation, level-proportionality, deduplication awareness, and actuator exclusion.
todos:
  - id: access-log-filter
    content: "Update CorrelationIdFilter: add logAccess() in finally block with sanitizeForLog(), level-proportionality, actuator exclusion, httpStatus+httpMethod MDC"
    status: completed
  - id: privileged-read-log
    content: "Update ReferenceService.getByCodes() and getByDomains(): log INFO PRIVILEGED_READ when activeOnly=false"
    status: completed
  - id: access-log-test
    content: Rebuild Docker, verify httpStatus and httpMethod appear as Loki attributes, verify actuator calls produce no log entry, verify slow request WARN fires
    status: completed
isProject: false
---

# OWASP-Compliant Access Logging

## Files changed

- `[CorrelationIdFilter.java](reference-service/src/main/java/com/siabotix/referenceservice/filter/CorrelationIdFilter.java)` — add access-log block in `finally`
- `[ReferenceService.java](reference-service/src/main/java/com/siabotix/referenceservice/service/ReferenceService.java)` — add privileged-read log for `activeOnly=false` bulk calls

---

## Why the original proposal needed changes (OWASP gaps)

- **CWE-117 Log Injection**: `getRequestURI()` is user input — embedded `\r\n` injects fake log lines. Must sanitise.
- **CWE-779 Too Much Logging**: INFO for every GET floods Loki. `GlobalExceptionHandler` already logs 4xx/5xx at WARN/ERROR — logging again at INFO from the filter is duplicate noise.
- **CWE-778 Too Little Logging**: `POST /bulk/codes?activeOnly=false` (privileged admin read) currently generates zero log lines. OWASP requires logging higher-risk functionality.
- **Actuator noise**: `/actuator/health` polled every 10s = 8,640 useless entries/day.

---

## Implementation

### 1. `CorrelationIdFilter.java` — access-log block

```java
private static final Logger log = LoggerFactory.getLogger(CorrelationIdFilter.class);
private static final long SLOW_REQUEST_THRESHOLD_MS = 1000L;

@Override
protected void doFilterInternal(HttpServletRequest request,
                                HttpServletResponse response,
                                FilterChain filterChain) throws ServletException, IOException {

    String correlationId = resolveCorrelationId(request);
    String clientRefId   = request.getHeader(CLIENT_REF_ID_HEADER);

    MDC.put(MDC_CORRELATION_ID, correlationId);
    if (StringUtils.hasText(clientRefId)) {
        MDC.put(MDC_CLIENT_REF_ID, clientRefId);
    }
    request.setAttribute(MDC_CORRELATION_ID, correlationId);
    if (StringUtils.hasText(clientRefId)) {
        request.setAttribute(MDC_CLIENT_REF_ID, clientRefId);
    }
    response.setHeader(CORRELATION_ID_HEADER, correlationId);

    long start = System.currentTimeMillis();
    try {
        filterChain.doFilter(request, response);
    } finally {
        long duration = System.currentTimeMillis() - start;
        logAccess(request, response.getStatus(), duration);
        MDC.remove(MDC_CORRELATION_ID);
        MDC.remove(MDC_CLIENT_REF_ID);
    }
}

private void logAccess(HttpServletRequest request, int status, long duration) {
    // Exclude actuator health/info polls — suppress alarm fog (OWASP)
    String uri = request.getRequestURI();
    if (uri.startsWith("/actuator/")) return;

    String method       = request.getMethod();
    String sanitizedUri = sanitizeForLog(uri);  // CWE-117: strip \r \n \t

    // Set as MDC so OTel agent captures them as Loki structured attributes
    MDC.put("httpStatus", String.valueOf(status));
    MDC.put("httpMethod", method);

    try {
        if (duration >= SLOW_REQUEST_THRESHOLD_MS) {
            // OWASP: "performance issues" — always WARN regardless of status
            log.warn("SLOW method={} path={} status={} duration={}ms",
                    method, sanitizedUri, status, duration);

        } else if (status >= 500) {
            // GlobalExceptionHandler already logs ERROR with stack trace.
            // Log WARN here to record duration without duplicating error context.
            log.warn("method={} path={} status={} duration={}ms",
                    method, sanitizedUri, status, duration);

        } else if (status >= 400) {
            // GlobalExceptionHandler already logs WARN with error code.
            // Log DEBUG here — still queryable in Loki, no duplicate WARN noise.
            log.debug("method={} path={} status={} duration={}ms",
                    method, sanitizedUri, status, duration);

        } else if ("GET".equals(method) || "HEAD".equals(method)) {
            // High-volume reads — DEBUG only. Not a security event.
            log.debug("method={} path={} status={} duration={}ms",
                    method, sanitizedUri, status, duration);

        } else {
            // POST / PUT / DELETE with 2xx — OWASP: "use of higher-risk functionality"
            // Writes must be logged. INFO is appropriate.
            log.info("method={} path={} status={} duration={}ms",
                    method, sanitizedUri, status, duration);
        }
    } finally {
        MDC.remove("httpStatus");
        MDC.remove("httpMethod");
    }
}

/**
 * Sanitises a URI for safe logging — CWE-117 (Log Injection).
 * Strips carriage return, newline, and tab characters that an attacker
 * could use to inject fake log entries. Caps length to prevent oversized values.
 */
private static String sanitizeForLog(String value) {
    if (value == null) return "-";
    String safe = value.replaceAll("[\r\n\t]", "_");
    return safe.length() > 200 ? safe.substring(0, 200) + "..." : safe;
}
```

### 2. `ReferenceService.java` — privileged read logging

In `getByCodes()` and `getByDomains()`, add before the repository call:

```java
if (!activeOnly) {
    // OWASP A09: log access to sensitive (all-status) data
    log.info("PRIVILEGED_READ bulk typeCodes={} activeOnly=false", typeCodes);
}
```

---

## What each request now generates in Loki


| Request                           | GlobalExceptionHandler    | CorrelationIdFilter           | Net entries          |
| --------------------------------- | ------------------------- | ----------------------------- | -------------------- |
| GET 200                           | —                         | DEBUG access entry            | 1                    |
| POST 201 (write)                  | —                         | INFO access entry             | 1                    |
| GET 404                           | WARN "Resource not found" | DEBUG access entry            | 2 (different levels) |
| POST 400 validation               | WARN "Validation failed"  | DEBUG access entry            | 2 (different levels) |
| Any 500                           | ERROR with stack trace    | WARN access entry + duration  | 2 (different levels) |
| Slow request (>1s)                | —                         | WARN "SLOW method=..."        | 1 WARN               |
| GET /actuator/health              | —                         | *(skipped)*                   | 0                    |
| POST /bulk/codes?activeOnly=false | —                         | INFO + INFO "PRIVILEGED_READ" | 2                    |


---

## Loki query examples after fix

```logql
# All 4xx errors with their duration
{service_name="reference-service"} | attributes.httpStatus =~ "4.."

# Slow requests
{service_name="reference-service"} | line_contains "SLOW"

# All writes (POST/PUT/DELETE)
{service_name="reference-service"} | attributes.httpMethod != "GET"

# Privileged reads
{service_name="reference-service"} | line_contains "PRIVILEGED_READ"
```

---

## Test after implementation

```bash
# Rebuild and restart Docker
./gradlew :reference-service:bootJar
docker compose build reference-service && docker compose up -d reference-service

# Trigger test requests
curl http://localhost:8080/api/v1/reference/COUNTRY         # GET 200 → DEBUG
curl -X POST http://localhost:8080/api/v1/reference/types \
  -H "Content-Type: application/json" \
  -d '{"code":"TEST","name":"Test"}'                        # POST 201 → INFO
curl http://localhost:8080/api/v1/reference/UNKNOWN         # GET 404 → DEBUG + WARN from handler
curl -X POST "http://localhost:8080/api/v1/reference/bulk/codes?activeOnly=false" \
  -H "Content-Type: application/json" \
  -d '["COUNTRY"]'                                          # → INFO + INFO PRIVILEGED_READ

# Verify in Loki
curl -s "http://localhost:3100/loki/api/v1/query?query={service_name=\"reference-service\"}" \
  | python3 -c "import sys,json; d=json.load(sys.stdin); ..."
# httpStatus and httpMethod must appear as Loki attributes
```

