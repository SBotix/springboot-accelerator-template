# ── Build context: reference-service/ (set in docker-compose.yml) ────────────
#
# Prerequisite before docker compose up --build:
#   ./gradlew :reference-service:bootJar
#
# The OTel Java agent is downloaded during the Docker image build via wget.
# Docker layer caching means the 50MB download only happens once per machine —
# if the RUN layer hash is unchanged, Docker reuses the cached layer on rebuilds.
# Updating the agent version here is the single change required to upgrade it.
#
# All OTEL_* env vars and SPRING_PROFILES_ACTIVE are supplied by docker-compose.yml
# so this Dockerfile stays environment-agnostic.

FROM eclipse-temurin:21-jre-alpine

# Download OTel Java agent — cached by Docker layer; only re-downloaded when version changes
ARG OTEL_AGENT_VERSION=2.10.0
RUN apk add --no-cache wget && \
    mkdir -p /agents && \
    wget -q -O /agents/otel-agent.jar \
    "https://github.com/open-telemetry/opentelemetry-java-instrumentation/releases/download/v${OTEL_AGENT_VERSION}/opentelemetry-javaagent.jar" && \
    apk del wget

WORKDIR /app

# Application JAR — produced by ./gradlew :reference-service:bootJar
COPY build/libs/reference-service-0.0.1-SNAPSHOT.jar app.jar

# Mock IAM data — only used when SPRING_PROFILES_ACTIVE includes 'local' or 'dev'.
# Remove this line when real IAM is integrated.
COPY config/mock/ config/mock/

# Attach OTel agent on every JVM start.
# OTEL_* vars (service name, endpoint, exporters) are injected by docker-compose.yml
# so this image is reusable across environments without rebuilding.
ENV JAVA_TOOL_OPTIONS="-javaagent:/agents/otel-agent.jar"

EXPOSE 8080

ENTRYPOINT ["java", "-jar", "app.jar"]
