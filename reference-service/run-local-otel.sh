#!/bin/bash
# Hybrid mode: run reference-service locally with the OTel agent pointing at
# the Docker Compose infra stack (Collector, Tempo, Loki, Prometheus, Grafana).
#
# Prerequisites:
#   cd ../docker-config && docker compose up -d \
#     postgres mongodb redis otel-collector tempo loki prometheus grafana \
#     pgadmin mongo-express redisinsight
#   (start infra only — reference-service is intentionally excluded)
#
# The OTel agent is downloaded automatically on first run into .agents/
# (gitignored). Subsequent runs use the cached file — no re-download.
#
# Logs in this terminal: human-readable console (local Spring profile)
# Traces + logs also shipped to Docker OTel Collector at localhost:4317
#
# Grafana:    http://localhost:3000
# Prometheus: http://localhost:9090

set -e

OTEL_AGENT_VERSION="2.10.0"
SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
ROOT_DIR="$(dirname "$SCRIPT_DIR")"
AGENTS_DIR="$SCRIPT_DIR/.agents"
AGENT_JAR="$AGENTS_DIR/otel-agent.jar"

# Download agent on first run — cached after that
if [ ! -f "$AGENT_JAR" ]; then
    echo "OTel agent not found — downloading v${OTEL_AGENT_VERSION} (one-time, ~50MB)..."
    mkdir -p "$AGENTS_DIR"
    curl -L --progress-bar -o "$AGENT_JAR" \
        "https://github.com/open-telemetry/opentelemetry-java-instrumentation/releases/download/v${OTEL_AGENT_VERSION}/opentelemetry-javaagent.jar"
    echo "Cached at: $AGENT_JAR"
    echo ""
fi

echo "Starting reference-service with OTel agent (hybrid mode)"
echo "  OTel Collector → http://localhost:4317"
echo "  Grafana        → http://localhost:3000"
echo "  Prometheus     → http://localhost:9090"
echo ""

export JAVA_TOOL_OPTIONS="-javaagent:$AGENT_JAR"
export OTEL_SERVICE_NAME="reference-service"
export OTEL_EXPORTER_OTLP_ENDPOINT="http://localhost:4317"
export OTEL_EXPORTER_OTLP_PROTOCOL="grpc"   # agent defaults to http/protobuf (port 4318); override to grpc for port 4317
export OTEL_LOGS_EXPORTER="otlp"
export OTEL_INSTRUMENTATION_LOGBACK_APPENDER_EXPERIMENTAL_CAPTURE_MDC_ATTRIBUTES="*"   # capture MDC (correlationId, clientRefId) as OTLP log attributes
export OTEL_METRICS_EXPORTER="none"     # Prometheus scrapes /actuator/prometheus directly
export SPRING_PROFILES_ACTIVE="local"   # human-readable console logs; OTel agent ships to Loki

cd "$ROOT_DIR" && ./gradlew :reference-service:bootRun
