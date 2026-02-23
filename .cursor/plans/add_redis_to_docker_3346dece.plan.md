---
name: Add Redis to Docker
overview: Add a password-protected Redis service (plus RedisInsight web UI) to the Docker Compose cluster and update the plan, caching rule, and .env files so Phase 3's Caffeine-to-Redis swap is fully documented with working local coordinates.
todos:
  - id: redis-compose
    content: Add redis and redisinsight services + redis-data volume to docker-config/docker-compose.yml; update reference-service commented block with Redis env vars
    status: completed
  - id: redis-env
    content: Add REDIS_PASSWORD to docker-config/.env and docker-config/.env.example
    status: completed
  - id: redis-plan
    content: "Update plan: Phase 1 Quick Reference table (Redis + RedisInsight ports) and Phase 3 Redis migration snippet with concrete localhost coordinates"
    status: completed
  - id: redis-rule
    content: "Update accelerators-caching.mdc Redis migration snippet: replace redis-host placeholder with localhost / redis (Docker) and add password field"
    status: completed
isProject: false
---

# Add Redis to Docker Compose

## What changes

### 1. `docker-config/docker-compose.yml`

Add two new services after the existing database section:

- `**redis**` — `redis:7.2-alpine`, port `6379`, password via `requirepass ${REDIS_PASSWORD}`, named volume `redis-data`, healthcheck using `redis-cli ping`
- `**redisinsight**` — `redis/redisinsight:2.50`, port `5540`, depends on `redis`, no auth required (web UI only). Consistent pattern with pgAdmin / mongo-express already present.

Also update the commented `reference-service` block to add:

```yaml
SPRING_DATA_REDIS_HOST: redis
SPRING_DATA_REDIS_PASSWORD: ${REDIS_PASSWORD}
SPRING_DATA_REDIS_PORT: 6379
```

Add `redis-data` to the top-level `volumes:` block.

### 2. `docker-config/.env` and `docker-config/.env.example`

- `.env` — add `REDIS_PASSWORD=secret`
- `.env.example` — add `REDIS_PASSWORD=change-me`

### 3. `.cursor/plans/spring_boot_accelerator_plan_0f3e39e4.plan.md`

- Update the Phase 1 Quick Reference table to add Redis (`6379`) and RedisInsight (`5540`)
- Update the Phase 3 Redis migration snippet to use `host: localhost` (local dev) and note that `host: redis` is the Docker Compose hostname to use in Phase 5
- Add a note that `spring-boot-starter-data-redis` must be on the classpath before switching (already selected at Initializr in Phase 2)

### 4. `.cursor/rules/accelerators-caching.mdc`

Update the Redis migration snippet from the placeholder `redis-host` to concrete local coordinates:

```yaml
spring:
  cache:
    type: redis
  data:
    redis:
      host: localhost   # Docker Compose: use "redis"
      port: 6379
      password: ${REDIS_PASSWORD}
```

## Port summary


| Service      | Port |
| ------------ | ---- |
| Redis        | 6379 |
| RedisInsight | 5540 |


