package com.siabotix.referenceservice.service;

import com.siabotix.referenceservice.dto.CreateReferenceRequest;
import com.siabotix.referenceservice.dto.ReferenceValueDto;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Phase 3 — Service layer for reference data operations.
 *
 * <p>Caching strategy (Caffeine, Phase 3):
 * <ul>
 *   <li>{@code getByType} is annotated with {@code @Cacheable("referenceValues")} — results
 *       are served from cache after the first DB hit. TTL and max size are configured via
 *       {@code spring.cache.caffeine.spec} in {@code application.yaml}.</li>
 *   <li>{@code create} is annotated with {@code @CacheEvict} to invalidate the cache
 *       for the affected type after a new value is persisted.</li>
 * </ul>
 *
 * <p>Error handling rules (Phase 3):
 * <ul>
 *   <li>Catch {@code DataIntegrityViolationException} → throw {@code BusinessException(DUPLICATE_RESOURCE)}</li>
 *   <li>Use {@code Optional.orElseThrow(() -> NotFoundException.forEntity(...))} — never {@code getById()}</li>
 *   <li>Wrap cache get/put/evict in try/catch; log WARN and degrade to DB on any cache failure</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ReferenceService {

    // TODO (Phase 3): inject ReferenceTypeRepository and ReferenceValueRepository

    /**
     * Returns all active reference values for the given type code.
     * Result is cached by type code.
     *
     * @param typeCode the reference type (e.g. COUNTRY, STATUS)
     * @return list of active values; throws {@code NotFoundException} if type does not exist
     */
    @Cacheable(value = "referenceValues", key = "#typeCode")
    public List<ReferenceValueDto> getByType(String typeCode) {
        // TODO (Phase 3): implement
        //   1. Find ReferenceType by code → NotFoundException.forEntity if absent
        //   2. Find all active ReferenceValues by typeCode
        //   3. Map to ReferenceValueDto list and return
        return List.of();
    }

    /**
     * Creates a new reference value.
     *
     * @param request validated request body
     * @return created value as DTO
     * @throws com.siabotix.referenceservice.exception.BusinessException if code already exists (409)
     */
    @Transactional
    @CacheEvict(value = "referenceValues", key = "#request.typeCode")
    public ReferenceValueDto create(CreateReferenceRequest request) {
        // TODO (Phase 3): implement
        //   1. Verify typeCode exists → NotFoundException if absent
        //   2. Check for duplicate code within type → BusinessException(DUPLICATE_RESOURCE) if present
        //   3. Persist new ReferenceValue
        //   4. Map and return DTO
        return null;
    }
}
