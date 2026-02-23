package com.siabotix.referenceservice.service;

import com.siabotix.referenceservice.dto.CreateReferenceRequest;
import com.siabotix.referenceservice.dto.ReferenceValueDto;
import com.siabotix.referenceservice.exception.NotFoundException;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Phase 2 — In-memory stub implementation. Real DB persistence is in Phase 3.
 *
 * <p>The stub supports:
 * <ul>
 *   <li>{@code getByType("COUNTRY")} and {@code getByType("STATUS")} return hardcoded values.</li>
 *   <li>Any other type code throws {@code NotFoundException} — this validates the exception
 *       handler and ensures the API contract is exercisable before the DB is wired.</li>
 *   <li>{@code create} accepts the request, generates a random ID, and returns a DTO — no persistence.</li>
 * </ul>
 *
 * <p>Phase 3 upgrade steps (replace this stub):
 * <ol>
 *   <li>Inject {@code ReferenceTypeRepository} and {@code ReferenceValueRepository}.</li>
 *   <li>Replace {@code getByType} body: find type → find values → map → return.</li>
 *   <li>Replace {@code create} body: verify type, check duplicate, persist, map, return.</li>
 *   <li>Remove the hardcoded seed maps and id counter.</li>
 * </ol>
 *
 * <p>Caching annotations are intentionally present even in the stub phase so they are
 * exercised when testing with Caffeine in Phase 3 (no-ops before the caching Phase 3 config).
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ReferenceService {

    private static final Logger log = LoggerFactory.getLogger(ReferenceService.class);

    // Hardcoded seed data — replaced in Phase 3 by the database + Flyway migration
    private static final Map<String, List<ReferenceValueDto>> SEED_DATA = Map.of(
            "COUNTRY", List.of(
                    new ReferenceValueDto(1L, "COUNTRY", "AUS", "Australia", 1, true),
                    new ReferenceValueDto(2L, "COUNTRY", "NZL", "New Zealand", 2, true),
                    new ReferenceValueDto(3L, "COUNTRY", "GBR", "United Kingdom", 3, true),
                    new ReferenceValueDto(4L, "COUNTRY", "USA", "United States", 4, true)
            ),
            "STATUS", List.of(
                    new ReferenceValueDto(10L, "STATUS", "ACTIVE", "Active", 1, true),
                    new ReferenceValueDto(11L, "STATUS", "INACTIVE", "Inactive", 2, true),
                    new ReferenceValueDto(12L, "STATUS", "PENDING", "Pending", 3, true)
            )
    );

    // Phase 2 stub counter — not thread-safe intentionally (stub only, removed in Phase 3)
    private final AtomicLong idCounter = new AtomicLong(100);

    /**
     * Returns all active reference values for the given type code.
     *
     * @param typeCode the reference type (e.g. COUNTRY, STATUS)
     * @return list of active values; throws {@code NotFoundException} if type does not exist
     */
    @Cacheable(value = "referenceValues", key = "#typeCode")
    public List<ReferenceValueDto> getByType(String typeCode) {
        log.debug("getByType called typeCode={}", typeCode);

        List<ReferenceValueDto> values = SEED_DATA.get(typeCode.toUpperCase());
        if (values == null) {
            throw NotFoundException.forField("ReferenceType", "typeCode", typeCode);
        }
        return values;
    }

    /**
     * Creates a new reference value.
     *
     * @param request validated request body
     * @return created value as DTO (Phase 2: in-memory, not persisted)
     */
    @Transactional
    @CacheEvict(value = "referenceValues", key = "#request.typeCode")
    public ReferenceValueDto create(CreateReferenceRequest request) {
        log.debug("create called typeCode={} code={}", request.getTypeCode(), request.getCode());

        // Validate type code exists (mirrors Phase 3 DB check)
        if (!SEED_DATA.containsKey(request.getTypeCode().toUpperCase())) {
            throw NotFoundException.forField("ReferenceType", "typeCode", request.getTypeCode());
        }

        return new ReferenceValueDto(
                idCounter.incrementAndGet(),
                request.getTypeCode().toUpperCase(),
                request.getCode().toUpperCase(),
                request.getName(),
                request.getDisplayOrder() != null ? request.getDisplayOrder() : 99,
                true
        );
    }
}
