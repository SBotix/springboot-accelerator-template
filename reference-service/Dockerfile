# Phase 5 — Dockerfile for reference-service
# TODO (Phase 5): finalise after OTel Java agent download step is confirmed

FROM eclipse-temurin:21-jre-alpine

WORKDIR /app

# OTel Java agent for zero-code instrumentation
# TODO (Phase 5): download opentelemetry-javaagent.jar and COPY into image
# COPY opentelemetry-javaagent.jar /agents/otel-agent.jar

COPY build/libs/reference-service-0.0.1-SNAPSHOT.jar app.jar

# OTel agent configuration — set via docker-compose.yml env block in Phase 5
# ENV JAVA_TOOL_OPTIONS="-javaagent:/agents/otel-agent.jar"
# ENV OTEL_SERVICE_NAME="reference-service"
# ENV OTEL_EXPORTER_OTLP_ENDPOINT="http://otel-collector:4317"
# ENV OTEL_LOGS_EXPORTER="otlp"
# ENV OTEL_METRICS_EXPORTER="none"   # app metrics stay in Micrometer; Prometheus scrapes /actuator/prometheus

EXPOSE 8080

ENTRYPOINT ["java", "-jar", "app.jar"]
